// Headless: the walls, the capture order, the model road and the drawing, with every platform call faked.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { cleanMarks, parseReply, toPixels } from '../skydive/core/protocol.mjs';
import { cleanAction, riskOf } from '../skydive/core/actions.mjs';
import { createInput, globalPoint, wtypeArgs } from '../skydive/desktop/input.mjs';
import { createFleet, REMOTE } from '../skydive/desktop/fleet.mjs';
import { sessionEnv } from '../skydive/desktop/cli.mjs';
import { EventEmitter } from 'node:events';
import { classify, next, GRAMMAR } from '../skydive/core/wake.mjs';
import { checkWalls, judgeText } from '../skydive/core/walls.mjs';
import { ask } from '../skydive/core/model.mjs';
import { Skydive } from '../skydive/core/session.mjs';
import { runTool, TOOL_DEFS } from '../skydive/core/tools.mjs';
import { cleanWorkspace, deskSummary, focusDispatch, focusedMonitor, hitsWindow, pickWindow, popupBoxes, visibleWindows } from '../skydive/desktop/hypr.mjs';
import { createOverlay, overlayPayload } from '../skydive/desktop/overlay.mjs';
import { createDesktopPlatform } from '../skydive/desktop/platform.mjs';
import { parseTsv, scrubFrame } from '../skydive/desktop/ocr.mjs';
import { loadConfig } from '../skydive/desktop/config.mjs';

const win = (app, title = '') => ({ app, title });
const calm = { windows: [win('foot', 'work')], active: win('foot', 'work'), passwordFocused: false, deskBusy: '', sealed: '' };
const road = { name: 'r', baseUrl: 'http://model.test/v1', model: 'm' };
const replyWith = (content) => async () => ({ ok: true, json: async () => ({ choices: [{ message: { content } }] }) });

test('marks from a model are clamped, ordered and capped; junk is dropped', () => {
  const marks = cleanMarks([
    { type: 'box', x1: 2000, y1: 500, x2: 900, y2: -5, label: 'a\nb' }, { type: 'box', x1: 1, y1: 1, x2: 1, y2: 1 },
    { type: 'label', x: 5, y: 5, text: '' }, { type: 'circle' }, null, { type: 'arrow', x1: 'x', y1: 0, x2: 0, y2: 0 },
  ]);
  assert.deepEqual(marks, [{ type: 'box', x1: 900, y1: 0, x2: 1000, y2: 500, label: 'a b' }]);
  assert.equal(cleanMarks(Array(40).fill({ type: 'label', x: 1, y: 1, text: 't' })).length, 12);
});

test('a reply wrapped in prose and fences still parses; prose alone draws nothing', () => {
  assert.equal(parseReply('Sure:\n```json\n{"answer":"there {here}","marks":[{"type":"label","x":1,"y":2,"text":"go"}]}\n```').marks.length, 1);
  assert.deepEqual(parseReply('I see a terminal.'), { answer: 'I see a terminal.', marks: [] });
});

test('grid coordinates land on the same place at any size', () => {
  assert.deepEqual(toPixels({ type: 'label', x: 500, y: 250, text: 't' }, 1536, 864), { type: 'label', x: 768, y: 216, text: 't' });
});

test('walls: calm passes; a call, a seal, a password field, a vault window, a sign-in and no context refuse', () => {
  assert.equal(checkWalls(calm).ok, true);
  const kind = (patch, extra) => checkWalls({ ...calm, ...patch }, extra).kind;
  assert.equal(kind({ deskBusy: 'discord' }), 'desk');
  assert.equal(kind({ sealed: 'a confidential session is open' }), 'sealed');
  assert.equal(kind({ passwordFocused: true }), 'password');
  assert.equal(kind({ windows: [win('obsidian', 'Vault — notes')] }), 'nda');
  assert.equal(kind({ windows: [win('foot', 'acme NDA draft')] }), 'nda');
  assert.equal(kind({ windows: [win('org.keepassxc.KeePassXC')] }), 'secret-app');
  assert.equal(kind({ active: win('firefox', 'Sign in — Example') }), 'signin');
  assert.equal(kind({ windows: [win('foot', 'projectx')] }, ['projectx']), 'nda');
  assert.equal(checkWalls(null).kind, 'unknown');
});

test('text read locally: a sign-in form refuses, a token is blacked out', () => {
  const w = (text) => ({ text, x: 10, y: 10, w: 50, h: 12 });
  assert.equal(judgeText([w('Password'), w('Forgot?')]).verdict, 'refuse');
  assert.equal(judgeText([w('Password'), w('settings')]).verdict, 'ok');
  assert.equal(judgeText([w(['gh', 'p_', 'a'.repeat(30)].join(''))]).blank.length, 1);
});

