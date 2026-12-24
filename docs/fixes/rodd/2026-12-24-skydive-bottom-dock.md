# 2026-12-24 · rodd: the Skydive bottom buttons share one dock

**Component:** `patch/patch-ui.py` (`HIDE_CAM`, `SKYDIVE_HTML`). **Source:** the Allfather's report that the Skydive
bottom buttons overlap another bottom button on screen.

## What was wrong

The controls at the bottom of the window each pinned themselves to the same corner by hand:

- `#rodd-skydive` was fixed at `left: 14px; bottom: 14px`.
- `#rodd-skydive-ask` was fixed at `left: 14px; bottom: 52px`.
- `#rodd-cam-show` was placed by script where the camera preview had been (`left` near 40px, `bottom` near 28px).
- `#rodd-wake` was fixed at `right: 14px; bottom: 14px`.

At the normal window width the Skydive switch covered the "Show camera" chip, and the ask buttons (and the camera
preview itself) sat under the same corner. On a narrow window the long wake badge also reached the Skydive switch.

## What changed

- One fixed bottom bar (`#rodd-bottom-bar`) holds a left dock (`#rodd-bottom-dock`): the ask buttons stack above a
  row containing the Skydive switch and the camera "Show camera" chip. The wake badge is moved into the bar's right
  slot when the window creates it, so the badge, dock, chip and ask buttons are laid out in flex flow and cannot
  overlap at any width.
- The camera preview is lifted above the bar (`--rodd-bar-h` measured from the bar and applied as the preview's
  bottom), so the buttons sit below the preview instead of on top of it.
- The Hide button still sits on the preview's top-right corner; the Show chip no longer needs script positioning.

## How it is held

- `smoke/test_skydive_dock.sh` checks the built face carries the dock, the right slot, the docked Show chip and the
  bar-height rule, and no longer fixes the Skydive switch over the corner.
- Proved in the real Electron window through DevTools at the desktop and narrow viewports, in the camera-visible,
  camera-hidden, asking and idle states, with no pair of bottom controls intersecting.
