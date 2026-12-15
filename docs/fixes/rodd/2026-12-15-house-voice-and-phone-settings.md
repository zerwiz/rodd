# 2026-12-15 · rodd (Android): the house voice speaks, and the settings are the phone's

**Component:** `android/`, `patch/see.py`. **Version:** 0.5.3 (versionCode 9). **Source:** the Allfather's two asks, 2026-12-15.

## What was wrong

1. The app spoke every answer (Help me, "Hey Vár") with the phone's own text-to-speech, not the house's Kokoro voice.
2. Inside the app, the page's settings were the desktop's (server address, speakers, noise gate, model picker), which do not fit a phone.

## What changed

- **Host:** `POST /api/speak {text, voice, lang}` returns Kokoro's WAV; `GET /api/speak/voices` lists the voices the host holds.
  The Kokoro address is the host's own value (`KOKORO_URL`, else `KOKORO_SERVICE_URL`, else the engine's loopback default) and never
  leaves the host. Swedish is refused with 422 (Kokoro has no Swedish voice); an unreachable engine answers 503.
- **App:** `Speaker` is the one mouth. House voice first; the phone's voice only when he chose it, when the host cannot be
  reached, or for Swedish. Every fallback puts a line on screen ("House voice not reachable (…) — speaking with the phone's own voice.").
  `HelpService` and `ListenService` both use it.
- **Settings:** `SetupActivity` is now the phone settings: ears (automatic, on-device, online, house), voice (house or phone, Kokoro
  voice picker, "Hear it"), wake word, Skydive and Help me, microphone bubble, notifications, battery and always-on. Rows are at least
  48 to 56 dp. `assets/phone-page.js` (injected only on Rödd's own origin, only inside the app) makes the page's settings button open
  these, and hides the desktop-only fields if the page dialog opens another way. The desktop page and its settings are unchanged.

## How it was proved

- Java: `HouseSpeechTest`, `EarsTest` (`:app:testDebugUnitTest`). Node: `tests/phone-page.test.mjs`. Python: `tests/speak_door_test.py`
  (engine python, fake Kokoro).
- Emulator (Android 34, headless), against a test host mounting the real `see.py` and the real Kokoro: settings render and the
  page's gear opens them; "Hear it" posts `/api/speak` with the session cookie and plays; with the door blocked (503) the screen shows
  the fallback line.
- Not proved here: the hall's own `/oidc/app` sign-in (needs a real session; the code is unchanged), and Help me's screen capture
  (MediaProjection needs a person).
