# Rödd on Android — the phone shell

A native window over the live Rödd page. It is not a second Rödd: it opens the same page the
browser opens, signs in through the same hall, and adds only what a page cannot do for itself.

Phase 1 (the shell) adds **the microphone**: Android will not let a web page record without the
app's permission, so the app asks for it the moment Rödd's own interface wants to listen.

Phases 2 to 4 (plan 420, in the private home) add the **phone powers**:

- **A microphone beside every text field**, in any app (phase 2). An accessibility service notices the
  focused field and shows a small bubble over it; tap it and speak, and the words are typed in.
- **Fast voice to text** (phase 3): words stream into the field while he speaks, in Swedish or English
  (long-press the bubble to switch). Three ears, in order: the phone's on-device recogniser, the phone's
  online one, and the house voice (whisper on Rödd's host, through `/api/hear`).
- **Help me** (phase 4): Rödd sees the screen and hears him, and answers aloud what is there and what to
  tap. Android's own consent is asked every time; frames go only to Rödd's `/api/see` door.

## Getting the app

The newest build is always at the same link, which the page's own settings also carry
("Get the Android app"):

    https://github.com/zerwiz/rodd/releases/latest/download/rodd-android.apk

Every release carries the APK under that one asset name, `rodd-android.apk`, so the link never changes.
Inside the app, the settings show the app's own version beside the newest one.

## What it is made of

| Part | What it does |
|---|---|
| `MainActivity.java` | one activity, one `WebView`, the cookie jar that keeps the hall sign-in, the microphone permission, a menu and an honest "out of reach" page; tells the page its version (`window.RoddAndroid.version()`) |
| `SetupActivity.java` | the first-run screen: each switch Android wants (microphone, display over other apps, Accessibility, notifications), whether it is on, the language, the ear, a field to try it in, and Help me |
| `FieldMicService.java` | the accessibility service: notices a focused text field (never a password field), shows the bubble, streams the words in with "set text", pastes where a field refuses that |
| `MicService.java` | the foreground service of type microphone, held only while the bubble listens, with a Stop button |
| `Dictation.java` | the three ears, in order, and listening across pauses |
| `HouseEar.java` | the house voice: cuts his speech at pauses and sends each phrase to `/api/hear` |
| `Speaker.java`, `HouseSpeech.java` | everything Rödd says aloud: the house voice (Kokoro, through `/api/speak`) first, the phone's own voice as the stated fallback |
| `SetupActivity.java`, `assets/phone-page.js` | the phone settings (ears, voice, wake word, Skydive, bubble, notifications, battery); the page's settings button opens them instead of the desktop dialog |
| `HelpActivity.java`, `HelpService.java` | Help me: the consent, the screen frames, his voice, Rödd's spoken answer |
| `House.java` | the one road to Rödd's doors: the page's own origin, with the window's sign-in cookie |
| `app/build.gradle.kts` | one module; the only libraries are Vosk and JNA (the wake word): no AndroidX, no Capacitor, no bundler |
| `res/` | the palette the page already wears (stone, bone, bronze) and Rödd's own icon |

The APK is about 30 kB, because it carries no runtime the phone does not already have: the WebView
is the system's own Chromium.

## Skydive and the always-on ear (plan 433)

| Part | What it does |
|---|---|
| `ListenService.java` | microphone foreground service: Vosk wake grammar on the phone, awake/asleep/off, "record this" |
| `Voice.java`, `Vad.java` | the phrases and states; the energy gate that keeps the recogniser idle in a quiet room |
| `ScreenService.java`, `SeeActivity.java` | mediaProjection foreground service, one frame a second, in memory |
| `Pilot.java`, `Gate.java` | one question, the walls, `/api/see`, marks; actions held until "do it" |
| `PointerOverlay.java` | click-through boxes, arrows and labels (an accessibility overlay) |
| `FieldMicService.java` | also reads the node tree and taps, scrolls and types |
| `Walls.java`, `Marks.java` | the phone's copy of `skydive/core` walls and shapes |

Host doors (`patch/see.py`): `/api/see` (with `question`, it runs `skydive/door.mjs`, which uses the shared core and
the roads in `~/.config/rodd/skydive.json`; the host needs `node` 20 or newer), `/api/record`, `/api/wake`,
`/api/state`.

The wake model (`vosk-model-small-en-us-0.15`, Apache-2.0, 40 MB) is downloaded at build time, checked by SHA-256
and packed into the APK; it is never committed. Unit tests: `./gradlew :app:testDebugUnitTest`.

## Why this shell and not a Trusted Web Activity or Capacitor

Plan 420 asks for three powers a web page cannot have: a microphone in **every** text field (an
accessibility service), **fast dictation**, and Rödd **seeing the screen** with consent. The last
two need the page and the native side to talk to each other in both directions, at low latency.

| shell | sign-in | bridge to the page | verdict |
|---|---|---|---|
| **Trusted Web Activity** | best — it is Chrome, so Google signs in normally and the cookie is Chrome's | none. Chrome owns the tab; the app cannot read its cookies nor reach into the page without the page adding Google's own client library | refused: phase 4 could neither read the session nor hand the page a frame |
| **Capacitor** | the same WebView limit as below, so no gain | works, through the `server.url` live-reload mode | refused: it buys no sign-in, and it puts an npm/Gradle plugin matrix between this shell and the four Android components the later phases need |
| **plain WebView, no framework** | good — see *the sign-in* below | direct: `addJavascriptInterface` in, `evaluateJavascript` out | **chosen** |

Two more reasons for the plain shell, both about this machine and this repository:

- The page is served by the voice host, not shipped here, so a bundler has nothing to bundle.
- Every later phase is an ordinary Android component (`AccessibilityService`, a foreground service
  with an overlay, `SpeechRecognizer`, `MediaProjection`). They live beside this activity in the
  same app, and the plain shell keeps the Gradle tree at one module so a build stays a two-minute
  affair on a dev laptop.

## Building it

Requirements, all in the user's own home (no root):

```sh
mise use -g java@21 gradle@8.11.1                  # a JDK and Gradle, ~450 MB
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

Then, twice:

```sh
cd android
./gradlew :app:assembleDebug
```

The artifact is `android/app/build/outputs/apk/debug/app-debug.apk`.

A published build is the release type (not debuggable, the window cannot be inspected), signed with the
house key, and uploaded under the one asset name the settings link expects:

```sh
./gradlew :app:assembleRelease          # → app/build/outputs/apk/release/app-release.apk
cp app/build/outputs/apk/release/app-release.apk /tmp/rodd-android.apk
gh release create android-X.Y.Z --repo zerwiz/rodd --title "Rödd for Android X.Y.Z" /tmp/rodd-android.apk
```

On a shared machine, take the one-build lock and stop the daemon after:
`flock ~/.cache/gradle-one.lock ./gradlew --no-daemon :app:assembleRelease`.

### The two files this build needs from outside the repository

This is a public repository, so it carries no real address and no key (RULES/04). Both arrive from
files the operator owns, and `-P<name>=<value>` on the command line overrides either:

`~/.config/rodd/android.properties` (mode 0600)

```properties
roddUrl=https://rodd.your-host.example/
hallLoginUrl=https://auth.your-host.example/     # optional; the password road, see below
```

`~/.config/rodd/android-signing.properties` (mode 0600; in the house it is a symlink to the key's
own folder in the private home, so there is one copy of the password)

```properties
storeFile=/path/to/rodd-android.jks
storePassword=…
keyAlias=rodd
keyPassword=…
```

With no signing file the build falls back to the Android debug key. That APK installs, but the next
build signed with another key will not install *over* it. The house key is what lets a rebuild
replace the app the phone already has.

A build with no `roddUrl` fails and says so: an APK that opens nothing is not a smaller failure, it
is a broken one.

## The sign-in

The hall keeps one session cookie for its whole domain for 30 days, sliding. The WebView keeps that
cookie and writes it to disk on every page end, so signing in once is enough.

Two roads lead in, and the app lets both exist:

1. **Google, in the phone's browser.** Google does not sign a person in inside an app's embedded `WebView`, so when
   the window is sent to the hall's `/oidc/start`, `AppSignIn.java` opens the sign-in in a Custom Tab (Chrome when it
   is there, else the default browser). The hall's `/oidc/app` page then shows *Open the Rödd app*; it hands a
   one-time code back through `rodd://signin`, and the window spends it for its own session cookie. The code is
   useless without a verifier that never leaves the app. **This needs the hall's login bridge to have the app door
   on** (`OIDC_NATIVE_APPS`); without it the browser answers "not found". The older user-agent shim
   (`CHROME_LIKE_UA`, `-PchromeLikeUserAgent=false`) is still in the build.
2. **A password, at the hall's sign-in page**, reached from the menu (*Sign in with a password*)
   when the build was given `hallLoginUrl`. It needs no identity provider and no shim.

If the microphone is refused for good (Android stops asking after two refusals), the app says so and
opens its own settings page, because that is the only road left.

## What the shell does not do

- It stores nothing of its own: no log, no cache of the conversation, no copy of the voice.
- It never grants the camera or the screen to a *page*. The screen is shared only by Help me, with
  Android's own consent each time, a visible notification and a Stop button.
- The accessibility service reads only the focused field and its text, never shows its bubble on a
  password field, and keeps nothing. The house voice hears only what is said after a tap.
- A screen frame goes only to Rödd's own `/api/see` door, through the hall login. The host holds the
  newest frame in memory, never on disk, and forgets it when Help me stops (or after 60 seconds).

## What to switch on, on the phone

1. Install the APK (the browser asks once to be allowed to install apps).
2. Open Rödd: the *Phone powers* screen opens by itself the first time (later: menu → Phone powers).
3. Allow the microphone; turn on **Display over other apps**; turn on **Rödd in Accessibility**
   (Samsung: Settings → Accessibility → Installed apps → Rödd). Android 13+ greys that switch out for an
   app installed from a download: App info → ⋮ → **Allow restricted settings**, then turn it on.
4. For Help me, allow notifications when asked, so the Stop button is always visible.

## Rödd's doors, on the host

`patch/see.py` is mounted on the face's own server by `patch/patch-ui.py`, so both doors sit behind the
same hall login as the page:

| door | what |
|---|---|
| `POST /api/see` | `{session, frame}` keeps the newest frame in memory; `{session, text, lang}` asks a mind that can see; `{session, end}` forgets |
| `POST /api/hear?lang=sv\|en` | a 16-bit WAV in, `{text}` out (faster-whisper in the voice host's venv) |
| `GET /api/see/health` | which minds would answer, and whether the ear is loaded |

The minds are `RODD_SEE_MODELS` (default `opencode-go/glm-5.3-flash,opencode-go/mimo-v2.6-flash`, online
first; a fleet rail model can follow, `<provider>/<model>` as pi names it). Their address and key come from
pi's own files (`~/.pi/agent/models.json`, `auth.json`) on the host; nothing is configured in this
repository. `RODD_HEAR_MODEL` (default `small`) picks the whisper model.
- It never loads plain http, and it never opens a second window.

## CHANGE LOG

- **2026-12-15** — plan 433 phone side (errand sindri-build-plan-433-s-phone-s): added *Skydive and the always-on
  ear*; the app now carries Vosk and JNA (before: no third-party libraries).

- **2026-12-13** — plan 420 phases 2 to 4: the phone powers (the field microphone, fast dictation with
  three ears, Help me), the doors `/api/see` and `/api/hear`, the one-name release asset and the link in
  the page's settings; this file gained *Getting the app*, *What to switch on* and *Rödd's doors*.

- **2026-12-13** — carved for plan 420 phase 1: the activity, the cookie-keeping window, the
  microphone road, the menu and the palette; and this file, which carries the shell choice and its
  reasons so the next hand does not re-litigate it.
