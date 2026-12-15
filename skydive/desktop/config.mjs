// config.mjs — the model roads and the operator's own deny words, read from the window's config folder
// (${XDG_CONFIG_HOME:-~/.config}/rodd/skydive.json), never from this repository. Keys are named, never stored:
//   "keyFrom": "env:NAME" | "pi:<provider>" (a key pi already holds) | "file:<path>"
import fs from 'node:fs';
import path from 'node:path';

export function configPath(env = process.env) {
  return path.join(env.XDG_CONFIG_HOME || path.join(env.HOME || '', '.config'), 'rodd', 'skydive.json');
}

export function readKey(from, env = process.env) {
  const [kind, ...rest] = String(from || '').split(':');
  const name = rest.join(':');
  try {
    if (kind === 'env') return env[name] || '';
    if (kind === 'file') return fs.readFileSync(name.replace(/^~(?=\/)/, env.HOME || '~'), 'utf8').trim();
    if (kind === 'pi') return JSON.parse(fs.readFileSync(path.join(env.HOME || '', '.pi/agent/auth.json'), 'utf8'))[name]?.key || '';
  } catch { return ''; }
  return '';
}

export function loadConfig(env = process.env) {
  let raw = {};
  try { raw = JSON.parse(fs.readFileSync(configPath(env), 'utf8')); }
  catch (err) { if (err.code !== 'ENOENT') console.error('[skydive] the config is unreadable:', err.message); }
  let roads = Array.isArray(raw.roads) ? raw.roads : [];
  if (!roads.length && env.RODD_SKYDIVE_BASE_URL && env.RODD_SKYDIVE_MODEL) {
    roads = [{ name: 'env', baseUrl: env.RODD_SKYDIVE_BASE_URL, model: env.RODD_SKYDIVE_MODEL, keyFrom: 'env:RODD_SKYDIVE_KEY' }];
  }
  // other machines, by the name the person says: { "name": { "ssh": "<host alias>" } }
  const machines = Object.fromEntries(Object.entries(raw.machines || {})
    .filter(([name, m]) => /^[\w-]+$/.test(name) && /^[\w][\w.@-]*$/.test(m?.ssh || '')));
  return {
    machines,
    wake: raw.wake?.python && raw.wake?.model
      ? { python: String(raw.wake.python), model: String(raw.wake.model), target: /^[\w.:-]+$/.test(raw.wake.target || '') ? raw.wake.target : '' }
      : null,
    roads: roads.filter((r) => r && r.baseUrl && r.model).map((r) => ({ ...r, name: r.name || r.model, key: readKey(r.keyFrom, env) })),
    deny: Array.isArray(raw.deny) ? raw.deny.filter((d) => typeof d === 'string' && d) : [],
    ocr: raw.ocr !== false,
    maxSide: Number(raw.maxSide) > 400 ? Number(raw.maxSide) : 1568,
  };
}
