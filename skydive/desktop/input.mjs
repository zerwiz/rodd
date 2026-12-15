// input.mjs — the hands on Wayland: the pointer through Hyprland, buttons and wheel through ydotool (its daemon runs
// only while the mode does), text and keys through wtype.
import { spawn } from 'node:child_process';
import path from 'node:path';
import { GRID } from '../core/protocol.mjs';
import { run } from './exec.mjs';

export function wtypeArgs(keys) {
  const parts = keys.split('+');
  const key = parts.pop();
  return [...parts.flatMap((m) => ['-M', m === 'alt' ? 'alt' : m]), '-k', key, ...parts.reverse().flatMap((m) => ['-m', m])];
}

/** Grid point → the compositor's global logical pixels on that monitor. */
export function globalPoint(action, monitor) {
  return { x: monitor.x + Math.round((action.x / GRID) * (monitor.width - 1)), y: monitor.y + Math.round((action.y / GRID) * (monitor.height - 1)) };
}

const escapeRe = (t) => String(t).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

export function createInput({ env = process.env, exec = run, start = spawn } = {}) {
  let daemon = null;
  let last = null;
  const socket = path.join(env.XDG_RUNTIME_DIR || '/tmp', `rodd-ydotool-${process.pid}.sock`);
  const yd = (args, signal) => exec('ydotool', args, { signal, timeout: 4000, env: { ...env, YDOTOOL_SOCKET: socket } });

  async function cursor() {
    const [x, y] = String(await exec('hyprctl', ['cursorpos'], { timeout: 2000 })).split(',').map((v) => parseInt(v, 10));
    return { x, y };
  }
  async function move({ x, y }, signal) {
    const out = String(await exec('hyprctl', ['dispatch', `hl.dsp.cursor.move({x=${x},y=${y}})`], { signal, timeout: 2000 }));
    if (!out.startsWith('ok')) await exec('hyprctl', ['dispatch', 'movecursor', String(x), String(y)], { signal, timeout: 2000 });
    last = await cursor();
  }
  async function daemonUp() {
    if (daemon && daemon.exitCode === null) return;
    daemon = start('ydotoold', ['-p', socket, '-P', '0600'], { stdio: 'ignore' });
    daemon.on?.('error', () => { daemon = null; });
    await new Promise((r) => setTimeout(r, 600));   // the virtual device needs a moment before the compositor reads it
  }

  return {
    /** A new errand: where the pointer is now is where the person left it. */
    async begin() { last = await cursor(); },
    async userMoved() {
      if (!last) return false;
      const at = await cursor();
      return Math.abs(at.x - last.x) > 24 || Math.abs(at.y - last.y) > 24;
    },
    async perform(action, monitor, signal) {
      // the compositor and the desktop's own openers do these; nothing is typed or clicked, and no shell is involved
      if (action.do === 'launch') { await exec('gtk-launch', [action.app.toLowerCase().replace(/\s+/g, '-')], { signal, timeout: 8000 }); return; }
      if (action.do === 'focus') { await exec('hyprctl', ['dispatch', 'focuswindow', `title:${escapeRe(action.title)}`], { signal, timeout: 3000 }); return; }
      if (action.do === 'url') { await exec('xdg-open', [action.url], { signal, timeout: 8000 }); return; }
      if (action.do === 'open') { await exec('xdg-open', [action.path.replace(/^~(?=\/)/, env.HOME || '~')], { signal, timeout: 8000 }); return; }
      if (action.do === 'type') { await exec('wtype', ['--', action.text], { signal, timeout: 15000 }); return; }
      if (action.do === 'key') { await exec('wtype', wtypeArgs(action.keys), { signal, timeout: 4000 }); return; }
      await daemonUp();
      await move(globalPoint(action, monitor), signal);
      if (signal?.aborted) return;
      if (action.do === 'scroll') { await yd(['mousemove', '-w', '-x', '0', '-y', String(-action.dy)], signal); return; }
      const button = action.button === 'right' ? '0xC1' : '0xC0';
      await yd(action.double ? ['click', '-r', '2', button] : ['click', button], signal);
    },
    close() { daemon?.kill(); daemon = null; last = null; },
  };
}
