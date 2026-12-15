// skydive.js — seats Skydive mode in the window: the IPC the page calls, Escape to stop, and the state sent back.
// Only where the desktop half can work (Linux with Hyprland); elsewhere the page gets no screen tools at all.
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { app, ipcMain } = require('electron');
const { seatWake } = require('./wake');

function supported(env = process.env) {
  return process.platform === 'linux' && !!env.HYPRLAND_INSTANCE_SIGNATURE;
}

/** Only the window's own loopback page may ask; an address that is not ours is refused. */
function fromOurPage(event, origin) {
  const url = event?.senderFrame?.url || '';
  return !!origin && url.startsWith(origin + '/');
}

async function seatSkydive(win, { pin, origin }) {
  let desk = null;
  if (supported()) {
    try {
      const mod = await import(pathToFileURL(path.join(__dirname, '..', 'skydive', 'desktop', 'index.mjs')).href);
      desk = mod.createDesktopSkydive({ pin });
    } catch (err) {
      console.error('[rodd] skydive did not start:', err.message);
    }
  }
  const state = () => ({ available: !!desk, on: !!desk?.skydive.on, busy: !!desk?.skydive.running, asking: !!desk?.skydive.errand?.pending || !!desk?.fleet.asking() });
  ipcMain.handle('skydive:defs', (e) => (desk && fromOurPage(e, origin) ? desk.defs : []));
  ipcMain.handle('skydive:state', () => state());
  ipcMain.handle('skydive:tool', async (e, name, args) => {
    if (!desk || !fromOurPage(e, origin)) return { output: 'the screen cannot be looked at from here' };
    return desk.tool(name, args);
  });
  // the person's words (their transcript) and their click: the only two things that can say yes
  ipcMain.handle('skydive:heard', (e, text, partial) => (desk && fromOurPage(e, origin) ? desk.heard(String(text), { partial: !!partial }) : null));
  ipcMain.handle('skydive:answer', async (e, yes) => {
    if (!desk || !fromOurPage(e, origin)) return;
    await desk.answer(!!yes);
    if (!win.isDestroyed()) win.webContents.send('skydive:changed', state());
  });
  if (!desk) return;
  desk.skydive.onChange(() => { if (!win.isDestroyed()) win.webContents.send('skydive:changed', state()); });
  win.webContents.on('before-input-event', (_e, input) => {
    if (input.type === 'keyDown' && input.key === 'Escape' && desk.skydive.on) desk.skydive.setMode(false);
  });
  await seatWake(win, { config: desk.wake, pin, onSleep: () => desk.skydive.setMode(false) });
  app.on('before-quit', () => { desk.skydive.setMode(false).catch(() => {}); desk.close(); });
  win.on('closed', () => desk.close());
}

module.exports = { seatSkydive, supported, fromOurPage };
