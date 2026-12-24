#!/usr/bin/env bash
# test_no_engine_line.sh — the built face no longer prints which engine answers.
# Needs a built ui/ (bash setup.sh).
set -u
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -f "$APP/ui/s2s-realtime-client.js" ] || { echo "skip: no built face (bash setup.sh)"; exit 0; }
pass=0; fail=0
hasnt() { if grep -qF -- "$2" "$1"; then fail=$((fail+1)); echo "FAIL $3"; else pass=$((pass+1)); echo "ok   $3"; fi; }
hasnt "$APP/ui/s2s-realtime-client.js" 'ymir.engine'                    "the client no longer handles the engine event"
hasnt "$APP/ui/s2s-realtime-client.js" 'rodd-engine'                    "the client no longer creates the engine line"
hasnt "$APP/ui/s2s-realtime-client.js" 'Answering from the graphics'   "no graphics-card status text is rendered"
hasnt "$APP/patch/patch-ui.py"         'Answering from the graphics'   "the patcher carries no graphics-card status text"
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
