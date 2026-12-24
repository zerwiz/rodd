# 2026-12-24 · rodd: sleep pauses the conversation instead of pressing Stop

**Component:** `src/wake.js`, `skydive/core/wake.mjs`, `patch/sleep.js`, `patch/patch-ui.py`, `tests/sleep-awake.test.mjs`,
`smoke/test_sleep_patch.sh`, `docs/features/wake-word.md`.

**What was wrong:** "Vár, go to sleep" clicked `#stop-btn`, which ran `teardown()` and closed the realtime session,
dropped the microphone and cleared the conversation's carry. "Hey Vár" then pressed `#main-circle` (which starts a new
conversation) or was skipped while the orb was live. The wake state started as `asleep` and never learned that a
conversation was live, so a sleep phrase could be a silent no-op, and any error or timeout of the `in-call.sh` guard
blocked a wake.

**The fix:** the page exposes `window.__roddWake` (from `patch/sleep.js`, wired in `patch-ui.py`):

- `pause()` keeps the realtime client, microphone stream and conversation record open; it sets a sleep flag that makes
  `syncMicMuteState()` mute the capture path, calls the transport's `interrupt(true)` to cancel any reply in flight,
  and the main process closes Skydive mode (`onSleep`). It never clicks Stop, never calls `teardown()` or `keeper.end()`.
- `resume()` clears the sleep flag and restores listening on the same client; only when no session is open does it start
  one (the same `doStart()` the orb uses).
- `status()` reports `{live, paused}`; `src/wake.js` reconciles its awake/asleep/off state with it every second (orb
  start, manual stop, teardown, keeper restore) and logs every ignored event instead of returning silently.
- `fromPage()` in `skydive/core/wake.mjs` holds that reconciliation pure and tested.
- The in-call guard now blocks a wake only for an explicit holder answer; an exec error or timeout is logged and
  allows the wake.

**Tests:** `node --test tests/*.test.mjs` (48 pass, including 5 new sleep/awake tests) and the patcher applied twice
(idempotent) to a copy of the built face, where `node --check` passes on the patched `main.js` and `sleep.js`.

**Limits:** the live window was not restarted while the Allfather was using it; the fix is proven headless and in the
patched face, not yet by a spoken phrase in the running window.
