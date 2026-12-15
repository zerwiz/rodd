// fleet.mjs — "on <machine>, …": the same mode on another machine, run BY that machine (its screen, its walls, its
// overlay, its log), reached over SSH. The request goes as one line of JSON on stdin, never on a command line. The
// pipe stays open while it works, so closing it is "stop". A yes is taken here, from the person, and sent along.
import { spawn } from 'node:child_process';
import { STOP_RE, YES_RE, NO_RE } from '../core/actions.mjs';

// a fixed command: the other machine's own installed window, its own Electron as the node that runs cli.mjs
export const REMOTE = 'd="${XDG_DATA_HOME:-$HOME/.local/share}/ymir-apps/rodd/current"; ELECTRON_RUN_AS_NODE=1 exec "$d/node_modules/electron/dist/electron" "$d/skydive/desktop/cli.mjs"';

export function createFleet({ machines = {}, start = spawn, timeoutMs = 180000 } = {}) {
  let live = null;
  let waiting = null;

  function send(machine, name, args, approved) {
    live?.kill();
    return new Promise((resolve) => {
      const child = start('ssh', ['-o', 'BatchMode=yes', '-o', 'ConnectTimeout=6', machines[machine].ssh, REMOTE], { stdio: ['pipe', 'pipe', 'ignore'] });
      live = child;
      let buf = '';
      let done = false;
      const finish = (result) => { if (!done) { done = true; clearTimeout(timer); resolve(result); } };
      const timer = setTimeout(() => { child.kill(); finish({ output: `${machine} did not answer in time.` }); }, timeoutMs);
      child.stdout.on('data', (d) => {
        buf += d;
        const end = buf.indexOf('\n');
        if (end < 0) return;
        try { finish(JSON.parse(buf.slice(0, end))); } catch { finish({ output: `${machine} answered something I cannot read.` }); }
      });
      child.on('error', () => finish({ output: `I cannot reach ${machine}.` }));
      child.on('exit', () => finish({ output: waiting === null && child.killed ? 'Stopped.' : `I cannot reach ${machine}, or her window is not installed there.` }));
      child.stdin.on('error', () => {});
      child.stdin.write(JSON.stringify({ name, args, approved }) + '\n');
    });
  }

  async function run(machine, name, args, approved = false) {
    if (!Object.hasOwn(machines, machine)) return { output: `I do not know a machine called ${machine}.` };
    const { machine: _drop, ...rest } = args;
    const result = await send(machine, name, rest, approved);
    waiting = result.ask ? { machine, name, args, approved: false } : null;
    return { output: `On ${machine}: ${result.output}`, ask: result.ask };
  }

  const api = {
    tool: (name, args) => run(String(args.machine), name, args),
    asking: () => !!waiting,
    approve() { if (waiting) waiting.approved = true; },
    async confirm() {
      if (!waiting) return { output: 'Nothing is waiting.' };
      if (!waiting.approved) return { output: 'I have not heard you agree. Shall I?' };
      const { machine, name, args } = waiting;
      waiting = null;
      return run(machine, name, args, true);
    },
    stop() { waiting = null; live?.kill(); live = null; },
    heard(text, { partial = false } = {}) {
      const said = String(text || '').trim();
      if (STOP_RE.test(said)) return api.stop();
      if (!waiting || partial) return;
      if (NO_RE.test(said)) waiting = null;
      else if (YES_RE.test(said)) waiting.approved = true;
    },
  };
  return api;
}