test('the scrub blanks token boxes and refuses when the reader fails', async () => {
  const tsv = 'h\n5\t1\t1\t1\t1\t1\t100\t200\t300\t20\t90\t' + ['s', 'k-', 'a'.repeat(21)].join('');
  assert.equal(parseTsv(tsv).length, 1);
  const calls = [];
  const exec = async (cmd, args) => { calls.push([cmd, ...args]); return cmd === 'tesseract' ? Buffer.from(tsv) : Buffer.from('new'); };
  const out = await scrubFrame({ mime: 'image/jpeg', data: 'aGk=' }, { exec });
  assert.equal(Buffer.from(out.frame.data, 'base64').toString(), 'new');
  assert.ok(calls[1].includes('rectangle 97,197 403,223'));
  assert.ok((await scrubFrame({ data: '' }, { exec: async () => { throw new Error('gone'); } })).refused);
});

test('a failing road falls back to the next; a stop does not', async () => {
  const fetchImpl = async (url) => (url.startsWith('http://bad') ? { ok: false, status: 500 } : replyWith('{"answer":"ok"}')());
  const roads = [{ name: 'a', baseUrl: 'http://bad/v1', model: 'm' }, road];
  assert.equal((await ask(roads, { question: 'q', frame: { mime: 'image/jpeg', data: '' } }, { fetchImpl })).road, 'r');
  const stop = new AbortController(); stop.abort();
  await assert.rejects(ask(roads, { question: 'q', frame: {} }, { fetchImpl, signal: stop.signal }), /stopped/);
  await assert.rejects(ask([], { question: 'q', frame: {} }, { fetchImpl }), /no vision model/);
});

function fake({ contexts = [calm], reply = '{"answer":"the switch","marks":[{"type":"box","x1":10,"y1":10,"x2":50,"y2":50}]}' } = {}) {
  const seen = { captures: 0, sends: 0, drawn: [], logs: [], cleared: 0 };
  let n = 0;
  const platform = {
    context: async () => contexts[Math.min(n++, contexts.length - 1)],
    capture: async () => { seen.captures++; return { mime: 'image/jpeg', data: 'x', width: 10, height: 10, screen: { name: 'S', width: 100, height: 100 } }; },
    draw: async (m) => seen.drawn.push(m), clear: async () => { seen.cleared++; }, log: (e) => seen.logs.push(e),
  };
  const fetchImpl = async () => { seen.sends++; return replyWith(reply)(); };
  const skydive = new Skydive({ platform, roads: [road], fetchImpl, minGapMs: 0 });
  return { skydive, seen };
}

test('off by default: nothing is captured', async () => {
  const { skydive, seen } = fake();
  assert.equal((await skydive.look('q')).refused, 'off');
  assert.equal(seen.captures, 0);
});

test('point draws; look does not; the log names what, where and why but never the picture', async () => {
  const { skydive, seen } = fake();
  await skydive.setMode(true);
  assert.equal((await runTool(skydive, 'screen_look', { question: 'what is this' })).output, 'the switch');
  assert.equal(seen.drawn.length, 0);
  await runTool(skydive, 'screen_point', { target: 'dark mode' });
  assert.equal(seen.drawn.length, 1);
  const last = seen.logs.at(-1);
  assert.deepEqual([last.what, last.where], ['point', 'foot']);
  assert.ok(!JSON.stringify(seen.logs).includes('base64'));
});

test('no frame is taken during a call; no frame is SENT if a wall rises after the capture', async () => {
  const busy = fake({ contexts: [{ ...calm, deskBusy: 'zoom' }] });
  await busy.skydive.setMode(true);
  assert.equal((await busy.skydive.look('q')).refused, 'desk');
  assert.deepEqual([busy.seen.captures, busy.seen.sends], [0, 0]);
  const late = fake({ contexts: [calm, { ...calm, windows: [win('foot', 'confidential')] }] });
  await late.skydive.setMode(true);
  assert.equal((await late.skydive.look('q')).refused, 'nda');
  assert.deepEqual([late.seen.captures, late.seen.sends], [1, 0]);
});

test('stop ends a look in flight within a second and draws nothing', async () => {
  const { skydive, seen } = fake();
  skydive.fetchImpl = (_u, { signal }) => new Promise((_r, reject) => signal.addEventListener('abort', () => reject(new Error('aborted'))));
  await skydive.setMode(true);
  const looking = skydive.look('q', { point: true });
  await new Promise((r) => setTimeout(r, 30));
  const t = Date.now();
  await runTool(skydive, 'screen_stop');
  assert.equal((await looking).refused, 'stopped');
  assert.ok(Date.now() - t < 1000);
  assert.equal(seen.drawn.length, 0);
});

