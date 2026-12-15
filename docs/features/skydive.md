# Skydive mode — she looks at the screen and points

Off until you turn it on: say "watch my screen", or click the **Skydive** switch at the bottom left of the window.

- "What am I looking at?" — one still picture of the focused screen goes to a vision model, and she answers.
- "Where do I turn on dark mode?" — she draws a box or an arrow on it. The drawing takes no clicks and fades.
- "Stop" clears the drawing. Escape in her window switches the mode off.

She only points in this version; she never clicks or types.

## When she will not look

A call holds the microphone · a confidential session is open · a password field has the focus · a password manager,
lock screen or bank window is visible · a window title says sign-in, vault, confidential or NDA (or a word of yours
in `deny`) · the picture reads as a sign-in form · she cannot read what is on the screen. Text shaped like a key or
token is blacked out before the picture leaves. So are notification popups.

**Limits.** A password field is seen only in apps that publish an accessibility tree; a browser that does not is
caught by its title or by what the picture reads. Window titles are all she knows of a window's content.

## Setting it up

Needs Linux with Hyprland, `grim`, `quickshell`, `tesseract` and ImageMagick. Copy `config/skydive.example.json` to
`~/.config/rodd/skydive.json` and name your vision model. Any OpenAI-compatible endpoint that takes images works;
roads are tried in order, so put the online one first and a local one after it. Every look is logged (what, where,
why — never the picture) in `~/.local/state/rodd/skydive.jsonl`.
