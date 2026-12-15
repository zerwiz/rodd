# A message for Rödd wakes her

## What was wrong

The arm's answers were written into its room and nothing told the window. She read them only when asked.

## What changed

- `patch/wake.js` asks the house's toolbox for notices every two seconds (`GET /wake`, Ymir's half).
- When her session is quiet it hands her one notice. She calls `hear_from_arm` and says what arrived.
- A notice is cleared only after an answer of hers, so a dropped line announces it again.
- A turn the wake starts is marked `woken`, and the toolbox lets it read and nothing else until the operator speaks.
- With no live session the window says a message is waiting. It never opens the microphone by itself.

## Proved

Live in a headless window against the real engine: a line in the room made her call `hear_from_arm` and say it.
