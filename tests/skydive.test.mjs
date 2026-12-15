// Headless: the walls, the capture order, the model road and the drawing, with every platform call faked.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { cleanMarks, parseReply, toPixels } from '../skydive/core/protocol.mjs';
import { checkWalls, judgeText } from '../skydive/core/walls.mjs';
import { ask } from '../skydive/core/model.mjs';
import { Skydive } from '../skydive/core/session.mjs';
import { runTool, TOOL_DEFS } from '../skydive/core/tools.mjs';
import { focusedMonitor, popupBoxes, visibleWindows } from '../skydive/desktop/hypr.mjs';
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

test('the tools never offer a click in this phase', () => {
  assert.deepEqual(TOOL_DEFS.map((t) => t.name), ['skydive_mode', 'screen_look', 'screen_point', 'screen_stop']);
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
    exec: async (cmd, args) => { calls.push(args); return Buffer.from(args.includes('ping') ? 'pong' : 'ok'); } });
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