test('the tools', () => {
  assert.deepEqual(TOOL_DEFS.map((t) => t.name), ['skydive_mode', 'screen_look', 'screen_point', 'screen_do', 'screen_confirm', 'screen_stop', 'screen_show']);
});

const MONITORS = [{ name: 'A', focused: false, width: 100, height: 100, scale: 1, activeWorkspace: { id: 9 } },
  { name: 'B', focused: true, width: 1920, height: 1080, scale: 1.25, x: 0, y: 0, activeWorkspace: { id: 1 }, specialWorkspace: { id: 0 } }];

test('the focused monitor in logical pixels, and only the windows it shows', () => {
  const m = focusedMonitor(MONITORS);
  assert.deepEqual([m.name, m.width, m.height], ['B', 1536, 864]);
  const c = (id, extra = {}) => ({ class: `w${id}`, title: '', mapped: true, workspace: { id }, ...extra });
  assert.deepEqual(visibleWindows([c(1), c(9), c(1, { hidden: true })], m).map((w) => w.app), ['w1']);
  assert.deepEqual(overlayPayload([{ type: 'label', x: 1000, y: 0, text: 't' }], m).marks[0].x, 1536);
});

test('the desktop platform: grim writes to stdout only, and a broken desk door refuses', async () => {
  const state = fs.mkdtempSync(path.join(os.tmpdir(), 'skydive-'));
  const calls = [];
  const exec = async (cmd, args) => {
    calls.push([cmd, ...args]);
    if (cmd === 'hyprctl' && args[1] !== 'layers') return Buffer.from(JSON.stringify(args[1] === 'monitors' ? MONITORS : args[1] === 'clients' ? [] : { class: 'foot', title: 't', pid: 0 }));
    if (cmd === 'grim') return Buffer.from('jpg');
    if (cmd === 'hyprctl' && args[1] === 'layers') return Buffer.from('{}');
    if (cmd === 'bash' && args[1] === 'holder') return Buffer.from('');
    return Buffer.from('');
  };
  const layer = { draw: async () => {}, clear: async () => {}, close: () => {} };
  const p = createDesktopPlatform({ pin: '/pin', ymirHome: state, stateDir: state, config: { maxSide: 1568, ocr: true }, exec, overlay: layer });
  assert.equal((await p.context()).deskBusy, '');
  const frame = await p.capture();
  assert.equal(frame.width, 1536);
  assert.equal(calls.find((c) => c[0] === 'grim').at(-1), '-');
  fs.mkdirSync(path.join(state, 'state'));
  fs.writeFileSync(path.join(state, 'state', 'confidential.session'), 'x');
  assert.ok((await p.context()).sealed);
  p.log({ what: 'look', why: 'q' });
  assert.match(fs.readFileSync(path.join(state, 'skydive.jsonl'), 'utf8'), /"what":"look"/);
  const broken = createDesktopPlatform({ pin: '/pin', ymirHome: state, stateDir: state, config: {}, overlay: layer,
    exec: async (cmd, args) => { if (cmd === 'bash') throw new Error('no door'); return exec(cmd, args); } });
  await assert.rejects(broken.context());
  fs.rmSync(state, { recursive: true, force: true });
});

test('the overlay starts the layer once and sends pixels over IPC', async () => {
  const calls = []; let started = 0;
  const layer = createOverlay({ dir: '/o', start: () => { started++; return { exitCode: null, kill() {}, on() {} }; },
    exec: async (cmd, args) => { calls.push(args); if (!started) throw new Error('not up'); return Buffer.from(args.includes('ping') ? 'pong' : 'ok'); } });
  await layer.draw([{ type: 'box', x1: 0, y1: 0, x2: 500, y2: 500 }], { name: 'S', width: 200, height: 100 });
  await layer.draw([], { name: 'S', width: 200, height: 100 });
  assert.equal(started, 1);
  assert.equal(JSON.parse(calls.find((a) => a.includes('draw')).at(-1)).marks[0].x2, 100);
});

