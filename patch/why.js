// why.js — Rödd says WHY, in a sentence and one action (plan 271 piece 3).
//
// A failed connect used to print `[object Event]`: a WebSocket error is an Event, not an Error,
// and String() of it says nothing. This maps every failure to ONE sentence and ONE action.
// `explain` is pure (so it can be tested headless with node); `roddWhy` asks the toolbox's
// /desk door for the two facts a browser cannot know: is the engine answering, and who holds
// the microphone.
//
// Causes: engine down · microphone held · microphone refused/missing · head refused · seat busy.

// Where the toolbox answers. In the desk window the page is on loopback and the toolbox is 127.0.0.1:8891. Through
// the gate (rodd.<domain>, from a phone) 127.0.0.1 is the PHONE, so /desk never answered, the start button was never
// offered and a call after a quiet spell could not wake the engine (2026-12-13, "Couldn't connect the call"); the gate
// serves the toolbox at /toolbox on the page's own origin.
export function toolboxBase(loc = typeof location !== "undefined" ? location : null) {
  const host = loc && loc.hostname ? String(loc.hostname) : "";
  if (!host || /^(127\.0\.0\.1|localhost|\[?::1\]?)$/.test(host)) return "http://127.0.0.1:8891";
  return new URL("toolbox", loc.href).href.replace(/\/$/, "");
}
const TOOLBOX = toolboxBase();

/** @param {unknown} err @param {{engine_up?: boolean, engine_port?: number, mic_holder?: string, mic_bluetooth?: boolean}} [desk] */
export function explain(err, desk = {}) {
  const raw = err instanceof Error ? `${err.name}: ${err.message}` : (err && err.type ? `event:${err.type}` : String(err));
  const name = err && err.name ? String(err.name) : "";
  const holder = desk.mic_holder || "";

  // the engine allows one session; a leaked slot refuses every newcomer
  if (/session_limit_reached|session limit|busy/i.test(raw)) {
    return { cause: "seat-busy",
      sentence: "The voice's one seat is already taken — another Rödd window, or a session that never closed, still holds it.",
      action: "Close the other Rödd window, or restart the engine: apps/rodd/start.sh" };
  }
  // the head (the model behind the voice) said no
  if (/\b(401|403)\b|unauthori[sz]ed|forbidden|invalid api key|api key/i.test(raw)) {
    return { cause: "head-refused",
      sentence: "The model behind the voice refused the key it was given.",
      action: "Open Settings → the head, and pick or re-enter its key." };
  }
  if (/\b(400|404|500|502|503)\b|model not found|failed to load/i.test(raw) && !/transport|socket/i.test(raw)) {
    return { cause: "head-refused",
      sentence: "The model behind the voice would not answer (it may be loading, or the name is not one the rail serves).",
      action: "Open Settings → the head, and pick another model, or try again in a few seconds." };
  }
  // rule 1 (plan 259 B2e): never assume a device. No input at all is a STATE, said as one — a missing
  // stream looks exactly like a mute, and Rödd must not pretend to be recording.
  if (desk.inputs === 0 || (name === "NotFoundError" && desk.inputs === 0)) {
    return { cause: "no-input",
      sentence: "There is no microphone on this machine right now, so nothing is being recorded.",
      action: "Plug in or switch on a microphone; Rödd will re-open the stream on its own." };
  }
  if (/microphone stream lost|track ended/i.test(raw)) {
    return { cause: "mic-lost",
      sentence: holder ? `The microphone stream ended while ${holder} also holds a microphone.` : "The microphone stream ended by itself.",
      action: "Rödd is re-opening it; nothing needs restarting (never the sound server)." };
  }
  // the microphone: the page's own getUserMedia failures carry a DOMException name
  if (name === "NotReadableError" || name === "AbortError" || /could not start audio source|device in use/i.test(raw)) {
    return { cause: "mic-held",
      sentence: holder ? `The microphone is held by ${holder}.` : "Another program is holding the microphone.",
      action: holder ? `Mute or leave ${holder}, then click the orb again.` : "Close the program using the microphone, then click the orb again." };
  }
  if (name === "NotAllowedError" || name === "SecurityError" || /permission denied|not allowed/i.test(raw)) {
    return { cause: "mic-refused",
      sentence: "This window was not allowed to use the microphone.",
      action: "Allow the microphone for Rödd in the system's privacy settings, then click the orb again." };
  }
  if (name === "NotFoundError" || name === "OverconstrainedError" || /requested device not found/i.test(raw)) {
    return { cause: "mic-missing",
      sentence: "No microphone was found" + (desk.mic_bluetooth ? " (the headset may have switched profile)" : "") + ".",
      action: "Plug in or select a microphone in Settings → audio, then click the orb again." };
  }
  // a socket that would not open or dropped, with nothing else said: ask who is at fault
  if (desk.engine_up === false && desk.engine_starting) {
    return { cause: "engine-starting",
      sentence: "The voice engine is still starting — it loads its ear, its voice and its mind.",
      action: "Rödd connects the moment it answers; nothing needs doing." };
  }
  if (desk.engine_up === false) {
    return { cause: "engine-down",
      sentence: "The voice engine is not running, so there is nothing to talk to.",
      action: "Press Start the voice engine." };
  }
  if (/transport|socket|event|disconnected|network|failed to fetch/i.test(raw)) {
    return { cause: "line-dropped",
      sentence: "The line to the voice engine dropped, though the engine is still answering.",
      action: "Click the orb to connect again; if it repeats, restart the engine: apps/rodd/start.sh" };
  }
  const clean = raw.replace(/^Error: /, "").slice(0, 160);
  return { cause: "unknown", sentence: `Rödd stopped: ${clean}`, action: "Click the orb to try again." };
}

