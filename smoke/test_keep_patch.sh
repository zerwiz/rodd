#!/usr/bin/env bash
# test_keep_patch.sh — the built face carries the keep-the-boxes edits. Needs a built ui/ (bash setup.sh).
set -u
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -f "$APP/ui/ui/chat.js" ] || { echo "skip: no built face (bash setup.sh)"; exit 0; }
pass=0; fail=0
has()  { if grep -qF -- "$2" "$APP/ui/$1"; then pass=$((pass+1)); echo "ok   $3"; else fail=$((fail+1)); echo "FAIL $3"; fi; }
hasnt() { if grep -qF -- "$2" "$APP/ui/$1"; then fail=$((fail+1)); echo "FAIL $3"; else pass=$((pass+1)); echo "ok   $3"; fi; }
hasnt ui/chat.js 'visible.length > 3'                          "no box is evicted past three"
has   ui/chat.js 'querySelector(".bubble.voice:not(.out)")'    "only placeholders time out"
hasnt main.js    '  chat.clear();'                             "no start clears by itself"
has   main.js    'keeper.begin(chat);'                         "a start clears only after an ended conversation"
has   main.js    '  keeper.end();'                             "stop ends the conversation"
for f in main.js keep.js ui/chat.js; do node --check "$APP/ui/$f" 2>/dev/null || { fail=$((fail+1)); echo "FAIL $f does not parse"; }; done
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
