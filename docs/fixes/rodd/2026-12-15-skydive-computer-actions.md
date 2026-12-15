# Skydive: start apps, bring windows forward, open pages and files

**What was wrong.** The core could only click, type, press keys and scroll. A computer driven "like a computer" has to
start an app, bring a window forward, open a page in a browser tab and open a file. Bilskirnir's Vár is to drive the
house's shared computer through this same core, so the core had to say these steps first.

**What changed.** `skydive/core/actions.mjs` cleans four more actions: `launch`, `focus`, `url` (http and https only) and
`open` (an absolute path with no `..`). `riskOf` judges them: a terminal started by `launch` is a `shell` step, and a
sign-in word in a page address is a `signin` step that she will not take. The model prompt names them, `describe`
words them for the drawing, and the desktop hands (`skydive/desktop/input.mjs`) do them with `gtk-launch`, `hyprctl
dispatch focuswindow` and `xdg-open`, never through a shell. Test: `tests/skydive.test.mjs`, "the computer actions".

**Not changed.** The walls, the yes ("do it" covers one step), the stop and the log are untouched. Bilskirnir seats this
`skydive/core/` byte for byte; change it here, then re-seat there.
