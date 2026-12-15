// door.mjs — a phone's Skydive question, on Rödd's host: one JSON request on stdin, one JSON reply on stdout.
// The walls, the shapes and the roads are the shared core's; the phone holds no model key.
import { pathToFileURL } from 'node:url';
import { checkWalls } from './core/walls.mjs';
import { actingBody, parseActing } from './core/actions.mjs';
import { loadConfig } from './desktop/config.mjs';

export async function answer(request, { roads, deny = [], fetchImpl = globalThis.fetch } = {}) {
  const wall = checkWalls(request.context, deny);
  if (!wall.ok) return { answer: wall.reason, marks: [], actions: [], refused: wall.kind };
  const failures = [];
  for (const road of roads) {
    const headers = { 'Content-Type': 'application/json', 'User-Agent': 'rodd-skydive/1' };
    if (road.key) headers.Authorization = `Bearer ${road.key}`;
    if (road.sessionHeader) headers[road.sessionHeader] = `rodd-phone-${String(request.session || 'x').slice(0, 40)}`;
    try {
      const res = await fetchImpl(`${road.baseUrl.replace(/\/$/, '')}/chat/completions`, { method: 'POST', headers,
        body: JSON.stringify(actingBody(road, request)), signal: AbortSignal.timeout(road.timeoutMs || 25000) });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const content = (await res.json())?.choices?.[0]?.message?.content;
      if (!content) throw new Error('an empty answer');
      return { ...parseActing(content), road: road.name };
    } catch (err) {
      failures.push(`${road.name}: ${err.message}`);
    }
  }
  throw new Error(roads.length ? `no model answered (${failures.join('; ')})` : 'no vision model is configured');
}

async function main() {
  let raw = '';
  for await (const chunk of process.stdin) raw += chunk;
  const config = loadConfig(process.env);
  process.stdout.write(JSON.stringify(await answer(JSON.parse(raw), config)));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch((err) => { process.stderr.write(err.message); process.exit(1); });
}
