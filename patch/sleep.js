// sleep.js — sleep pauses the live conversation instead of pressing Stop (plan 433, "Hey Vár").
//
// A conversation is kept through sleep and wake: sleep mutes the capture path, cancels the answer in flight and
// closes Skydive mode, while the realtime client, the microphone stream and the conversation record stay open.
// "Hey Vár" resumes the same session; only an empty page starts a new one. Copied into ui/ by patch-ui.py.

/** @param {{
 *   getClient: () => any,
 *   getState: () => string,
 *   setSleeping: (on: boolean) => void,
 *   caption: (text: string, kind?: string) => void,
 *   start: () => void,
 * }} deps */
export function createSleepWake({ getClient, getState, setSleeping, caption, start } = {}) {
  let paused = false;

  const live = () => {
    const c = getClient?.();
    const s = getState?.();
    return !!c && s !== "idle" && s !== "error";
  };

  /** The page's real session and whether sleep has it paused. */
  function status() {
    const on = live();
    if (!on && paused) {
      paused = false;
      try { setSleeping?.(false); } catch { /* the page is going away */ }
    }
    return { live: on, paused };
  }

  /** Sleep: keep the session open; mute the mic, cancel a reply in flight, remember the pause. */
  function pause() {
    if (!live()) return { ok: false, live: false, paused: false };
    if (paused) return { ok: true, live: true, paused: true };
    paused = true;
    try { setSleeping?.(true); } catch { /* still paused */ }
    try { getClient()?._transport?.interrupt?.(true); } catch { /* no response in flight */ }
    try { caption?.("Asleep — say “Hey Vár” to wake", "muted"); } catch { /* no caption */ }
    return { ok: true, live: true, paused: true };
  }

  /** Wake: resume the same session; with no session open, start one (same as pressing the orb). */
  function resume() {
    if (!live()) {
      paused = false;
      try { setSleeping?.(false); } catch { /* no page */ }
      const s = getState?.();
      const canStart = s === "idle" || s === "error";
      if (canStart) { try { start?.(); } catch { /* the page reports the failure */ } }
      return { ok: true, live: false, paused: false, started: canStart };
    }
    if (!paused) {
      try { setSleeping?.(false); } catch { /* no page */ }
      return { ok: true, live: true, paused: false };
    }
    paused = false;
    try { setSleeping?.(false); } catch { /* no page */ }
    try { caption?.(""); } catch { /* no caption */ }
    return { ok: true, live: true, paused: false };
  }

  return { status, pause, resume, live };
}
