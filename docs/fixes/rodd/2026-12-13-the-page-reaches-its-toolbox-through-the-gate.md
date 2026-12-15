# rodd · 2026-12-13 — the page reaches its toolbox through the gate, so a call from a phone waits for a waking engine

## What happened

On 2026-12-13 at 11:48 a call on `rodd.<domain>`, from away, ended after 16 s with "Couldn't connect the call". The
voice engine had been stopped by the idle watcher after five quiet minutes and was being raised again; at 12:15 the same
socket answered `101`. The page already waits for an engine that is starting (`recover`, cause `engine-starting`), but it
learns that from the toolbox's `/desk`, and the page named the toolbox as `http://127.0.0.1:8891`. In a browser away
from the machine, 127.0.0.1 is the phone itself: `/desk` never answered, the cause was never "starting", the wait never
ran, and the start button was never offered.

## What changed

- `patch/why.js` — `toolboxBase()`: on loopback (the desk window) the toolbox is `http://127.0.0.1:8891`, as before;
  anywhere else it is `/toolbox` on the page's own origin, which the gate already serves (`handle_path /toolbox/*`).
- `patch/patch-ui.py` — the two scripts it injects (the house's tools and the mind's settings) and the session hand-over
  use the same rule.

## Not changed, and why

The start button's `POST /engine` is refused 403 by the toolbox for any Origin that is not loopback (2026-12-06, so no
stray page can raise a process with `--now`). Through the gate the Origin is the gate's own name, so the button still
cannot raise a fully stopped engine from a phone. Letting it would be a change to the toolbox's trust in Ymir, which is
a decision for the operator, not part of this fix. The wait for an engine that is already starting does not need it.

## Proof

`smoke/why.test.mjs`: `toolboxBase()` for no page, loopback, localhost and a gate address, and a check that no injected
script names the toolbox by loopback alone. **Not proved yet: a live call from a phone after the engine went idle.**
