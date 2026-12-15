// cli.mjs — one request from another machine's window, run here: this machine's screen, walls, overlay and log.
// stdin: one line {"name","args","approved"}; stdout: one line {"output","ask"}. stdin closing is "stop".
import os from 'node:os';
import path from 'node:path';
import readline from 'node:readline';
import { execFileSync } from 'node:child_process';
import { createDesktopSkydive } from './index.mjs';

// an SSH shell has no desktop of its own: borrow the running session's
export function sessionEnv(showEnvironment, env = process.env) {
  const out = { ...env };
  for (const line of String(showEnvironment).split('\n')) {
    const m = line.match(/^(WAYLAND_DISPLAY|HYPRLAND_INSTANCE_SIGNATURE|XDG_RUNTIME_DIR|XDG_CONFIG_HOME|XDG_STATE_HOME|PATH)=(.*)$/);
    if (m) out[m[1]] = m[2].replace(/^\$'(.*)'$/, '$1');
  }
  return out;
}

async function main() {
  process.env.XDG_RUNTIME_DIR ||= `/run/user/${os.userInfo().uid}`;
  Object.assign(process.env, sessionEnv(execFileSync('systemctl', ['--user', 'show-environment'], { encoding: 'utf8' })));
  const lines = readline.createInterface({ input: process.stdin });
  let desk = null;
  lines.on('close', () => { desk?.close(); process.exit(0); });
  const first = await new Promise((resolve) => lines.once('line', resolve));
  const { name, args = {}, approved } = JSON.parse(first);
  if (!/^screen_(look|point|do)$/.test(name)) throw new Error('not a screen request');
  desk = createDesktopSkydive({ pin: process.env.YMIR_RUNTIME_DIR || path.join(os.homedir(), 'ymir-runtime') });
  await desk.skydive.setMode(true);
  delete args.machine;
  if (approved && name === 'screen_do') desk.skydive.preApproved = true;
  const result = await desk.tool(name, args);
  process.stdout.write(JSON.stringify(result) + '\n');
  // the drawing stays up for its life, then this run leaves nothing behind
  setTimeout(() => { desk.close(); process.exit(0); }, 12000);
}

if (process.argv[1]?.endsWith('cli.mjs')) {
  main().catch((err) => { process.stdout.write(JSON.stringify({ output: `it did not run: ${err.message}` }) + '\n'); process.exit(1); });
}
