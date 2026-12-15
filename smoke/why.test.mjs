// why.test.mjs — every failure Rödd can meet becomes a sentence and one action, headless (plan 271).
import { explain, sayWhy } from "../patch/why.js";
const cases = [
  ["the raw WebSocket error that used to read [object Event]", { type: "error" }, { engine_up: false }, "engine-down"],
  ["a dropped line while the engine answers", { type: "close" }, { engine_up: true }, "line-dropped"],
  ["a dropped line is never blamed on a call it did not prove", new Error("Realtime transport disconnected"), { engine_up: true, mic_holder: "Discord" }, "line-dropped"],
  ["getUserMedia: device busy", Object.assign(new Error("Could not start audio source"), { name: "NotReadableError" }), { mic_holder: "Discord" }, "mic-held"],
  ["getUserMedia: refused", Object.assign(new Error("x"), { name: "NotAllowedError" }), {}, "mic-refused"],
  ["getUserMedia: none", Object.assign(new Error("x"), { name: "NotFoundError" }), {}, "mic-missing"],
  ["the head refused the key", new Error("401 Unauthorized"), {}, "head-refused"],
  ["the one seat is taken", new Error("session_limit_reached"), {}, "seat-busy"],
];
let bad = 0;
for (const [what, err, desk, want] of cases) {
  const w = explain(err, desk), line = sayWhy(w);
  const ok = w.cause === want && !/object Event/.test(line) && w.sentence && w.action;
  console.log(`${ok ? "ok  " : "FAIL"} ${what} -> ${w.cause}: ${line}`);
  if (!ok) bad = 1;
}

// ── plan 259 B2e: the four rules, on a virtual clock ──
import { recover, explain as ex, noteFatalDuringRecovery } from "../patch/why.js";
import { execSync } from "node:child_process";
let bad2 = 0; const chk = (ok, what) => { console.log(`${ok ? "ok  " : "FAIL"} ${what}`); if (!ok) bad2 = 1; };
const vclock = () => { let t = 0; return { sleep: async (ms) => { t += ms; }, at: () => t, now: () => new Date(2026, 10, 12, 14, 5, 3 + Math.floor(t / 1000)) }; };

chk(ex({ name: "NotFoundError" }, { inputs: 0 }).cause === "no-input", "rule 1: no microphone is shown as a state ('no-input'), not a mute");

