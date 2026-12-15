# Rödd keeps a conversation as it goes, and an old one can be continued

**Date:** 2026-12-15 · **Component:** rodd · **Found by:** plan 451 parts 5 and 6

## What broke

A conversation was handed to the house only when it ended cleanly. A lost line re-opened as a new conversation with an engine that remembered nothing, and there was no way back to an old one. Nothing let him choose which arm holder his words go to.

## The fix

`patch/sessions.js` (copied into the face by `patch-ui.py`, so the desktop window and the phone share it):

- each finished turn is saved a few seconds later under the conversation's id, so a dropped line or a closed window leaves the words kept;
- a line lost by itself re-opens as the SAME conversation, and the engine is handed the last 12 turns again; Stop or Restart conversation begins a new one;
- a header button "Continue an old conversation" lists the kept conversations (date and title), and picking one puts its words in the history panel and primes the engine with them;
- the same dialog has "Talk to": Nanna, or an arm holder; the choice is kept in the house and added to Nanna's brief.

## Test

`node smoke/sessions.test.mjs` (logic), `bash smoke/test_sessions_patch.sh` (the built face), and the patched face's menu was opened in a browser against the real toolbox on loopback: the list, the Talk to choice and its persistence worked. Opening a line from a picked conversation was not proven in a window (needs the full face and an engine).
