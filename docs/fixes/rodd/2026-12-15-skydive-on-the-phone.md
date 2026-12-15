# Hey Vár on the phone: an always-on ear, and Skydive that sees, points and acts

**Component:** `android/`, `patch/see.py`, `skydive/`. **Date:** 2026-12-15. **Plan:** 433, phone steps P1 and P2.

## What was wrong

The phone app listened only after a tap, could not stay awake for a spoken name, and could only answer about the
screen ("Help me"): it could not point at anything or do it.

## What changed

- A microphone foreground service with an on-device wake word ("Hey Vár"), three states, and "record this".
- Screen capture in memory, a click-through pointer, and taps, scrolls and typing through the accessibility service,
  held until "do it"; risky steps need one "yes"; sign-in is never done.
- Walls before anything leaves and before each touch: deny-listed apps, password fields, sign-in screens, calls.
- A floating microphone for Rödd Talk.
- Host doors for the question, the recording and "which device answers", on the shared Skydive core
  (`skydive/core/actions.mjs` adds the acting shapes).

## Measured

The wake grammar on synthetic speech (two English voices, two speeds): "Hey Vár" heard in every case. "Hey, what is
for dinner?" and "Hey there" half-matched, so only the phrase standing alone wakes her. No human voice was tested.