test('config: roads and keys come from the config folder, never from the tree', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'skycfg-'));
  fs.mkdirSync(path.join(dir, 'rodd'));
  fs.writeFileSync(path.join(dir, 'rodd', 'skydive.json'), JSON.stringify({ roads: [{ baseUrl: 'u', model: 'm', keyFrom: 'env:K' }], deny: ['x', 3] }));
  const c = loadConfig({ XDG_CONFIG_HOME: dir, K: 'secret' });
  assert.deepEqual([c.roads[0].key, c.deny, c.ocr], ['secret', ['x'], true]);
  assert.deepEqual(loadConfig({ XDG_CONFIG_HOME: '/nowhere' }).roads, []);
  fs.rmSync(dir, { recursive: true, force: true });
});

test('popups are blacked out: the whole popup surface, or the top of a full-height column', () => {
  const m = { name: 'B', x: 100, y: 0, width: 1000, height: 800 };
  const layers = (h) => ({ B: { levels: { 3: [{ namespace: 'x-notifications', x: 800, y: 0, w: 300, h }], 2: [{ namespace: 'x-bar', x: 100, y: 0, w: 1000, h: 30 }] } } });
  assert.deepEqual(popupBoxes(layers(90), m, null), [{ x: 700, y: 0, w: 300, h: 90 }]);
  assert.deepEqual(popupBoxes(layers(800), m, 0), []);
  assert.equal(popupBoxes(layers(800), m, 2)[0].h, 300);
  assert.equal(popupBoxes(layers(800), m, null)[0].h, 800);
});

function hands(replies, { context = calm, moved = false } = {}) {
  const seen = { done: [], drawn: [], logs: [] };
  const platform = {
    context: async () => context,
    capture: async () => ({ mime: 'image/jpeg', data: 'x', screen: { name: 'S', width: 100, height: 100 } }),
    draw: async (m) => seen.drawn.push(m), clear: async () => {}, log: (e) => seen.logs.push(e),
    perform: async (a) => seen.done.push(a), userMoved: async () => moved,
  };
  let i = 0;
  const skydive = new Skydive({ platform, roads: [road], minGapMs: 0, showMs: 0, settleMs: 0, fetchImpl: async () => replyWith(replies[Math.min(i++, replies.length - 1)])() });
  return { skydive, seen };
}
const step = (action) => JSON.stringify({ answer: 'ok', action });
const DONE = '{"answer":"it is on","done":true}';

test('a safe errand is shown, done one step at a time, and ends on done', async () => {
  const { skydive, seen } = hands([step({ do: 'click', x: 100, y: 100, label: 'dark mode switch' }), DONE]);
  await skydive.setMode(true);
  const r = await skydive.act('turn on dark mode');
  assert.deepEqual([r.answer, seen.done.length, seen.drawn.length], ['it is on', 1, 1]);
});

test('a risky step waits: the model cannot confirm itself, the person can', async () => {
  const { skydive, seen } = hands([step({ do: 'click', x: 1, y: 1, label: 'Send' }), DONE]);
  await skydive.setMode(true);
  assert.equal((await skydive.act('write the note')).ask, 'send');
  assert.equal((await runTool(skydive, 'screen_confirm')).output, 'I have not heard you agree. Shall I?');
  assert.equal(seen.done.length, 0);
  await skydive.heard('yes, do it');
  await skydive.confirm();
  assert.equal(seen.done.length, 1);
});

test('one yes covers one step: the next risky step asks again', async () => {
  const { skydive, seen } = hands([step({ do: 'click', x: 1, y: 1, label: 'Send' }), step({ do: 'click', x: 2, y: 2, label: 'Delete' }), DONE]);
  await skydive.setMode(true);
  assert.equal((await skydive.act('tidy up')).ask, 'send');
  await skydive.heard('yes, do it');
  const r = await skydive.confirm();
  assert.equal(seen.done.length, 1);
  assert.equal(r.ask, 'delete');
  assert.equal(seen.done.length, 1);
  assert.equal((await runTool(skydive, 'screen_confirm')).output, 'I have not heard you agree. Shall I?');
});

test('a yes taken on another machine covers only the first risky step of the remote errand', async () => {
  const { skydive, seen } = hands([step({ do: 'click', x: 1, y: 1, label: 'Send' }), step({ do: 'click', x: 2, y: 2, label: 'Delete' }), DONE]);
  await skydive.setMode(true);
  skydive.preApproved = true;
  const r = await skydive.act('tidy up');
  assert.equal(seen.done.length, 1);
  assert.equal(r.ask, 'delete');
});

test('"no" drops the step; a sign-in step is never done, even with a yes', async () => {
  const a = hands([step({ do: 'click', x: 1, y: 1, label: 'Delete' })]);
  await a.skydive.setMode(true);
  await a.skydive.act('tidy');
  await a.skydive.heard('no');
  assert.equal(a.skydive.errand, null);
  const b = hands([step({ do: 'click', x: 1, y: 1, label: 'Log in' })]);
  await b.skydive.setMode(true);
  assert.equal((await b.skydive.act('open it')).refused, 'signin');
  assert.equal(b.seen.done.length, 0);
});

