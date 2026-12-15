# The voice is Vár, not Nanna

**What was wrong.** Rödd's page brief told the voice "You are Nanna", the transcript labelled her turns "Nanna", the
Skydive button said "Let Nanna look at your screen", and the conversation dialog offered "Nanna (this window)". The
Allfather had renamed her Vár; the wake word on the phone was already "Hey Vár".

**What changed.** `patch/patch-ui.py` (the brief, the Skydive button, the transcript label) and `patch/sessions.js`
(the talk-to choice, the dialog note, the turns it keeps) say Vár. The brief now opens "You are Vár, the one who
answers in Rödd", and "He may call you Vár, Rödd, Ymir or Imer". A brief saved in the browser by an earlier release
("You are Nanna, …") is still recognised as a shipped brief and replaced; his own edited brief is never touched.
Conversations kept earlier with turns marked Nanna still read as hers. The Android app already said Vár.

**Test.** `tests/no-nanna.sh` fails if any shown file says Nanna (lines marked `legacy-id` recognise the old name and
show nothing) or if the shipped brief does not open with Vár; it runs in CI.
