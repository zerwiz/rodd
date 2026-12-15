# 2026-12-15 · rodd (Android 0.5.4): the phone page froze on load, and Forseti's live patch is in source

**Component:** `android/` (`phone-page.js`), `patch/patch-ui.py`. **Version:** 0.5.4 (versionCode 10). **Source:** Kvasir's two reports (0.5.3 "Rödd is crashing when loading", "it stops loading"), 2026-12-15.

## What was wrong

0.5.3 stuck at "Tap to start" with the load bar part-way, then the phone said Rödd had crashed. The heart saw only `GET /` and `GET /api/config`; nothing after.

The cause was in the app, not the heart. 0.5.3 injects `assets/phone-page.js` into Rödd's page. It hides the desktop-only fields and then
watches the settings dialog with a `MutationObserver` (attributes, children, subtree) to hide them again. The hiding writes `hidden` and
`style.display` on those same elements, and writing a value that is already set still queues a mutation record, so the observer fired on its own
writes, forever. The page's own start-up (`api/config`, then the connection UI) touches the dialog, which started the loop. The renderer spun
inside one microtask loop: no more requests, no paint, the load bar frozen, then Android's "not responding".

It was reproduced on the headless emulator: with the 0.5.3 script the page does not answer DevTools at all (`readyState` hangs); with the fix it
answers, and settles after two mutations. `rtc:true` with empty `iceServers` was **not** the cause (the page defaults to the WebSocket transport).

## What changed

- `phone-page.js` writes only what is not already so, and the observer drops the records of its own pass (`takeRecords`).
- Test: `tests/phone-page.test.mjs` counts writes — a second pass writes nothing and the observer drops its own records.
- `android/gate/` keeps the emulator harness: `page-server.py` serves a dressed copy of the page with a stub `/api/config`, `probe.mjs` asks the
  WebView over DevTools whether the page answers. The debug build (only) allows cleartext so the emulator can reach the host's copy; release stays
  https-only (`src/debug/AndroidManifest.xml`).
- Forseti's live patch, which lived only in the heart's installed `ui/main.js`, is now in `patch/patch-ui.py`: the brief's
  "his microphone may interrupt you" sentence, and the `set_voice` hook (the page takes the voice the toolbox names). Test: `smoke/test_set_voice_patch.sh`.
- Also in this head: the computer core (`6714bc6`) and the Vár rename (`ab608e5`).

## Known gap

The off-LAN run through the public gate stops at the gate's sign-in (the app hands it to the browser); a signed-in voice turn needs the Allfather's own login and is the real-phone check.
