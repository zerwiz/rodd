# The chat boxes stay until the conversation is ended

## What was wrong

Boxes left the window while the talk was still going on:

- `ui/chat.js` faded each box 4–6 seconds after it went quiet.
- It kept at most three, and evicted the oldest.
- Every start cleared the history panel, and an automatic re-open after a lost session is also a start.
- A lost session faded the boxes of the live turn.
- A reload of the face (a leaked session slot) emptied both.

## What changes

A conversation now ends only by hand: the stop button or "Restart conversation".

- A box that holds words no longer expires and is never evicted. The stack scrolls and follows the newest box.
- The empty "Listening…" / "Sending voice…" placeholder still times out, so a false start leaves nothing behind.
- An automatic re-open and a reload of the face keep both the boxes and the history (`patch/keep.js`).
- Stop fades the boxes. The history panel keeps the words until the next conversation starts.
- Opened server timings stay open when they are drawn again.

`patch/patch-ui.py` makes the edits to the fetched face. A missing anchor now fails the build.

## How it is proved

- `node smoke/keep.test.mjs` — the conversation's begin, keep, restore and end.
- `bash smoke/test_keep_patch.sh` — the built face carries the edits (CI runs both after `setup.sh`).
- The built face in a headless browser: 14 boxes stayed after quiet, through a failed re-open and a reload;
  stop removed them and the next start cleared the history.
