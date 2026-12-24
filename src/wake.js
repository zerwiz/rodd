// wake.js — "Hey Vár" in the window: runs the on-device listener while enabled and moves between awake, asleep and
// off. Sleep pauses the live conversation — it mutes the capture path, cancels a reply in flight and closes Skydive
// mode while the session stays open — so "Hey Vár" wakes the same conversation. Wake starts a conversation only when
// none is open. Enabled only by the config:
//   skydive.json  "wake": { "python": "<python with vosk>", "model": "<vosk model folder>", "target": "<optional PipeWire node to hear instead of the default microphone>" }
const path = require('node:path');
const readline = require('node:readline');
const { spawn, execFile } = require('node:child_process');
const { pathToFileURL } = require('node:url');
const { app } = require('electron');

// The page's sleep/awake hooks (patch/sleep.js, wired in patch-ui.py). Sleep pauses and wake resumes the live
// session; neither presses Stop or the orb for an open conversation, so the conversation survives the switch.
const WAKE_PAGE = "window.__roddWake ? window.__roddWake.resume() : null";
const SLEEP_PAGE = "window.__roddWake ? window.__roddWake.pause() : null";
const STATUS_PAGE = "(() => { try { return window.__roddWake ? window.__roddWake.status() : null; } catch { return null; } })()";
const BADGE = (state) => `(() => { let b = document.getElementById('rodd-wake'); if (!b) { b = document.createElement('div'); b.id = 'rodd-wake'; b.style.cssText = 'position:fixed;right:14px;bottom:14px;z-index:2147483000;font:600 12px system-ui;color:#e8dcc4;background:rgba(14,12,9,.85);border:1px solid rgba(201,151,63,.45);border-radius:999px;padding:8px 12px;cursor:pointer'; b.onclick = () => { document.title = 'Rödd · wake-tap ' + Date.now(); }; document.body.appendChild(b); } b.textContent = ${JSON.stringify({ awake: 'Awake', asleep: 'Asleep — listening for “Hey Vár”', off: 'Wake word off — click to turn on' })}[${JSON.stringify(state)}]; })()`;

async function seatWake(win, { config, onSleep, pin }) {
  if (!config?.python || !config?.model) return null;
  const core = await import(pathToFileURL(path.join(__dirname, '..', 'skydive', 'core', 'wake.mjs')).href);
  let state = 'asleep';
  let child = null;
  let closed = false;
  let busyUntil = 0;   // a page hook just ran: let its status settle before the sync poll reads it

  // an explicit "in a call" answer blocks waking; a failed or timed-out guard is not a call
  const inCall = () => new Promise((resolve) => execFile('bash', [path.join(pin, 'bin', 'desk', 'in-call.sh'), 'holder'], { timeout: 8000 }, (err, out) => {
    if (err) { console.error('[rodd] in-call guard could not answer, allowing wake:', err.message); resolve(false); return; }
    resolve(!!String(out).trim());
  }));

  const evaluate = (js) => (win.isDestroyed() ? Promise.resolve(null) : win.webContents.executeJavaScript(js, true).catch(() => null));
  const page = (js) => { void evaluate(js); };
  const badge = () => page(BADGE(state));

  function listen() {
    if (child || closed) return;
    child = spawn(config.python, [path.join(__dirname, '..', 'wake', 'listener.py'), '--model', config.model, '--grammar', JSON.stringify(core.GRAMMAR), ...(config.target ? ['--target', config.target] : [])], { stdio: ['ignore', 'pipe', 'inherit'] });
    child.on('error', (err) => { console.error('[rodd] wake listener:', err.message); child = null; });
    child.on('exit', () => { child = null; });
    readline.createInterface({ input: child.stdout }).on('line', async (line) => {
      let heard;
      try { heard = JSON.parse(line); } catch { return; }
      const event = core.classify(heard.text, heard.conf);
      if (!event) return;
      // a call holds the desk: she does not wake into it
      if (event === 'wake' && await inCall()) {
        console.log('[rodd] wake event wake ignored: a call holds the desk');
        return;
      }
      void move(event);
    });
  }

  async function move(event) {
    const was = state;
    const next = core.next(state, event);
    if (next === state) {
      // every ignored event is said, never a silent no-op
      console.log(`[rodd] wake event ${event} ignored: already ${state}`);
      if (state === 'asleep' && event === 'sleep') {
        // the page may have a live conversation the poll has not seen yet: make sure it is paused
        busyUntil = Date.now() + 800;
        onSleep?.();
        await evaluate(SLEEP_PAGE);
      } else if (state === 'awake' && event === 'wake') {
        busyUntil = Date.now() + 800;
        await evaluate(WAKE_PAGE);
      }
      badge();
      return;
    }
    state = next;
    if (state === 'off') { if (child) { try { child.kill(); } catch {} child = null; } }
    else listen();
    console.log('[rodd] wake state', state);
    if (state === 'off') { badge(); return; }
    busyUntil = Date.now() + 800;
    if (state === 'awake') {
      await evaluate(WAKE_PAGE);
    } else {
      onSleep?.();
      await evaluate(SLEEP_PAGE);
    }
    badge();
  }

  /** Reconcile with the real session: an orb start, a manual stop, a keeper restore or a teardown. */
  async function sync() {
    if (closed || state === 'off' || Date.now() < busyUntil) return;
    const st = await evaluate(STATUS_PAGE);
    if (!st || typeof st !== 'object') return;
    const want = core.fromPage(state, st);
    if (want === state) return;
    state = want;
    console.log('[rodd] wake state synced:', state);
    if (state === 'asleep') onSleep?.();
    badge();
  }

  win.webContents.on('did-finish-load', () => { listen(); badge(); void sync(); });
  win.on('page-title-updated', (_e, title) => { if (title.includes('wake-tap')) void move('tap'); });
  const timer = setInterval(() => { void sync(); }, 1000);
  const stop = () => {
    closed = true;
    clearInterval(timer);
    if (child) { try { child.kill(); } catch {} child = null; }
  };
  app.on('before-quit', stop);
  win.on('closed', stop);
  return { move: (event) => { void move(event); }, state: () => state };
}

module.exports = { seatWake };
