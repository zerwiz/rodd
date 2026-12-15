// index.mjs — the desktop mode assembled: config + platform + core session. The window's main process calls this.
import path from 'node:path';
import crypto from 'node:crypto';
import { Skydive } from '../core/session.mjs';
import { TOOL_DEFS, TOOL_NAMES, runTool } from '../core/tools.mjs';
import { loadConfig } from './config.mjs';
import { createDesktopPlatform } from './platform.mjs';

export function createDesktopSkydive({ pin, env = process.env } = {}) {
  const home = env.HOME || '';
  const config = loadConfig(env);
  const platform = createDesktopPlatform({
    pin,
    ymirHome: env.YMIR_HOME || path.join(home, 'Documents/ymirhome'),   // allow-home-default: the one home, resolved then used
    stateDir: path.join(env.XDG_STATE_HOME || path.join(home, '.local/state'), 'rodd'),
    config,
  });
  const skydive = new Skydive({ platform, roads: config.roads, deny: config.deny, sessionId: crypto.randomUUID() });
  return {
    skydive,
    defs: TOOL_DEFS,
    async tool(name, args) {
      if (!TOOL_NAMES.includes(name)) return { output: `unknown tool ${name}` };
      return runTool(skydive, name, args);
    },
    close() { skydive.running?.abort(); platform.close(); },
  };
}
