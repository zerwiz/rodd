// platform.mjs — the desktop half of the mode (Wayland · Hyprland): what is on the screen, one still picture of
// it, the drawing layer and the log. The walls and the model road are core's; this file only reports and draws.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { run } from './exec.mjs';
import { cleanWorkspace, deskSummary, focusDispatch, focusedMonitor, hitsWindow, pickWindow, popupBoxes, visibleWindows } from './hypr.mjs';
import { blankArgs, scrubFrame } from './ocr.mjs';
import { createOverlay } from './overlay.mjs';
import { createInput } from './input.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));

export function createDesktopPlatform({ pin, ymirHome, stateDir, config, exec = run, overlay, input } = {}) {
  const hands = input || createInput({ exec });
  const layer = overlay || createOverlay({ dir: path.join(HERE, '..', 'overlay') });
  let monitor = null;
  let turnedOn = false;
  const hypr = async (what) => JSON.parse(String(await exec('hyprctl', ['-j', what], { timeout: 3000 })));

  async function deskHolder() {
    // no door, no answer → this throws, and an unread context refuses (core/walls.mjs)
    const door = path.join(pin, 'bin', 'desk', 'in-call.sh');
    return String(await exec('bash', [door, 'holder'], { timeout: 8000 })).trim();
  }

  function sealed() {
    const marker = path.join(ymirHome, 'state', 'confidential.session');
    return fs.existsSync(marker) ? 'a confidential session is open' : '';
  }

  async function passwordFocused(pid) {
    if (!pid) return null;
    try {
      const out = String(await exec('python3', [path.join(HERE, 'focused-password.py'), String(pid)], { timeout: 2500 })).trim();
      return out === 'yes' ? true : out === 'no' ? false : null;
    } catch { return null; }
  }

  /** Black out notification popups before anything reads the picture. A failure here fails the capture. */
  async function hidePopups(bytes, scale, signal) {
    const layers = await hypr('layers');
    let count = null;
    try {
      const out = String(await exec('omarchy-shell', ['notifications', 'count'], { timeout: 2000 })).trim();
      count = /^\d+$/.test(out) ? Number(out) : null;
    } catch { /* another notification daemon: the number is unknown */ }
    const boxes = popupBoxes(layers, monitor, count).map((b) => ({ x: Math.round(b.x * scale), y: Math.round(b.y * scale), w: Math.round(b.w * scale), h: Math.round(b.h * scale) }));
    if (!boxes.length) return bytes;
    return exec('magick', ['-', '-fill', 'black', ...blankArgs(boxes), 'jpeg:-'], { input: bytes, signal });
  }

  // One Hyprland focus act in the dialect this desk speaks: Lua (0.56+, Omarchy) first, classic second.
  async function dispatch(target) {
    const d = focusDispatch(target);
    const answers = [];
    for (const expr of [d.lua, d.classic]) {
      try {
        const out = String(await exec('hyprctl', ['dispatch', expr], { timeout: 3000 })).trim();
        if (/^ok\b/i.test(out)) return true;
        answers.push(out || 'refused');
      } catch (err) { answers.push(String(err.message || err)); }
    }
    throw new Error(answers.filter(Boolean).join(' / ').slice(0, 160) || 'Hyprland refused');
  }

  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  async function until(read, ok, tries = 12) {
    for (let i = 0; i < tries; i++) {
      const v = await read();
      if (ok(v)) return v;
      if (i + 1 < tries) await sleep(30);
    }
    return null;
  }

  // her own window holds the yes button: a hand that could press it would confirm itself
  async function onOwnWindow(action, screen) {
    const x = (action.x / 1000) * screen.width, y = (action.y / 1000) * screen.height;
    return hitsWindow(await hypr('clients'), screen, x, y, /ymir-rodd/i);
  }

  return {
    async context() {
      const [monitors, clients, active, deskBusy] = await Promise.all([hypr('monitors'), hypr('clients'), hypr('activewindow'), deskHolder()]);
      monitor = focusedMonitor(monitors);
      if (!monitor) throw new Error('no monitor');
      return {
        windows: visibleWindows(clients, monitor),
        active: active?.class !== undefined ? { app: active.class || '', title: active.title || '' } : null,
        passwordFocused: await passwordFocused(active?.pid),
        deskBusy,
        sealed: sealed(),
      };
    },
    /** One still, downscaled, held in memory only: nothing is written to disk. */
    async capture(signal) {
      if (!monitor) throw new Error('no monitor');
      const scale = Math.min(1, config.maxSide / Math.max(monitor.width, monitor.height));
      const shot = await exec('grim', ['-o', monitor.name, '-s', scale.toFixed(4), '-t', 'jpeg', '-q', '80', '-'], { signal, timeout: 6000 });
      const bytes = await hidePopups(shot, scale, signal);
      return { mime: 'image/jpeg', data: bytes.toString('base64'), width: Math.round(monitor.width * scale), height: Math.round(monitor.height * scale), screen: { ...monitor } };
    },
    scrub: config.ocr ? (frame) => scrubFrame(frame, { exec }) : undefined,
    draw: (marks, frame) => layer.draw(marks, frame.screen),
    startAct: () => hands.begin(),
    userMoved: () => hands.userMoved(),
    async perform(action, frame, signal) {
      const screen = frame?.screen || monitor;
      if (!screen) throw new Error('no monitor');
      if (action.do === 'click' && await onOwnWindow(action, screen)) throw new Error('that is my own window, and I do not click it');
      await hands.perform(action, screen, signal);
    },
    clear: () => layer.clear(),
    /** Show another screen, workspace or window at once — no Skydive mode, no yes. Nothing named lists the desk. */
    async show({ workspace, monitor: mon, window: win } = {}) {
      const has = (v) => v !== undefined && v !== null && String(v).trim() !== '';
      const asked = [has(workspace) && 'workspace', has(mon) && 'monitor', has(win) && 'window'].filter(Boolean);
      if (asked.length > 1) return { ok: false, refused: 'usage', why: asked.join('+'), answer: 'Give one thing to show: a workspace, a monitor or a window.' };
      const [monitors, workspaces, clients] = await Promise.all([hypr('monitors'), hypr('workspaces'), hypr('clients')]);
      if (!asked.length) return { ok: true, where: 'list', why: 'list', answer: deskSummary(monitors, workspaces, clients) };
      if (asked[0] === 'workspace') {
        const id = cleanWorkspace(workspace);
        if (!id) return { ok: false, refused: 'not-found', why: String(workspace), answer: `'${String(workspace).slice(0, 40)}' is not a workspace number or name. ${deskSummary(monitors, workspaces, clients)}` };
        try { await dispatch({ workspace: id }); }
        catch (err) { return { ok: false, refused: 'failed', why: `workspace ${id}`, answer: `Hyprland did not switch to workspace ${id}: ${err.message}` }; }
        const aw = await until(() => hypr('activeworkspace').catch(() => null), (v) => v && (String(v.id) === id || String(v.name) === id));
        if (!aw) return { ok: false, refused: 'failed', why: `workspace ${id}`, answer: `Hyprland did not land on workspace ${id}.` };
        const front = (await hypr('activewindow').catch(() => null)) || {};
        const at = [front.class, front.title].filter(Boolean).join(' — ');
        return { ok: true, where: `workspace ${id}`, why: `workspace ${id}`, answer: `Now on workspace ${id}${at ? ` — ${at}` : ''}.` };
      }
      if (asked[0] === 'monitor') {
        const q = String(mon).trim();
        const ql = q.toLowerCase();
        let target = null;
        if (/^(next|prev|previous)$/i.test(ql)) {
          if (monitors.length <= 1) return { ok: false, refused: 'one-screen', why: q, answer: `There is only one screen (${monitors[0]?.name || 'unknown'}) — nothing to switch to.` };
          const i = Math.max(0, monitors.findIndex((m) => m.focused));
          const step = /^(prev|previous)$/i.test(ql) ? -1 : 1;
          target = monitors[(i + step + monitors.length) % monitors.length];
        } else if (/^\d+$/.test(q)) {
          target = monitors[Number(q) - 1] || null;
        } else {
          target = monitors.find((m) => String(m.name).toLowerCase() === ql) || null;
        }
        if (!target) return { ok: false, refused: 'not-found', why: q, answer: `No screen named '${q.slice(0, 40)}'. Screens: ${monitors.map((m) => `${m.name}${m.focused ? ' (focused)' : ''}`).join(', ')}.` };
        try { await dispatch({ monitor: target.name }); }
        catch (err) { return { ok: false, refused: 'failed', why: `screen ${target.name}`, answer: `Hyprland did not switch to the screen ${target.name}: ${err.message}` }; }
        const landed = await until(() => hypr('monitors').catch(() => null), (ms) => (ms || []).some((m) => m.focused && m.name === target.name));
        if (!landed) return { ok: false, refused: 'failed', why: `screen ${target.name}`, answer: `Hyprland did not land on the screen ${target.name}.` };
        return { ok: true, where: `screen ${target.name}`, why: `screen ${target.name}`, answer: `Now on the screen ${target.name}.` };
      }
      const client = pickWindow(clients, win);
      if (!client) {
        const open = clients.filter((c) => c.mapped !== false).slice(0, 8).map((c) => [c.class, c.title].filter(Boolean).join(' — '));
        return { ok: false, refused: 'not-found', why: String(win), answer: `No window matches '${String(win).slice(0, 40)}'. ${open.length ? `Windows: ${open.join('; ')}.` : 'No windows are open.'}` };
      }
      const label = [client.class, client.title].filter(Boolean).join(' — ');
      try { await dispatch({ address: client.address }); }
      catch (err) { return { ok: false, refused: 'failed', why: String(win), answer: `Hyprland did not focus '${label}': ${err.message}` }; }
      const landed = await until(() => hypr('activewindow').catch(() => null), (v) => v && String(v.address).toLowerCase() === String(client.address).toLowerCase());
      if (!landed) return { ok: false, refused: 'failed', why: String(win), answer: `Focus did not land on '${label}'.` };
      return { ok: true, where: `window ${client.class || ''}`, why: String(win), answer: `Now on '${label}'${client.workspace?.id ? ` (workspace ${client.workspace.id})` : ''}.` };
    },
    async mode(on) {
      // while the mode is on, apps are asked to publish their accessibility tree, so a focused password field can be
      // seen at all; the setting is put back as it was when the mode goes off
      const a11y = ['--user', 'PROP', 'org.a11y.Bus', '/org/a11y/bus', 'org.a11y.Status', 'IsEnabled'];
      const as = (verb, ...rest) => exec('busctl', [...a11y.map((v) => (v === 'PROP' ? verb : v)), ...rest], { timeout: 3000 });
      if (!on) { layer.close(); hands.close(); }
      try {
        if (on) {
          turnedOn = String(await as('get-property')).trim() === 'b false';
          if (turnedOn) await as('set-property', 'b', 'true');
        } else if (turnedOn) {
          turnedOn = false;
          await as('set-property', 'b', 'false');
        }
      } catch { /* no a11y bus here */ }
    },
    log(entry) {
      const line = JSON.stringify({ at: new Date().toISOString(), ...entry });
      fs.mkdirSync(stateDir, { recursive: true });
      fs.appendFileSync(path.join(stateDir, 'skydive.jsonl'), line + '\n');
      const runes = path.join(pin, 'bin', 'records', 'runes-append.sh');
      if (fs.existsSync(runes)) {
        const message = [entry.what, entry.where, entry.why].filter(Boolean).join(' · ').slice(0, 300);
        exec('bash', [runes, 'rodd', 'skydive', '--message', message], { timeout: 15000 }).catch(() => {});
      }
    },
    close: () => { layer.close(); hands.close(); },
  };
}