export async function roddWhy(err) {
  let desk = {};
  try {
    const r = await fetch(`${TOOLBOX}/desk`, { cache: "no-store" });
    if (r.ok) desk = await r.json();
  } catch { /* the toolbox itself being away is a fact explain() can use: desk stays {} */ }
  return explain(err, desk);
}

/** the one line the caption shows: sentence, then the action */
export function sayWhy(why) {
  return `${why.sentence} ${why.action}`;
}

// ── rules 2–4 of plan 259 B2e: reconnect on its own, say what was lost with the time, one record ──
//
// Rödd re-opens a lost stream IN PLACE — bounded: three tries inside five seconds — before asking a
// person to do anything. It never restarts pipewire, wireplumber or any audio unit: the sound
// server is shared, and that remedy drops every other client in the same second.

/** causes where the stream, not the setup, went away — worth re-opening on our own */
export const RECOVERABLE = new Set(["line-dropped", "mic-lost", "mic-held", "mic-missing", "no-input", "engine-down",
                                    "engine-starting", "seat-busy"]);
export const RETRY_DELAYS_MS = [800, 2200, 4000]; // the last attempt starts before the 5 s mark
// plan 275 (2026-11-13): a seat held by a session that never closed is freed when the engine notices the dead
// socket — seconds, not milliseconds — so a busy seat is knocked on patiently instead of three times in five seconds
export const SEAT_DELAYS_MS = [3000, 8000, 15000];
export const START_WAIT_MS = 120000, START_POLL_MS = 2000;
// 2026-12-15: three tries in five seconds was the whole of it, so one lost line (a phone changing network, an
// engine woken from idle) fell to "could not be re-opened" for good. After the quick knocks the window keeps
// knocking, slower and slower, for ten minutes. Only a loss of the LINE or the engine is waited out this way:
// a refused key or a refused microphone still ends at once.
export const SLOW_CAUSES = new Set(["line-dropped", "engine-down", "engine-starting", "seat-busy"]);
export const SLOW_DELAYS_MS = [5000, 10000, 20000, 30000];   // then 30 s each, until the budget is spent
export const RECONNECT_BUDGET_MS = 600000;

/** what was lost, in words: the window used to say "Microphone stream" for every cause, even an engine still starting */
export function lostWhat(cause) {
  if (cause === "engine-starting" || cause === "engine-down") return "The voice engine";
  if (cause === "line-dropped") return "The line to the voice engine";
  if (cause === "seat-busy") return "The voice's one seat";
  return "Microphone stream";
}

/** ask the toolbox's /desk door; {} when it does not answer */
export async function deskNow() {
  try { const r = await fetch(`${TOOLBOX}/desk`, { cache: "no-store" }); if (r.ok) return await r.json(); } catch { /* away */ }
  return {};
}

