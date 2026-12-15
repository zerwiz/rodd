# Skydive mode — she looks at the screen and points

Off until you turn it on: say "watch my screen", or click the **Skydive** switch at the bottom left of the window.

- "What am I looking at?" — one still picture of the focused screen goes to a vision model, and she answers.
- "Where do I turn on dark mode?" — she draws a box or an arrow on it. The drawing takes no clicks and fades.
- "Stop" clears the drawing. Escape in her window switches the mode off.

## Doing it

"Do it", "turn that on": she takes one step at a time, draws where she is about to act, then does it, and looks again.

- **A yes is needed** before anything that sends, deletes, pays, reaches outside, or runs in a terminal. It must be
  your own yes, heard in your voice or clicked in her window; the model cannot confirm for you. One yes covers one
  step: the next risky step asks again, on this machine, on another machine and on the phone. She never signs in.
- **Stopping:** say "stop", press Escape in her window, or just move the pointer.
- "Scroll down" starts before you finish the sentence.
- She does not click in her own window.

## Another machine

"On <name>, what is open?" works on a machine you list in `skydive.json` (`"machines": {"name": {"ssh": "alias"}}`).
That machine runs it: its screen, its walls, its drawing, its log. Her window must be installed there, and yours must
reach it by SSH without a password prompt. A yes is still taken from you, where you are; "stop" ends it.

## When she will not look

A call holds the microphone · a confidential session is open · a password field has the focus · a password manager,
lock screen or bank window is visible · a window title says sign-in, vault, confidential or NDA (or a word of yours
in `deny`) · the picture reads as a sign-in form · she cannot read what is on the screen. Text shaped like a key or
token is blacked out before the picture leaves. So are notification popups.

**Limits.** A password field is seen only in apps that publish an accessibility tree; a browser that does not is
caught by its title or by what the picture reads. Window titles are all she knows of a window's content.

## Setting it up

Needs Linux with Hyprland, `grim`, `quickshell`, `tesseract` and ImageMagick; acting also needs `wtype`, `ydotool`
(with write access to `/dev/uinput`). Copy `config/skydive.example.json` to
`~/.config/rodd/skydive.json` and name your vision model. Any OpenAI-compatible endpoint that takes images works;
roads are tried in order, so put the online one first and a local one after it. Every look is logged (what, where,
why — never the picture) in `~/.local/state/rodd/skydive.jsonl`.

## CHANGE LOG

- 2026-12-15 — rodd rework seat. Opening entry for this page's change log. Fixed the line "One yes covers one request" to
  "one yes covers one step", because the code now spends a yes on the step it was asked about. Why: review of PR #15
  found one yes approving every later risky step. Source: PR #15 review.
