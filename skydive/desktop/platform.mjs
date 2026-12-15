// platform.mjs — the desktop half of the mode (Wayland · Hyprland): what is on the screen, one still picture of
// it, the drawing layer and the log. The walls and the model road are core's; this file only reports and draws.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { run } from './exec.mjs';
import { focusedMonitor, hitsWindow, popupBoxes, visibleWindows } from './hypr.mjs';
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
