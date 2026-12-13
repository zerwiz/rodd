# Rödd on Android — the phone shell

A native window over the live Rödd page. It is not a second Rödd: it opens the same page the
browser opens, signs in through the same hall, and adds only what a page cannot do for itself.

Phase 1 (this shell) adds **the microphone**: Android will not let a web page record without the
app's permission, so the app asks for it the moment Rödd's own interface wants to listen.
Phases 2 to 4 add the floating microphone in every text field, streaming dictation, and screen
sharing — plan 420, in the private home.

## What it is made of

| Part | What it does |
|---|---|
| `MainActivity.java` | one activity, one `WebView`, the cookie jar that keeps the hall sign-in, the microphone permission, a menu and an honest "out of reach" page |
| `app/build.gradle.kts` | one module, no third-party libraries: no AndroidX, no Capacitor, no bundler |
| `res/` | the palette the page already wears (stone, bone, bronze) and Rödd's own icon |

The APK is about 30 kB, because it carries no runtime the phone does not already have: the WebView
is the system's own Chromium.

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

1. **Google, through the hall's own redirect.** An embedded WebView announces itself with `; wv`
   and `Version/4.0` in its user agent, and Google's sign-in refuses exactly that marker. The shell
   therefore presents the same engine without it (`CHROME_LIKE_UA`, on by default, switchable with
   `-PchromeLikeUserAgent=false`). This is a compatibility shim, not a claim to be Chrome, and it
   is the reason the app is not a plain "load the URL" wrapper.
2. **A password, at the hall's sign-in page**, reached from the menu (*Sign in with a password*)
   when the build was given `hallLoginUrl`. It needs no identity provider and no shim.

If the microphone is refused for good (Android stops asking after two refusals), the app says so and
opens its own settings page, because that is the only road left.

## What the shell does not do

- It stores nothing of its own: no log, no cache of the conversation, no copy of the voice.
- It never grants the camera or the screen to a page. Those requests are denied until phase 4 builds
  the consent they need.
- It never loads plain http, and it never opens a second window.

## CHANGE LOG

- **2026-12-13** — carved for plan 420 phase 1: the activity, the cookie-keeping window, the
  microphone road, the menu and the palette; and this file, which carries the shell choice and its
  reasons so the next hand does not re-litigate it.
