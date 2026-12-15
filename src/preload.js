// preload.js — the one bridge between the page and Skydive mode. The page gets a few calls and nothing else: no Node,
// no file, no command. The main process checks who is asking.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('roddSkydive', {
  defs: () => ipcRenderer.invoke('skydive:defs'),
  tool: (name, args) => ipcRenderer.invoke('skydive:tool', String(name), args || {}),
  state: () => ipcRenderer.invoke('skydive:state'),
  heard: (text, partial) => ipcRenderer.invoke('skydive:heard', String(text), !!partial),
  answer: (yes) => ipcRenderer.invoke('skydive:answer', !!yes),
  onState: (fn) => { ipcRenderer.on('skydive:changed', (_e, s) => fn(s)); },
});