export const clock = (d = new Date()) => d.toTimeString().slice(0, 8);

/** the sentence a person reads, with the times */
export function lossSentence(what, lostAt, reopenedAt) {
  return reopenedAt
    ? `${what} lost at ${lostAt}, re-opened at ${reopenedAt}.`
    : `${what} lost at ${lostAt} and could not be re-opened.`;
}

let recovering = false;
let failedThisTry = false;
/** the fatal-error path calls this when a re-open attempt itself failed */
export function noteFatalDuringRecovery() { if (recovering) { failedThisTry = true; return true; } return false; }

/**
 * @param {{err: unknown, why: {cause: string, sentence: string, action: string},
 *          restart: () => Promise<unknown>, say: (text: string, kind?: string) => void,
 *          post?: (row: object) => Promise<unknown>, sleep?: (ms: number) => Promise<void>, now?: () => Date}} o
 * @returns {Promise<boolean>} whether the stream came back
 */
export async function recover(o) {
  if (recovering || !RECOVERABLE.has(o.why.cause)) return false;
  const sleep = o.sleep || ((ms) => new Promise((r) => setTimeout(r, ms)));
  const now = o.now || (() => new Date());
  const lostD = now(), lostAt = clock(lostD), what = lostWhat(o.why.cause);
  const probe = o.probe || deskNow;
  recovering = true;
  let reopenedAt = null, tries = 0, prev = 0;
  try {
    // an engine still starting is waited for, saying so, and knocked on only once it answers
    if (o.why.cause === "engine-starting") {
      for (let waited = 0; waited < START_WAIT_MS; waited += START_POLL_MS) {
        o.say(`The voice engine is starting — Rödd connects the moment it answers (${Math.max(0, Math.round((now() - lostD) / 1000))} s).`, "muted");
        await sleep(START_POLL_MS);
        const d = await probe();
        if (d.engine_up) break;
        if (d.engine_up === false && !d.engine_starting) break;   // it died while starting: fall to the knocks below
      }
    }
    const delays = o.why.cause === "seat-busy" ? SEAT_DELAYS_MS : RETRY_DELAYS_MS;
    for (const at of delays) {
      await sleep(at - prev); prev = at; tries += 1;
      failedThisTry = false;
      try { await o.restart(); } catch { failedThisTry = true; }
      await sleep(300);
      if (!failedThisTry) { reopenedAt = clock(now()); break; }
    }
    // the slow phase: keep knocking with a growing wait, saying so, until the budget is spent
    if (!reopenedAt && SLOW_CAUSES.has(o.why.cause)) {
      const budget = o.budgetMs ?? RECONNECT_BUDGET_MS;
      for (let i = 0; now() - lostD < budget; i += 1) {
        const wait = SLOW_DELAYS_MS[Math.min(i, SLOW_DELAYS_MS.length - 1)];
        o.say(`${what} lost at ${lostAt} — still trying to re-open it (attempt ${tries + 1}, next in ${Math.round(wait / 1000)} s).`, "muted");
        await sleep(wait); tries += 1;
        failedThisTry = false;
        try { await o.restart(); } catch { failedThisTry = true; }
        await sleep(300);
        if (!failedThisTry) { reopenedAt = clock(now()); break; }
      }
    }
  } finally { recovering = false; }
  const said = o.why.cause === "engine-starting"
    ? (reopenedAt ? `The voice engine was starting at ${lostAt}; connected at ${reopenedAt}.`
                  : `The voice engine was starting at ${lostAt} and never answered.`)
    : lossSentence(what, lostAt, reopenedAt);
  o.say(reopenedAt ? said : `${said} ${o.why.action}`, reopenedAt ? "muted" : "error");
  console.log("[rodd] " + said + ` (${tries} attempt${tries === 1 ? "" : "s"})`);
  if (o.post) {
    try { await o.post({ id: lostD.toISOString().slice(0, 19), what, cause: o.why.cause, lost_at: lostAt,
                          reopened_at: reopenedAt, attempts: tries, said }); } catch { /* the record is best-effort; the log line above stands */ }
  }
  // a stopped engine cannot be raised by the orb (2026-12-05): offer the one action that can
  if (!reopenedAt && (o.why.cause === "engine-down" || o.why.cause === "engine-starting")) {
    (o.offerStart || showStartEngine)(o.restart);
  }
  return reopenedAt !== null;
}