test('typing in a terminal and Return in a chat are risky; a scroll is not', () => {
  const a = (x) => cleanAction(x);
  assert.equal(riskOf(a({ do: 'type', text: 'ls' }), { active: win('foot') }), 'shell');
  assert.equal(riskOf(a({ do: 'key', keys: 'Return' }), { active: win('org.telegram.desktop') }), 'send');
  assert.equal(riskOf(a({ do: 'click', x: 1, y: 1 }), { goal: 'pay the invoice' }), 'pay');
  assert.equal(riskOf(a({ do: 'scroll', dy: 3 }), { goal: 'delete all' }), '');
  assert.equal(riskOf(a({ do: 'click', x: 1, y: 1, label: 'Appearance' }), { goal: 'turn on dark mode', active: win('settings') }), '');
  assert.equal(cleanAction({ do: 'key', keys: 'super+Return' }), null);
  assert.equal(cleanAction({ do: 'run', cmd: 'x' }), null);
});

test('she stops: on the word, when the person takes the pointer, and at a wall', async () => {
  const slow = hands([step({ do: 'click', x: 1, y: 1 })]);
  slow.skydive.showMs = 5000;
  await slow.skydive.setMode(true);
  const going = slow.skydive.act('x');
  await new Promise((r) => setTimeout(r, 40));
  const t = Date.now();
  await slow.skydive.heard('stop', { partial: true });
  assert.equal((await going).refused, 'stopped');
  assert.ok(Date.now() - t < 1000);
  assert.equal(slow.seen.done.length, 0);
  const taken = hands([step({ do: 'click', x: 1, y: 1 })], { moved: true });
  await taken.skydive.setMode(true);
  assert.equal((await taken.skydive.act('x')).refused, 'taken-over');
  const busy = hands([step({ do: 'click', x: 1, y: 1 })], { context: { ...calm, deskBusy: 'zoom' } });
  await busy.skydive.setMode(true);
  assert.equal((await busy.skydive.act('x')).refused, 'desk');
  assert.equal(taken.seen.done.length + busy.seen.done.length, 0);
});

test('"scroll down" starts while the sentence is still being said, once', async () => {
  const { skydive, seen } = hands([DONE]);
  await skydive.setMode(true);
  await skydive.heard('scroll down', { partial: true });
  await skydive.heard('scroll down a bit', { partial: true });
  await skydive.heard('scroll down a bit please');
  assert.deepEqual(seen.done, [{ do: 'scroll', x: 500, y: 500, dy: 5 }]);
});

test('the hands: global coordinates, key chords, and nothing but the three tools', async () => {
  assert.deepEqual(globalPoint({ x: 1000, y: 0 }, { x: 100, y: 50, width: 201, height: 101 }), { x: 300, y: 50 });
  assert.deepEqual(wtypeArgs('ctrl+shift+t'), ['-M', 'ctrl', '-M', 'shift', '-k', 't', '-m', 'shift', '-m', 'ctrl']);
  const calls = [];
  const input = createInput({ env: {}, start: () => ({ exitCode: null, kill() {}, on() {} }),
    exec: async (cmd, args) => { calls.push([cmd, ...args]); return Buffer.from(args[0] === 'cursorpos' ? '10, 10' : 'ok'); } });
  await input.begin();
  await input.perform({ do: 'click', x: 0, y: 0, button: 'left' }, { x: 0, y: 0, width: 10, height: 10 });
  await input.perform({ do: 'type', text: '-rf' }, {});
  assert.deepEqual(calls.at(-1), ['wtype', '--', '-rf']);
  assert.ok(calls.some((c) => c[0] === 'ydotool' && c[1] === 'click'));
  assert.equal(await input.userMoved(), false);
  input.close();
});

test('her own window is never clicked, unless another one covers it fullscreen', () => {
  const m = { name: 'B', x: 0, y: 0, width: 800, height: 600, workspaces: [1] };
  const own = { class: 'ymir-rodd', mapped: true, workspace: { id: 1 }, at: [0, 0], size: [400, 600], fullscreen: 0 };
  assert.equal(hitsWindow([own], m, 10, 10, /ymir-rodd/), true);
  assert.equal(hitsWindow([own], m, 500, 10, /ymir-rodd/), false);
  assert.equal(hitsWindow([own, { class: 'app', workspace: { id: 1 }, fullscreen: 2 }], m, 10, 10, /ymir-rodd/), false);
});

