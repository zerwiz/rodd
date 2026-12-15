# 2026-12-15 · rodd: "Hey Vár" now opens the conversation, and a named microphone can be heard

**Component:** `src/wake.js`, `wake/listener.py`, `skydive/desktop/config.mjs`, `scripts/wake-soak.py`.

**What was wrong:** the wake phrase was heard and the badge said "Awake", but nothing started. `wake.js` looked for
the orb as `#circle-btn` (the page's orb is `#main-circle`) and judged a conversation "running" when `#stop-btn` had a
layout box. That button is always laid out and only faded to opacity 0 when idle, so the wake never clicked anything.
It was found by playing "Hey Vár" into a virtual microphone with the window running.

**The fix:** wake clicks `#main-circle` while it is `state-idle`; sleep clicks `#stop-btn` only while its opacity is not 0.

**Also added:** an optional `wake.target` (a PipeWire node name, plain characters only) so the listener can hear a
virtual microphone without changing the desk's default source; `scripts/wake-soak.py` to count false triggers over
recorded audio. Test: `tests/skydive.test.mjs` (the config keeps a plain target and drops any other).
