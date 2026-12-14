# The gate pack re-seated

**What was wrong.** The `gates` check was red on every pull request: the copy of Ymir's gate pack had fallen behind
Ymir's `main`.

**What changed.** The pack was seated again with Ymir's `bin/gates/pack.sh seat`. No file was edited by hand.

**Proof.** `bin/gates/vendor-sync.sh --behind` reports all 27 files in step.