test('her own question heard back is not a yes', async () => {
  const { skydive, seen } = hands([step({ do: 'click', x: 1, y: 1, label: 'Send' }), DONE]);
  await skydive.setMode(true);
  const asked = (await skydive.act('note')).answer;
  assert.ok(!/\byes\b/i.test(asked));
  for (const echo of [asked, 'yes to do it, or no', 'Yes, that step would send something']) await skydive.heard(echo);
  assert.equal((await skydive.confirm()).refused, 'no-yes');
  await skydive.heard('Ja, gör det.');
  await skydive.confirm();
  assert.equal(seen.done.length, 1);
});

function remote(answers) {
  const seen = { hosts: [], lines: [], killed: 0 };
  const start = (cmd, args) => {
    seen.hosts.push(args.at(-2));
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stdin = { on() {}, write: (line) => { seen.lines.push(JSON.parse(line)); const a = answers.shift(); if (a) setImmediate(() => child.stdout.emit('data', JSON.stringify(a) + '\n')); } };
    child.kill = () => { seen.killed++; child.killed = true; child.emit('exit'); };
    return child;
  };
  return { fleet: createFleet({ machines: { studio: { ssh: 'studio-host' } }, start }), seen };
}

test('another machine: only a configured name, the request on stdin, the yes taken here', async () => {
  const { fleet, seen } = remote([{ output: 'would send', ask: 'send' }, { output: 'sent' }]);
  assert.match((await fleet.tool('screen_do', { machine: 'nowhere', goal: 'x' })).output, /do not know/);
  assert.equal((await fleet.tool('screen_do', { machine: 'studio', goal: 'send it' })).output, 'On studio: would send');
  assert.match((await fleet.confirm()).output, /not heard/);
  fleet.heard('yes');
  assert.equal((await fleet.confirm()).output, 'On studio: sent');
  assert.deepEqual(seen.lines.map((l) => [l.name, l.approved, l.args.machine]), [['screen_do', false, undefined], ['screen_do', true, undefined]]);
  assert.deepEqual(seen.hosts, ['studio-host', 'studio-host']);
  assert.ok(!REMOTE.includes('send it'));
});

test('stop ends the run on the other machine at once', async () => {
  const { fleet, seen } = remote([]);
  const going = fleet.tool('screen_look', { machine: 'studio', question: 'q' });
  fleet.heard('stop', { partial: true });
  assert.match((await going).output, /Stopped/);
  assert.equal(seen.killed, 1);
});

test('an SSH run borrows the desktop session; bad machine entries are dropped', () => {
  assert.equal(sessionEnv('WAYLAND_DISPLAY=wayland-1\nSECRET=x\n', {}).WAYLAND_DISPLAY, 'wayland-1');
  assert.equal(sessionEnv('SECRET=x', {}).SECRET, undefined);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'skycfg-'));
  fs.mkdirSync(path.join(dir, 'rodd'));
  fs.writeFileSync(path.join(dir, 'rodd', 'skydive.json'), JSON.stringify({ machines: { a: { ssh: 'host-a' }, b: { ssh: '-oProxyCommand=x' }, 'c d': { ssh: 'h' } } }));
  assert.deepEqual(Object.keys(loadConfig({ XDG_CONFIG_HOME: dir }).machines), ['a']);
  fs.rmSync(dir, { recursive: true, force: true });
});

test('wake, sleep and off: the phrase alone wakes; from off only a tap brings her back', () => {
  assert.equal(classify('hey var', 0.9), 'wake');
  assert.equal(classify('hey var [unk]', 0.9), null);
  assert.equal(classify('hey there', 1), null);
  assert.equal(classify('hey var', 0.3), null);
  assert.equal(classify('bar stop listening', 0.7), 'off');
  assert.equal(classify('var go to sleep', 0.9), 'sleep');
  assert.equal(next('asleep', 'wake'), 'awake');
  assert.equal(next('awake', 'sleep'), 'asleep');
  assert.equal(next('off', 'wake'), 'off');
  assert.equal(next('off', 'tap'), 'asleep');
  assert.ok(GRAMMAR.includes('[unk]'));
});

test('the accessibility switch is put back as it was', async () => {
  for (const [was, sets] of [['b false', ['true', 'false']], ['b true', []]]) {
    const done = [];
    const p = createDesktopPlatform({ pin: '/p', ymirHome: '/h', stateDir: '/s', config: {}, overlay: { close() {} }, input: { close() {} },
      exec: async (_c, args) => { if (args[1] === 'set-property') done.push(args.at(-1)); return Buffer.from(was); } });
    await p.mode(true); await p.mode(false);
    assert.deepEqual(done, sets);
  }
});


