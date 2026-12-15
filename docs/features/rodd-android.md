# Rödd on Android

Rödd as an app on the phone: the live voice window, plus three powers a web page cannot have.

## Get it

The page's settings carry **Get the Android app**, and the link always serves the newest build:
`https://github.com/zerwiz/rodd/releases/latest/download/rodd-android.apk`. Inside the app, the settings
show the app's own version beside the newest, so an update is plain to see. A new build installs over the
old one.

## The powers

- **A microphone beside every text field.** Tap any text field in any app; a small microphone appears at
  its corner. Tap it and speak; the words appear in the field while you talk. Tap again to stop. Long-press
  to switch between Swedish and English. Never on a password field.
- **Fast voice to text.** The phone's own recogniser hears first (on the phone itself when it can), and the
  house voice takes over when the phone cannot serve.
- **Help me.** Menu → *Help me*, or long-press Rödd's icon. Android asks your consent; then Rödd sees your
  screen, listens, and tells you aloud what is there and what to tap. Stop it from the notification.

## Always on: Hey Vár, and Skydive (0.5.0)

- **Hey Vár.** *Phone powers → Turn her on*. A notification shows her state. **Awake**: she writes down what you
  say on your own host and acts on it. **Asleep**: only the phone listens, for "Hey Vár"; no sound leaves.
  **Off** ("stop listening"): the microphone is released until you tap *Wake*. Say "Hey Vár" on its own, pause,
  then speak. She falls asleep after five quiet minutes.
- **Record this.** Say it, or "stop recording" (or the notification button). The talk is written down, filed
  as a meeting in your home and noted in the well. Tell the others that you record.
- **See and point.** *Let her see* (in the notification; Android asks each time). Ask "where do I turn on dark
  mode?" and she draws on the screen. Pictures are held in memory and leave only when you ask.
- **Act.** After a question about the screen, say "do it": she takes one visible step at a time. A step that would send, delete or pay needs one spoken "yes".
  She never signs in. "Stop", or volume down while her marks show, stops her.
- **Rödd Talk.** *Floating microphone* keeps a microphone on screen; with no text field, the words are copied.
- **Left alone:** banking, payment, password and authenticator apps (add your own), password fields, sign-in
  screens and calls.

## Turn it on

The *Phone powers* screen opens the first time: allow the microphone, turn on *Display over other apps*,
and turn on *Rödd* in Accessibility (Android 13+: App info → ⋮ → *Allow restricted settings* first, when
the switch is grey).

## Privacy

Your screen and voice go only to Rödd's own host, through the hall login; the host asks a vision model for
screen questions. Pictures are kept in memory only. Nothing is stored on the phone, except a recording you asked
for that could not be sent, kept until it can.

## CHANGE LOG

- 2026-12-15 — rodd rework seat. Opening entry. The page's microphone is granted to Rödd's own origin only, and one
  spoken yes covers one risky Skydive step. Why: review of PR #15. Source: PR #15 review.
