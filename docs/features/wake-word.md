# "Hey Vár" — wake and sleep

Off unless you set it up. Say **"Hey Vár"** (on its own, then pause) to wake her, **"Vár, go to sleep"** to end the
conversation and Skydive mode, **"Vár, stop listening"** to turn the wake word off until you click its badge.

The phrase is recognised on the machine by Vosk with a fixed small grammar; no audio is kept or sent. She does not
wake while a call holds the desk.

**Setting it up:** make a Python environment with `pip install vosk`, unpack `vosk-model-small-en-us-0.15`, and name
both under `"wake"` in `~/.config/rodd/skydive.json`. Needs PipeWire (`pw-record`).

**Limits.** Tried with synthetic voices only, not yet with a real voice in a real room. "Vár" is not a word the
English model knows, so it is matched by what it sounds like. Only the window it runs in answers: two devices are
not yet coordinated.
