// exec.mjs — one child-process call: bytes in, bytes out, a timeout, and a stop.
import { execFile } from 'node:child_process';

export function run(cmd, args, { input, signal, timeout = 8000, env } = {}) {
  return new Promise((resolve, reject) => {
    const child = execFile(cmd, args, { encoding: 'buffer', maxBuffer: 32 * 1024 * 1024, timeout, signal, env },
      (err, stdout, stderr) => (err ? reject(Object.assign(err, { stderr: String(stderr).slice(0, 400) })) : resolve(stdout)));
    if (input !== undefined) { child.stdin.on('error', () => {}); child.stdin.end(input); }
  });
}
