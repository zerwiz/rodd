# 2026-12-24 · rodd: the window no longer says which engine answers

**Component:** `patch/patch-ui.py` (`ENGINE_CASE`, `patch_client`). **Source:** the Allfather's word: remove the
"Answering from the graphics card" status text from the Rödd UI; answering without the graphics card is not needed,
so the line should not be there at all.

## What changed

- The patcher no longer adds the `case "ymir.engine"` handler to `s2s-realtime-client.js`, so the page does not create
  the status line under the caption.
- `patch_client()` strips an already-added handler from a face dressed before this change, so the next patch of an
  existing face removes it too. The voice gate may still send the event; the client now ignores it.

## How it is held

`smoke/test_no_engine_line.sh` checks the built client carries no `ymir.engine` handler, no `#rodd-engine` element
and no graphics-card status text, and the patcher carries none either.