test('the desk chooses and spells: workspace names, windows by class or title, and both dialects', () => {
  assert.deepEqual(['2', ' 7 ', 'code', '0', 'special:x', 'a"b', ''].map(cleanWorkspace), ['2', '7', 'code', '', '', '', '']);
  const clients = [
    { class: 'dev.zed.Zed', title: 'notes', mapped: true, address: '0x1', focusHistoryID: 3 },
    { class: 'firefox', title: 'Zed docs — Mozilla Firefox', mapped: true, address: '0x2', focusHistoryID: 0 },
    { class: 'org.telegram.desktop', title: 'Messages', mapped: true, address: '0x3', focusHistoryID: 1 },
  ];
  assert.equal(pickWindow(clients, 'zed').address, '0x1');           // exact class beats a title match
  assert.equal(pickWindow(clients, 'mozilla').address, '0x2');       // title match
  assert.equal(pickWindow(clients, 'nowhere'), null);
  assert.equal(pickWindow(clients, ''), null);
  const monitors = [{ name: 'A', focused: true, activeWorkspace: { id: 4 } }, { name: 'B', focused: false, activeWorkspace: { id: 7 } }];
  const summary = deskSummary(monitors, [{ id: 4, monitor: 'A', windows: 1 }, { id: 7, monitor: 'B', windows: 1 }], clients);
  assert.match(summary, /Screens: A \(focused\) — workspace 4; B — workspace 7\./);
  assert.match(summary, /Workspaces: 4; 7\./);
  assert.deepEqual(focusDispatch({ workspace: '2' }), { lua: 'hl.dsp.focus({ workspace = "2" })', classic: 'workspace 2' });
  assert.deepEqual(focusDispatch({ monitor: 'eDP-1' }), { lua: 'hl.dsp.focus({ monitor = "eDP-1" })', classic: 'focusmonitor eDP-1' });
  assert.deepEqual(focusDispatch({ address: '0xabc' }), { lua: 'hl.dsp.focus({ window = "address:0xabc" })', classic: 'focuswindow address:0xabc' });
});

function desk(opts = {}) {
  const state = fs.mkdtempSync(path.join(os.tmpdir(), 'sky-desk-'));
  const s = { activeWs: 4, activeAddr: '0xaaa', focusedMon: 'A', calls: [] };
  const mc = () => [{ name: 'A', focused: s.focusedMon === 'A', width: 1920, height: 1080, scale: 1, activeWorkspace: { id: s.activeWs } },
    ...(opts.oneScreen ? [] : [{ name: 'B', focused: s.focusedMon === 'B', width: 1280, height: 720, scale: 1, activeWorkspace: { id: 7 } }])];
  const clients = [
    { address: '0xaaa', class: 'org.telegram.desktop', title: 'Messages', mapped: true, workspace: { id: 4 }, focusHistoryID: 1 },
    { address: '0xbbb', class: 'dev.zed.Zed', title: 'Rödd notes', mapped: true, workspace: { id: 1 }, focusHistoryID: 0 },
  ];
  const exec = async (cmd, args) => {
    s.calls.push([cmd, ...args]);
    if (cmd !== 'hyprctl') return Buffer.from('');
    if (args[0] === '-j') {
      if (args[1] === 'monitors') return Buffer.from(JSON.stringify(mc()));
      if (args[1] === 'workspaces') return Buffer.from(JSON.stringify([{ id: 1, monitor: 'A', windows: 1 }, { id: 4, monitor: 'A', windows: 1 }, { id: 7, monitor: 'B', windows: 1 }]));
      if (args[1] === 'clients') return Buffer.from(JSON.stringify(clients));
      if (args[1] === 'activeworkspace') return Buffer.from(JSON.stringify({ id: s.activeWs, name: String(s.activeWs) }));
      if (args[1] === 'activewindow') return Buffer.from(JSON.stringify(clients.find((c) => c.address === s.activeAddr) || {}));
    }
    if (args[0] === 'dispatch') {
      const d = args[1];
      if (opts.refuse) return Buffer.from('error: refused');
      if (opts.luaRefuses && d.startsWith('hl.dsp')) return Buffer.from('error: classic only');
      const w = d.match(/workspace = "([^"]+)"/), m = d.match(/monitor = "([^"]+)"/), win = d.match(/address:(0x[0-9a-f]+)/);
      const cw = d.match(/^workspace (.+)$/), cm = d.match(/^focusmonitor (.+)$/), cwi = d.match(/^focuswindow address:(0x[0-9a-f]+)$/);
      if (w) s.activeWs = Number(w[1]);
      else if (m) s.focusedMon = m[1];
      else if (win) s.activeAddr = win[1];
      else if (cw) s.activeWs = Number(cw[1]);
      else if (cm) s.focusedMon = cm[1];
      else if (cwi) s.activeAddr = cwi[1];
      else return Buffer.from('error: unknown');
      return Buffer.from('ok');
    }
    return Buffer.from('');
  };
  const layer = { draw: async () => {}, clear: async () => {}, close() {} };
  const input = { begin() {}, userMoved: async () => false, perform: async () => {}, close() {} };
  const p = createDesktopPlatform({ pin: '/pin', ymirHome: state, stateDir: state, config: {}, exec, overlay: layer, input });
  return { p, s, state };
}

