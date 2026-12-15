// index.mjs — the desktop mode assembled: config + platform + core session. The window's main process calls this.
import path from 'node:path';
import crypto from 'node:crypto';
import { Skydive } from '../core/session.mjs';
import { toolDefs, TOOL_NAMES, runTool } from '../core/tools.mjs';
import { createFleet } from './fleet.mjs';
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
  const fleet = createFleet({ machines: config.machines });
  return {
    skydive,
    fleet,
    wake: config.wake,
    defs: toolDefs(Object.keys(config.machines)),
    async tool(name, args = {}) {
      if (!TOOL_NAMES.includes(name)) return { output: `unknown tool ${name}` };
      // "stop" and the mode reach the other machine too
      if (name === 'screen_stop' || (name === 'skydive_mode' && !args.on)) fleet.stop();
      if (args.machine && /^screen_(look|point|do)$/.test(name)) {
        if (!skydive.on) return { output: 'Skydive mode is off. Ask to watch the screen first.' };
        return fleet.tool(name, args);
      }
      if (name === 'screen_confirm' && fleet.asking()) return fleet.confirm();
      return runTool(skydive, name, args);
    },
    async heard(text, opts) {
      if (skydive.on) fleet.heard(text, opts);
      return skydive.heard(text, opts);
    },
    async answer(yes) {
      if (fleet.asking()) { if (!yes) return fleet.stop(); fleet.approve(); return fleet.confirm(); }
      if (!yes) return skydive.deny_();
      if (skydive.approve()) return skydive.confirm();
    },
    close() { fleet.stop(); skydive.running?.abort(); platform.close(); },
  };
}
