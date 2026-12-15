# Fast voice to text: three ears, words while he speaks, Swedish and English

**Component:** `android/`, `patch/see.py`, `patch/patch-ui.py`. **Date:** 2026-12-13. **Plan:** 420, phase 3.

## What was wrong

The phase-2 bubble heard one utterance through the phone's default recogniser and stopped at the first
pause; a phone without a recogniser, or one that did not know Swedish, had no road at all.

## What changed

- **`Dictation`** asks three ears in order, each taking over when the one before cannot serve: the phone's
  **on-device** recogniser (Android 12+, no network, the lowest delay), the phone's **online** recogniser,
  and the **house voice**. Partial results stream into the field while he speaks. It listens across
  pauses: each phrase is delivered and listening resumes, until he taps stop or pauses long enough to mean
  he is done.
- **`HouseEar`** records 16 kHz audio, cuts it at each pause with a small energy gate that learns the room,
  and sends each phrase to Rödd's own `/api/hear` door as it ends, so the words arrive phrase by phrase.
- **`/api/hear`** (in `patch/see.py`, mounted on the face's server by `patch-ui.py`): a 16-bit WAV in,
  the words out, through faster-whisper in the voice host's own venv (`RODD_HEAR_MODEL`, default `small`,
  int8 on the CPU, one transcription at a time). The recording is never kept.
- **The setup screen** gains *Use the house voice first* and the language choice; the bubble's long press
  switches the language any time.
- **The settings of the page** gain *Get the Android app*: the link that always serves the newest build
  (`releases/latest/download/rodd-android.apk`, the one asset name every release carries), the newest
  version from the release list, and inside the app its own version beside it (`window.RoddAndroid`).
  The app hands the `.apk` link to the phone's browser, which can install it.

## How it was proved

- `/api/hear` on a patched copy of the live face, on loopback: 4.06 s of English speech →
  `"Hello Rud, please write a short note about the meeting tomorrow."` in 727 ms warm (`base` model on
  this machine; the host has `small` cached); a body that is not a WAV → HTTP 400 with the reason.
- `patch-ui.py` run twice on that copy: byte-identical output (idempotent), router mounted before the
  static files, the settings entry present once.
- The APK `android-0.2.0`: see the PR.
