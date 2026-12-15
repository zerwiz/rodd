# PR #15 rework: the microphone is Rödd's own, and a yes covers one step

**Component:** rodd · **Date:** 2026-12-15

**What was wrong.** The Android window granted the microphone to any page it reached
(`android/app/src/main/java/org/zerwiz/rodd/MainActivity.java`), and a spoken yes to one risky Skydive step approved
every later risky step on the desk, the fleet and the phone (`skydive/core/act.mjs`, `Gate.java`, `Pilot.java`).

**What changed.** `Origins.same` compares the requesting origin with Rödd's own, and every other origin is denied.
`errand.approved` and `Gate.spend()` reset when a risky step is performed, so the next risky step asks again. The
vendored gate pack was re-seated from Ymir, and three documents gained a CHANGE LOG.

**Tests.** `OriginsTest`, `MarksAndGateTest` (one yes covers one step), and two cases in `tests/skydive.test.mjs`.
