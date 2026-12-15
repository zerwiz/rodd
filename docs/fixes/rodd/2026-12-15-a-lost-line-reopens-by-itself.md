# A lost line re-opens by itself, slowly and without giving up

**Date:** 2026-12-15 · **Component:** rodd

**What was wrong.** `recover()` in `patch/why.js` knocked three times inside five seconds and then wrote
"could not be re-opened" for good. A phone changing network, or an engine woken from idle, takes longer than five
seconds, so one lost line ended the session (13:56:10 on 2026-12-15).

**What changed.** After the quick knocks, a lost *line* or *engine* (`line-dropped`, `engine-down`,
`engine-starting`, `seat-busy`) is retried with growing waits (5, 10, 20, then 30 s) for ten minutes, and the caption
says *"still trying to re-open it (attempt n, next in s)"*. Still one record per loss. A refused key, a refused or
missing microphone still ends at once; the sound server is still never touched.

**Proved.** `node smoke/why.test.mjs`: a line lost for 90 s returns on its own and is said with the time; a stream
that never returns stops at ten minutes with honest words; a refused key makes no blind retries.

The engine half (the session lease the idle watchers read) is in the Ymir repository, `docs/fixes/voice/2026-12-15-a-live-session-keeps-the-engine-up.md`.
