# Rödd gets a phone shell, and the build road to sign it

**Component:** `android/` (new).
**Date:** 2026-12-13. **Plan:** 420, phases 0 and 1.

## What was wrong

Rödd existed as an Electron window on a desk and as a page behind the hall login, and nowhere a
phone could install. Plan 420 asks for a `.apk` that opens the live page, keeps the hall sign-in,
and lets the Allfather *talk* to Rödd — and then for the powers a web page cannot have: a
microphone in every text field, fast dictation, and Rödd seeing the screen.

Nothing in this repository could be built into an APK: there was no Android project, no SDK
measured on the build machine, and no key that a second build could sign over the first with.

## What changed

- **`android/`** — a new Gradle project: one module, one activity, one `WebView`, no third-party
  libraries. AndroidX, Capacitor and a WebView asset pipeline were all considered and refused;
  `android/README.md` carries the comparison and why a plain shell is the only one that serves
  phases 2 to 4 as well as phase 1.
- **`MainActivity`** opens the live page and does four things a browser tab cannot:
  - keeps the hall's session cookie on disk, so one sign-in holds (the hall's cookie is
    domain-wide and sliding; the shell writes it at every page end and never clears it);
  - answers the page's microphone request by asking Android, at the moment Rödd wants to listen —
    and says so plainly, with the road to its settings, when the phone has refused for good;
  - presents the WebView's engine without the two user-agent tokens (`; wv`, `Version/4.0`) that
    Google's sign-in refuses inside an app, because the hall signs in through Google;
  - says "out of reach" and offers a retry instead of spinning when the page cannot be got.
- **The address and the key are not in this repository** (RULES/04). The build reads them from two
  files the operator owns (`~/.config/rodd/android.properties` and
  `~/.config/rodd/android-signing.properties`, the second a symlink to a file in the private home,
  outside this tree), and refuses to build at all when the address is missing.
- **Permission surface:** `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO`,
  `MODIFY_AUDIO_SETTINGS`. No camera, no screen, no location, no storage — the later phases declare
  theirs when they exist.

## How it was proved

- `./gradlew :app:assembleDebug` → `app-debug.apk`, 29 kB, `BUILD SUCCESSFUL in 2m 56s` (first
  build, cold caches, on this dev laptop).
- `apksigner verify --print-certs` → `Verifies`, APK Signature Scheme v2, one signer,
  `CN=Rodd, OU=Ymir, O=Zerwiz, C=SE`. That certificate is the house key in the private home, not a
  throwaway debug key, so the next build installs over this one.
- `aapt2 dump badging` → `package: org.zerwiz.rodd`, `versionName 0.1.0`, `minSdk 26`,
  `targetSdk 34`, `application-label: Rödd`, the four permissions above and no others.
- `bin/gates/run-gates.sh staged` → every judge clean (secret, personal, identity, vault, gitleaks).

**What only his own phone can prove**, and is therefore not claimed here: that the page speaks,
that Google accepts the sign-in inside this shell on his account, that the microphone reaches
Rödd's own interface on a Samsung device, and that the APK installs from a download (an unknown
source must be allowed for the browser once).
