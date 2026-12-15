# 2026-12-15 · rodd: Skydive mode — act, with a yes for risky steps

**What:** `screen_do` takes one visible step at a time (click, type, key, scroll) through `wtype`, `ydotool` and the
Hyprland cursor. New: `skydive/core/actions.mjs`, `skydive/core/act.mjs`, `skydive/desktop/input.mjs`.

**Why:** pointing shows where; "do it" had no answer.

**How it is held:** the walls run before every step; a risky step waits for a yes taken from the person's own
transcript or click; "stop", Escape or a moved pointer ends it. Tests: `node --test tests/*.test.mjs`.
