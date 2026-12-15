# Hey Vár on the phone: an always-on ear, and Skydive that sees, points and acts

**Component:** `android/`, `patch/see.py`, `skydive/`. **Date:** 2026-12-15. **Plan:** 433, phone steps P1 and P2.

## What was wrong

The phone app listened only after a tap, could not stay awake for a spoken name, and could only answer about the
screen ("Help me"): it could not point at anything or do it.

## What changed

- A microphone foreground service with an on-device wake word ("Hey Vár"), three states, and "record this". The
  wake grammar and rules are the desk's (`skydive/core/wake.mjs`), plus "stop"; a test compares the two lists.
- Screen capture in memory and a click-through pointer. On "do it", one step at a time as `core/act.mjs` does it:
  look, show, tap, look again. A risky step waits for one "yes"; sign-in is never done.
- Walls before anything leaves and before each touch: deny-listed apps, password fields, sign-in screens, calls.
- A floating microphone for Rödd Talk.
- Host doors for the question (through the shared core's `ask()`), the recording and "which device answers".

## Proof

- Unit tests: `./gradlew :app:testDebugUnitTest` and `node --test tests/*.test.mjs`.
- Android 14 emulator, with a throwaway build pointed at a local host door and a stand-in model: "where is dark
  theme" drew a box on the setting, "do it" tapped it and the night mode went from off to on; "record this" and
  "stop listening" changed the notification and released the microphone; no crash.
- Not tested: a human voice, a real phone, a real model from the phone, battery use.
