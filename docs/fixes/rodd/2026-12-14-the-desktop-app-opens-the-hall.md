# The desktop app can open the hall's live page

**What was wrong.** The desktop app could only run the voice on the seat: its own engine, page server and toolbox.
There was no desktop app for the signed-in Rödd the hall serves, so a seat without a working engine had no window.

**What changed.** A seat that names a hall in `~/.config/rodd/desktop.properties` gets a window over the live page
(`src/hall.js`; `start.sh` takes that road before it raises anything). The sign-in is kept on disk. The gate's
redirect to Google is answered with the hall's own sign-in page, which also takes a password, and the window names
itself plain Chrome because Google refuses a browser that says it is Electron. The microphone is the hall page's only.
Without the file, nothing changes.

**Ubuntu.** Electron's sandbox is refused there, so the window dies at start. `activate.sh` renders an AppArmor
profile for Rödd's Electron and prints the one root command; `start.sh` now says when the window did not open.

**Needs.** The page must reach its toolbox through the gate (the commit this branch is stacked on), or a spoken line
never reaches the arm.

**Proof.** `node smoke/hall.test.mjs`.
