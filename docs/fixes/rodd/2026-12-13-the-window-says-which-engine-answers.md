# The window says which engine answers

**Was:** the voice engine may now answer from a graphics card or, as a fallback, from a CPU, and the window showed
no difference but the delay.

**Now:** the voice gate (ymir `bin/voice/voice-gate.py`) sends `{"type": "ymir.engine", "engine": "card"|"cpu"}` on
every attach, and the patcher adds one `case` to the client that writes it under the caption. With no gate in front
of the engine the event never comes and the page is as before.

**Proved:** the patched face, served locally and driven in headless Chromium with a recorded sentence as its
microphone, against the gate and a live engine: the line read "Answering from the graphics card", the sentence was
heard and answered, and the page raised no error.
