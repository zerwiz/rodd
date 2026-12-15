#!/usr/bin/env bash
# no-nanna.sh — the voice in Rödd is Vár (the Allfather, 2026-12-15: "Nanna should have changed name").
# No string the user sees may say Nanna: the page patch and its brief, the sessions dialog, the Android app, the
# docs. A line marked `legacy-id` may keep the old word to RECOGNISE an old saved brief or an old saved
# conversation; history (docs/fixes) and the smoke fixtures of old conversations are not shown to anyone.
#   bash tests/no-nanna.sh
set -euo pipefail
cd "$(dirname "$0")/.."
mapfile -t files < <(git ls-files README.md patch android docs src public electron wake skydive config bin 2>/dev/null \
  | grep -vE '^docs/fixes/|^bin/gates/maker-allow.txt$|\.(png|jpg|jpeg|gif|ico|woff2?|jar|apk)$|gradle-wrapper')
bad=0
for f in "${files[@]}"; do
  [ -f "$f" ] || continue
  if grep -nI 'Nanna' "$f" | grep -v 'legacy-id'; then echo "  ^ $f shows Nanna — the voice is Vár"; bad=1; fi
done
grep -q 'You are Vár, the one who answers in Rödd' patch/patch-ui.py || { echo "  ^ patch/patch-ui.py: the shipped brief does not open with 'You are Vár'"; bad=1; }
[ $bad -eq 0 ] && echo "no-nanna: ${#files[@]} file(s) say Vár, never Nanna"
exit $bad
