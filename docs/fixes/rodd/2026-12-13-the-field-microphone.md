# A microphone beside every text field on the phone

**Component:** `android/` (the phone shell). **Date:** 2026-12-13. **Plan:** 420, phase 2.

## What was wrong

The Allfather asked for a microphone that shows up every time he taps a text field on his phone, in any
app. The phase-1 shell could only hear him inside its own window.

## What changed

- **`FieldMicService`**, an accessibility service: when a text field takes focus in any app, a small
  bronze bubble appears at the field's top right corner (or inside its right end when there is no room
  above). It never appears on a password field. A tap starts dictation, a second tap stops, a long press
  switches between Swedish and English.
- **The words go in where the cursor was**, keeping the text around it: the field's own "set text" action,
  updated with every partial result so the words appear while he speaks; a field that refuses it gets the
  finished words by paste; a field that refuses even that leaves them on the clipboard and says so.
- **`MicService`**, a foreground service of type microphone, is held only while the bubble listens (Android
  lets an app hear from behind another app only with a visible notice); its notification has a Stop button.
- **`SetupActivity`**, the first-run screen, opens by itself once after install and from the menu after
  that (*Phone powers*). It lists each switch (microphone, display over other apps, Rödd in
  Accessibility), shows which are on, opens each with one tap, explains the "restricted setting" Android
  13+ puts on a downloaded app's accessibility switch, and gives a field to try the bubble in.
- **The manifest** gains `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` and
  the package-visibility query for the phone's speech recogniser.

## Why the accessibility road, and why an overlay window

Phase 0 chose the bubble over a voice keyboard: a keyboard covers only its own fields. The bubble is drawn
as an application overlay ("display over other apps") rather than an accessibility overlay, because only a
visible application overlay lets Android 14+ start the microphone's foreground service from behind another
app.

## How it was proved

See the PR: the build, the signature and the badging of `android-0.1.1`. Only his phone can prove the
bubble in another app's field.
