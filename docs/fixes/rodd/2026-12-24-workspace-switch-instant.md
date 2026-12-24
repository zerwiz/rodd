# Instant screen switching — another screen, workspace or window

**Component:** `skydive/` (`core/tools.mjs`, `core/session.mjs`, `desktop/hypr.mjs`, `desktop/platform.mjs`) and
`patch/patch-ui.py` (the house brief). **Date:** 2026-12-24.

## What was wrong

Vár could only see and act inside the focused monitor's active workspace. She had no tool to show another screen,
another workspace or another window. When the Allfather asked her to switch, she tried a shell command —
`wmctrl -d` — which (a) needed a spoken yes in the door and (b) answered `wmctrl: command not found`. `wmctrl` is
an X11/EWMH tool, not installed here and not a way to drive Hyprland (this desk answers in Hyprland's Lua
dispatcher dialect, 0.57). Skydive's screen tools only captured the focused monitor's active workspace, so she
could look and point at the workspace in front and nothing else.

## What changed

- New Skydive tool **`screen_show`** in `skydive/core/tools.mjs`, implemented by `Skydive.show` and the desktop
  platform:
  - With no arguments it lists every screen (focused and active workspace), workspace and window (`deskSummary`).
  - `workspace` switches the desk to a workspace number or name, then verifies the active workspace changed.
  - `monitor` focuses a screen by name, number, or `next` / `prev`, then verifies the focused screen; with one
    screen, `next` refuses in words.
  - `window` brings a window to the front by its app class or title (exact match first, then containing, ties to the
    most recently focused window), then verifies the focused address.
- It is **instant**: no spoken yes and no Skydive mode required. One Hyprland focus act is sent in the desk's
  dialect — Lua (`hl.dsp.focus({ ... })`) first, classic (`workspace` / `focusmonitor` / `focuswindow`) as the
  fallback — then the result is read back. A refusal or a switch that did not land is reported as a failure; the
  tool never claims a switch it did not see.
- The house brief tells Vár to call `screen_show` at once, and the window caption says `Switching…` while it runs.

## How it is held

`node --test tests/*.test.mjs` (stand-in `hyprctl`, no live display): listing, workspace switch, monitor next,
window by class and title, classic dialect fallback, a refused act, an unmatched window and a one-screen refusal.
