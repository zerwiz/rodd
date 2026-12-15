// overlay.mjs — drives the Quickshell drawing layer (skydive/overlay/shell.qml) over its IPC.
import { spawn } from 'node:child_process';
import { toPixels } from '../core/protocol.mjs';
import { run } from './exec.mjs';

export function overlayPayload(marks, screen, ttl = 12000) {
  return { screen: screen.name, ttl, marks: marks.map((m) => toPixels(m, screen.width, screen.height)) };
}

export function createOverlay({ dir, qs = 'qs', exec = run, start = spawn } = {}) {
  let child = null;
  const call = async (...args) => String(await exec(qs, ['-p', dir, 'ipc', 'call', 'skydive', ...args], { timeout: 3000 }));
  async function ensure() {
    // one already drawing (an earlier one-shot run) is used, never doubled
    try { if ((await call('ping')).includes('pong')) return; } catch { /* none yet */ }
    if (!child || child.exitCode !== null) {
      child = start(qs, ['-p', dir], { stdio: 'ignore' });
      child.on?.('error', () => { child = null; });
    }
    for (let i = 0; i < 25; i++) {
      try { if ((await call('ping')).includes('pong')) return; } catch { /* still starting */ }
      await new Promise((r) => setTimeout(r, 120));
    }
    throw new Error('the drawing layer did not start (quickshell)');
  }
  return {
    async draw(marks, screen) { await ensure(); await call('draw', JSON.stringify(overlayPayload(marks, screen))); },
    async clear() { if (child && child.exitCode === null) { try { await call('clear'); } catch { this.close(); } } },
    close() { child?.kill(); child = null; },
  };
}
