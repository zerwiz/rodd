// wake.js — "Hey Vár" in the window: runs the on-device listener while enabled and moves between awake, asleep and
// off. Asleep closes the conversation and Skydive mode; awake opens a conversation. Enabled only by the config:
//   skydive.json  "wake": { "python": "<python with vosk>", "model": "<vosk model folder>", "target": "<optional PipeWire node to hear instead of the default microphone>" }
const path = require('node:path');
const readline = require('node:readline');
const { spawn, execFile } = require('node:child_process');
const { pathToFileURL } = require('node:url');
const { app } = require('electron');

// the page's own controls (the engine's face): the orb, #main-circle, starts a conversation while it is state-idle;
// the stop button, #stop-btn, ends one
const WAKE_JS = "(() => { const c = document.getElementById('main-circle'); if (c && c.classList.contains('state-idle')) c.click(); })()";
// the stop button is always laid out and only faded out when idle, so "is it there" is its opacity, not offsetParent
const SLEEP_JS = "(() => { const s = document.getElementById('stop-btn'); if (s && getComputedStyle(s).opacity !== '0') s.click(); })()";
const BADGE = (state) => `(() => { let b = document.getElementById('rodd-wake'); if (!b) { b = document.createElement('div'); b.id = 'rodd-wake'; b.style.cssText = 'position:fixed;right:14px;bottom:14px;z-index:2147483000;font:600 12px system-ui;color:#e8dcc4;background:rgba(14,12,9,.85);border:1px solid rgba(201,151,63,.45);border-radius:999px;padding:8px 12px;cursor:pointer'; b.onclick = () => { document.title = 'Rödd · wake-tap ' + Date.now(); }; document.body.appendChild(b); } b.textContent = ${JSON.stringify({ awake: 'Awake', asleep: 'Asleep — listening for “Hey Vár”', off: 'Wake word off — click to turn on' })}[${JSON.stringify(state)}]; })()`;

async function seatWake(win, { config, onSleep, pin }) {
  if (!config?.python || !config?.model) return null;
  const core = await import(pathToFileURL(path.join(__dirname, '..', 'skydive', 'core', 'wake.mjs')).href);
  let state = 'asleep';
  let child = null;
  const inCall = () => new Promise((resolve) => execFile('bash', [path.join(pin, 'bin', 'desk', 'in-call.sh'), 'holder'], { timeout: 8000 }, (err, out) => resolve(!!err || !!String(out).trim())));
  const page = (js) => { if (!win.isDestroyed()) win.webContents.executeJavaScript(js, true).catch(() => {}); };
  function listen() {
    if (child) return;
    child = spawn(config.python, [path.join(__dirname, '..', 'wake', 'listener.py'), '--model', config.model, '--grammar', JSON.stringify(core.GRAMMAR), ...(config.target ? ['--target', config.target] : [])], { stdio: ['ignore', 'pipe', 'inherit'] });
    child.on('error', (err) => { console.error('[rodd] wake listener:', err.message); child = null; });
    child.on('exit', () => { child = null; });
    readline.createInterface({ input: child.stdout }).on('line', async (line) => {
      let heard;
      try { heard = JSON.parse(line); } catch { return; }
      const event = core.classify(heard.text, heard.conf);
      // a call holds the desk: she does not wake into it
      if (event && !(event === 'wake' && await inCall())) move(event);
    });
  }
  function move(event) {
    const was = state;
    state = core.next(state, event);
    if (state === 'off') { child?.kill(); child = null; } else listen();
    page(BADGE(state));
    if (state === was) return;
    console.log('[rodd] wake state', state);
    if (state === 'awake') page(WAKE_JS);
    else { page(SLEEP_JS); onSleep?.(); }
  }
  win.webContents.on('did-finish-load', () => { listen(); page(BADGE(state)); });
  win.on('page-title-updated', (_e, title) => { if (title.includes('wake-tap')) move('tap'); });
  app.on('before-quit', () => child?.kill());
  win.on('closed', () => child?.kill());
  return { move, state: () => state };
}

module.exports = { seatWake };