{ // lost once, the second try works: within 5 s, said with the time, ONE record
  const c = vclock(); let n = 0; const said = [], posted = [];
  const ok = await recover({ err: { type: "close" }, why: ex({ type: "close" }, { engine_up: true }),
    restart: async () => { n += 1; if (n === 1) noteFatalDuringRecovery(); }, say: (t) => said.push(t),
    post: async (r) => posted.push(r), sleep: c.sleep, now: c.now });
  chk(ok && n === 2 && c.at() < 5000, `rule 2: re-opened on its own on try ${n}, at ${c.at()} ms (< 5000)`);
  chk(/lost at 14:05:03, re-opened at 14:05:0\d\./.test(said[0] || ""), `rule 3: named in words with the time: "${said[0]}"`);
  chk(posted.length === 1 && posted[0].reopened_at, "rule 4: exactly one record for the loss");
}
{ // never comes back: three tries, honest words, still one record, no loop
  const c = vclock(); let n = 0; const said = [], posted = [];
  const ok = await recover({ err: 1, why: ex({ type: "close" }, { engine_up: true }),
    restart: async () => { n += 1; noteFatalDuringRecovery(); }, say: (t) => said.push(t),
    post: async (r) => posted.push(r), sleep: c.sleep, now: c.now });
  chk(!ok && n > 3 && c.at() >= 600000 && c.at() < 700000 && posted.length === 1 && /could not be re-opened/.test(said.at(-1)),
    `a stream that never returns: knocked ${n} times over ${Math.round(c.at() / 1000)} s with growing waits, said plainly at the end, one record, no endless loop`);
}
{ // the line is lost and the engine comes back MINUTES later (idle-stopped, woken): re-opened by itself, still one record
  const c = vclock(); let n = 0; const said = [], posted = [];
  const ok = await recover({ err: 1, why: ex({ type: "close" }, { engine_up: true }),
    restart: async () => { n += 1; if (c.at() < 90000) noteFatalDuringRecovery(); }, say: (t) => said.push(t),
    post: async (r) => posted.push(r), sleep: c.sleep, now: c.now });
  chk(ok && n > 3 && c.at() >= 90000 && posted.length === 1 && posted[0].reopened_at && /re-opened at/.test(said.at(-1)),
    `a line lost for 90 s comes back by itself on try ${n} (${Math.round(c.at() / 1000)} s), said with the time, one record`);
  chk(said.some((t) => /still trying to re-open/.test(t)), "while it waits the window says it is still trying");
}
{ let n = 0;
  const ok = await recover({ err: 1, why: ex(new Error("401 Unauthorized"), {}), restart: async () => { n += 1; }, say() {}, sleep: async () => {} });
  chk(!ok && n === 0, "a refused key is not 'a lost stream': no blind retries");
}
// ── plan 275 (2026-11-13): an engine still starting is waited for, and every loss is named for what it was ──
chk(ex({ type: "error" }, { engine_up: false, engine_starting: true }).cause === "engine-starting",
  "an engine whose process lives but whose port is shut is 'starting', not 'down'");
{ // starting: waited for, said so while waiting, ONE knock once it answers, honest words after
  const c = vclock(); let n = 0, polls = 0; const said = [];
  const ok = await recover({ err: { type: "error" }, why: ex({ type: "error" }, { engine_up: false, engine_starting: true }),
    probe: async () => (++polls < 12 ? { engine_up: false, engine_starting: true } : { engine_up: true }),
    restart: async () => { n += 1; }, say: (t) => said.push(t), sleep: c.sleep, now: c.now });
  chk(ok && n === 1 && polls === 12, `a starting engine is waited for (${polls} looks) and knocked on once (${n})`);
  chk(said.some((t) => /is starting — Rödd connects/.test(t)), "while it starts the window says so, not 'microphone lost'");
  chk(/^The voice engine was starting at 14:05:03; connected at 14:05:\d\d\.$/.test(said.at(-1) || ""), `said after: "${said.at(-1)}"`);
  chk(!said.some((t) => /Microphone/.test(t)), "never blames the microphone for an engine that was starting");
}
{ // starting forever: the wait is bounded, then the ordinary knocks, then honest words
  const c = vclock(); let n = 0; const said = [];
  const ok = await recover({ err: 1, why: ex(1, { engine_up: false, engine_starting: true }),
    probe: async () => ({ engine_up: false, engine_starting: true }),
    restart: async () => { n += 1; noteFatalDuringRecovery(); }, say: (t) => said.push(t), sleep: c.sleep, now: c.now });
  chk(!ok && n > 3 && c.at() <= 640000 && /never answered/.test(said.at(-1) || ""), `a start that never ends is bounded (ten minutes, then honest words) (${Math.round(c.at() / 1000)} s, ${n} knocks)`);
}
{ // the one seat held: patient knocks, the second works, named as the seat
  const c = vclock(); let n = 0; const said = [];
  const ok = await recover({ err: 1, why: ex(new Error("session_limit_reached"), {}),
    restart: async () => { n += 1; if (n === 1) noteFatalDuringRecovery(); }, say: (t) => said.push(t), sleep: c.sleep, now: c.now });
  chk(ok && n === 2 && c.at() >= 8000 && /^The voice's one seat lost/.test(said.at(-1) || ""), `a held seat is knocked on patiently: try ${n} at ${c.at()} ms`);
}
{ // a dropped line is named as the line
  const c = vclock(); const said = [];
  await recover({ err: { type: "close" }, why: ex({ type: "close" }, { engine_up: true }),
    restart: async () => {}, say: (t) => said.push(t), sleep: c.sleep, now: c.now });
  chk(/^The line to the voice engine lost at/.test(said.at(-1) || ""), `a dropped line is named as the line: "${said.at(-1)}"`);
}
{ // a stopped engine that never answers: the window offers the one action that can raise it (2026-12-05)
  const c = vclock(); const offered = [];
  const ok = await recover({ err: 1, why: ex({ type: "error" }, { engine_up: false }),
    probe: async () => ({ engine_up: false }),
    restart: async () => { noteFatalDuringRecovery(); }, say: () => {}, sleep: c.sleep, now: c.now,
    offerStart: (r) => offered.push(r) });
  chk(!ok && offered.length === 1 && typeof offered[0] === "function", `a down engine offers the start button once (${offered.length})`);
}
{ // a line that re-opens offers nothing
  const c = vclock(); const offered = []; let n = 0;
  await recover({ err: { type: "close" }, why: ex({ type: "close" }, { engine_up: true }),
    restart: async () => { n += 1; if (n === 1) noteFatalDuringRecovery(); }, say: () => {}, sleep: c.sleep, now: c.now,
    offerStart: (r) => offered.push(r) });
  chk(offered.length === 0, "a session that comes back never shows the start button");
}
// ── 2026-12-13: through the gate (a phone on rodd.<domain>) the toolbox is /toolbox on the page's origin ──
import { toolboxBase } from "../patch/why.js";
import { readFileSync } from "node:fs";
for (const [loc, want, what] of [
  [null, "http://127.0.0.1:8891", "no page (a test, a worker): loopback"],
  [{ hostname: "127.0.0.1", href: "http://127.0.0.1:8892/" }, "http://127.0.0.1:8891", "the desk window: loopback"],
  [{ hostname: "localhost", href: "http://localhost:8892/" }, "http://127.0.0.1:8891", "localhost: loopback"],
  [{ hostname: "rodd.example.org", href: "https://rodd.example.org/index.html?v=1" }, "https://rodd.example.org/toolbox", "through the gate: /toolbox on the page's origin"],
]) chk(toolboxBase(loc) === want, `toolbox: ${what} (${toolboxBase(loc)})`);
{
  const patch = readFileSync(new URL("../patch/patch-ui.py", import.meta.url), "utf8");
  const bare = patch.split("\n").filter((l) => l.includes("127.0.0.1:8891") && !l.includes("location.hostname"));
  chk(bare.length === 0, `no injected script names the toolbox by loopback alone (${bare.length})`);
}
let hits = "";
try { hits = execSync("grep -rnE '(restart|stop|kill).*(pipewire|wireplumber)' start.sh stop.sh setup.sh src patch --include=*.sh --include=*.js --include=*.py --include=*.mjs | grep -v -E 'never|NEVER|test|law|LAW|//|#' || true", { encoding: "utf8" }); } catch {}
chk(hits.trim() === "", "never restarts pipewire or wireplumber as a remedy (searched Rödd, the voice door, the guard)");
process.exit(bad || bad2);