// ── the button that starts a stopped engine ───────────────────────────────────
// A stopped engine is a NORMAL state — the idle watcher lowers it after five quiet minutes — but
// the orb can only connect to one that is already answering, so the window used to end in words
// with no hand to act on them. One press hands the toolbox the same launch the helm uses
// (`voice-door.sh host --now`); the toolbox answers at once and this polls /desk until the engine
// is up, then re-opens the session. The button is added beside the caption, hidden until needed.
const START_BTN_ID = "rodd-start-engine";
const START_BTN_WAIT_MS = 180000;

function startButton() {
  if (typeof document === "undefined") return null;   // no page (a test, a worker): nothing to show
  let btn = document.getElementById(START_BTN_ID);
  if (btn) return btn;
  btn = document.createElement("button");
  btn.id = START_BTN_ID;
  btn.type = "button";
  btn.className = "rodd-engine-btn";
  btn.textContent = "Start the voice engine";
  btn.hidden = true;
  btn.addEventListener("click", () => pressStart(btn));
  const anchor = document.getElementById("circle-caption");
  if (anchor && anchor.parentNode) anchor.insertAdjacentElement("afterend", btn);
  else (document.querySelector("main") || document.body).appendChild(btn);
  return btn;
}

/** show the engine's start button; `restart` re-opens the session once it answers */
export function showStartEngine(restart) {
  const btn = startButton();
  if (!btn) return;
  if (typeof restart === "function") btn._roddRestart = restart;
  btn.hidden = false;
  btn.disabled = false;
  btn.textContent = "Start the voice engine";
}

export function hideStartEngine() {
  if (typeof document === "undefined") return;
  const btn = document.getElementById(START_BTN_ID);
  if (btn) { btn.hidden = true; btn.disabled = false; }
}

let pressingStart = false;

async function pressStart(btn) {
  pressingStart = true;
  btn.disabled = true;
  btn.textContent = "Starting the voice engine…";
  try {
    const res = await fetch(`${TOOLBOX}/engine`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ action: "start" }),
    });
    const body = await res.json().catch(() => ({}));
    if (!res.ok || body.ok === false) throw new Error(body.detail || `HTTP ${res.status}`);
  } catch (err) {
    pressingStart = false;
    btn.disabled = false;
    btn.textContent = "Start the voice engine";
    console.warn("[rodd] the engine could not be started:", err && err.message ? err.message : err);
    return;
  }
  const began = Date.now();
  while (Date.now() - began < START_BTN_WAIT_MS) {
    await new Promise((r) => setTimeout(r, 2000));
    const desk = await deskNow();
    if (desk.engine_up) {
      pressingStart = false;
      hideStartEngine();
      const restart = btn._roddRestart;
      if (typeof restart === "function") { try { await restart(); } catch { /* the window says why */ } }
      return;
    }
    btn.textContent = `Starting the voice engine… ${Math.round((Date.now() - began) / 1000)} s`;
  }
  pressingStart = false;
  btn.disabled = false;
  btn.textContent = "The engine did not answer — try again";
}

// the window keeps the button honest: offered when /desk says the engine is down (a lowered engine is
// normal — the idle watcher stops it after five quiet minutes), withdrawn when it answers again.
// Offered even while /desk says "starting": a start that hung is exactly the case the button exists
// for, and a second press on a healthy start only says so and waits.
function refreshStartButton() {
  if (pressingStart || document.hidden) return;
  deskNow().then((desk) => {
    if (pressingStart) return;
    if (desk.engine_up === false) showStartEngine();
    else hideStartEngine();
  }).catch(() => { /* the toolbox being away is not a reason to draw a dead button */ });
}

if (typeof document !== "undefined") {
  const begin = () => {
    refreshStartButton();
    setInterval(refreshStartButton, 15000);
  };
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", begin, { once: true });
  else begin();
}

/** POST one loss record to the toolbox */
export function postLoss(row) {
  return fetch(`${TOOLBOX}/loss`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(row) });
}