test('screen_show lists the desk and shows another workspace, screen or window at once — no mode, no yes', async () => {
  const { p, s, state } = desk();
  const skydive = new Skydive({ platform: p, roads: [], minGapMs: 0 });
  assert.equal(skydive.on, false);
  const listed = await runTool(skydive, 'screen_show', {});
  assert.match(listed.output, /Screens: A \(focused\) — workspace 4; B — workspace 7\./);
  assert.match(listed.output, /dev\.zed\.Zed — Rödd notes/);
  assert.equal((await runTool(skydive, 'screen_show', { workspace: '2' })).output, 'Now on workspace 2 — org.telegram.desktop — Messages.');
  assert.equal(s.activeWs, 2);
  assert.ok(s.calls.some((c) => c[1] === 'dispatch' && c[2] === 'hl.dsp.focus({ workspace = "2" })'));
  assert.equal((await runTool(skydive, 'screen_show', { monitor: 'next' })).output, 'Now on the screen B.');
  assert.equal(s.focusedMon, 'B');
  assert.equal((await runTool(skydive, 'screen_show', { window: 'zed' })).output, "Now on 'dev.zed.Zed — Rödd notes' (workspace 1).");
  assert.equal(s.activeAddr, '0xbbb');
  assert.match((await runTool(skydive, 'screen_show', { window: 'nowhere' })).output, /No window matches 'nowhere'\. Windows:/);
  assert.match((await runTool(skydive, 'screen_show', { monitor: 'HDMI-9' })).output, /No screen named 'HDMI-9'\. Screens: A, B \(focused\)\./);
  assert.match(fs.readFileSync(path.join(state, 'skydive.jsonl'), 'utf8'), /"what":"show"/);
  fs.rmSync(state, { recursive: true, force: true });
});

test('screen_show: a classic desk gets the classic spelling; a refusal says nothing changed; one screen refuses next', async () => {
  const classic = desk({ luaRefuses: true });
  assert.equal((await classic.p.show({ workspace: '1' })).ok, true);
  assert.ok(classic.s.calls.some((c) => c[1] === 'dispatch' && c[2] === 'workspace 1'));
  fs.rmSync(classic.state, { recursive: true, force: true });
  const refused = desk({ refuse: true });
  const r = await refused.p.show({ workspace: '3' });
  assert.equal(r.ok, false);
  assert.match(r.answer, /did not switch to workspace 3/);
  fs.rmSync(refused.state, { recursive: true, force: true });
  const single = desk({ oneScreen: true });
  const one = await single.p.show({ monitor: 'next' });
  assert.equal(one.ok, false);
  assert.match(one.answer, /only one screen \(A\)/);
  fs.rmSync(single.state, { recursive: true, force: true });
});

test('the wake config carries an optional microphone to hear, and refuses a target that is not a plain node name', () => {
  const at = (wake) => {
    const dir = fs.mkdtempSync(path.join(process.env.TMPDIR || os.tmpdir(), 'wk-'));
    fs.mkdirSync(path.join(dir, 'rodd'));
    fs.writeFileSync(path.join(dir, 'rodd', 'skydive.json'), JSON.stringify({ wake }));
    return loadConfig({ XDG_CONFIG_HOME: dir }).wake;
  };
  assert.deepEqual(at({ python: '/p', model: '/m' }), { python: '/p', model: '/m', target: '' });
  assert.equal(at({ python: '/p', model: '/m', target: 'rodd_virtual_mic' }).target, 'rodd_virtual_mic');
  assert.equal(at({ python: '/p', model: '/m', target: 'x; rm -rf /' }).target, '');
  assert.equal(at({ python: '/p' }), null);
});
