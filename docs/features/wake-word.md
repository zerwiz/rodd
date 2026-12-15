# "Hey Vár" — wake and sleep

Off unless you set it up. Say **"Hey Vár"** (on its own, then pause) to wake her, **"Vár, go to sleep"** to end the
conversation and Skydive mode, **"Vár, stop listening"** to turn the wake word off until you click its badge.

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
at?", looked at the screen and answered; "Vár, go to sleep" closed the conversation and Skydive mode.

**Limits.** Tried with synthetic voices only, not yet with a real voice in a real room, and with no background noise. "Vár" is not a word the
English model knows, so it is matched by what it sounds like. Only the window it runs in answers: two devices are
not yet coordinated.

## CHANGE LOG

- 2026-12-15 — rodd-candidate-433: engine named (Vosk, both sides), `target` and `wake-soak.py` described, measurements added.
