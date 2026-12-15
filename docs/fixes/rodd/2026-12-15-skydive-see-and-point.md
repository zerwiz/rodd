# 2026-12-15 · rodd: Skydive mode — see and point

**What:** a mode, off by default, in which the voice mind can take one still of the focused screen, answer about it
through a vision model, and draw boxes and arrows on a click-through layer. New: `skydive/` (shared core, desktop
half, overlay), `src/skydive.js`, `src/preload.js`, the tools and the switch in `patch/patch-ui.py`.

**Why:** "what am I looking at" and "show me where" had no answer: the window could only use a camera.

**How it is held:** the walls run before the capture and again before the frame leaves; an unreadable context
refuses; frames stay in memory. Tests: `node --test tests/*.test.mjs` (headless).
