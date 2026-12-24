# "Hey Vár" — wake and sleep

Off unless you set it up. Say **"Hey Vár"** (on its own, then pause) to wake her, **"Vár, go to sleep"** to pause the
conversation (the microphone is muted, a reply in flight is cancelled and Skydive mode closes, while the realtime
session and its conversation stay open — **"Hey Vár"** resumes the same conversation), **"Vár, stop listening"** to
turn the wake word off until you click its badge.

The wake badge follows the real session: an orb start, a restored conversation, a manual stop and a sleep or wake
switch all show the true state. A failed or timed-out desk guard never blocks a wake; only an explicit call does.

The phrase is recognised on the machine by Vosk with a fixed small grammar; no audio is kept or sent. She does not
wake while a call holds the desk.

**One engine for both sides:** Vosk keyword spotting with the same small grammar (`skydive/core/wake.mjs`) runs on the
desk (`wake/listener.py`) and in the phone's APK (the same `vosk-model-small-en-us-0.15`, Apache-2.0, 40 MB).

**Setting it up:** make a Python environment with `pip install vosk`, unpack `vosk-model-small-en-us-0.15` (check its
SHA-256, `30f26242…2498`), and name both under `"wake"` in `~/.config/rodd/skydive.json`. Needs PipeWire (`pw-record`).
Optional `"target"` names a PipeWire node to hear instead of the default microphone (used to test with a virtual one).

**Measuring it:** `scripts/wake-soak.py --model <dir> [--expect none|wake|sleep|off] <audio>…` runs the window's real
listener over audio files. With the default `none` every file is ordinary speech and any wake, sleep or off counts as a
false trigger.

**What was measured (2026-12-15).** 62.6 minutes of ordinary speech (public documentation read aloud by four synthetic
voices, with "hey there", "hey Bob", "go to sleep, the baby is tired" and the like sprinkled in): **0 false triggers**.
"Hey Vár" (three spellings), "Vár, go to sleep" and "Vár, stop listening" in the same four voices: **28 of 28** heard.
Played into a virtual microphone with the window running: she woke, opened the conversation, heard "What am I looking
at?", looked at the screen and answered; "Vár, go to sleep" closed the conversation and Skydive mode (that was the
behaviour before 2026-12-24; sleep now pauses the session and wake resumes it).

**What changed (2026-12-24).** Sleep no longer presses Stop: it pauses the live session (mutes the capture path,
cancels a reply in flight, closes Skydive) and keeps the realtime client and the conversation record open, so "Hey
Vár" resumes the same conversation. The wake state is reconciled with the page's real session every second, so a
conversation started from the orb is awake and a manual stop is asleep. A failed or timed-out in-call guard allows a
wake; only an explicit holder blocks it. Held by `tests/sleep-awake.test.mjs` (headless) and
`smoke/test_sleep_patch.sh` (the built face carries the hook).

**Limits.** Tried with synthetic voices only, not yet with a real voice in a real room, and with no background noise. "Vár" is not a word the
English model knows, so it is matched by what it sounds like. Only the window it runs in answers: two devices are
not yet coordinated.

## CHANGE LOG

- 2026-12-15 — rodd-candidate-433: engine named (Vosk, both sides), `target` and `wake-soak.py` described, measurements added.
- 2026-12-24 — sleep-not-stop-fix: sleep now pauses the live conversation instead of ending it, wake resumes the same conversation, the badge follows the real session, and a failed desk guard no longer blocks a wake.
