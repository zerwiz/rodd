#!/usr/bin/env bash
# test_sessions_patch.sh — the built face carries the session memory edits (plan 451 part 5). Needs a built ui/ (bash setup.sh).
set -u
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -f "$APP/ui/main.js" ] || { echo "skip: no built face (bash setup.sh)"; exit 0; }
pass=0; fail=0
has() { if grep -qF -- "$2" "$APP/ui/$1"; then pass=$((pass+1)); echo "ok   $3"; else fail=$((fail+1)); echo "FAIL $3"; fi; }
has main.js 'from "./sessions.js"'        "main.js imports the session memory"
has main.js 'roddSessionPrime(c);'        "a connected line re-primes the engine"
has main.js 'roddSessionLine(d);'         "every finished turn is kept as it goes"
has main.js 'roddMountMenu();'            "the menu is mounted"
has main.js 'roddTalk.brief'              "the brief names the arm holder he talks to"
for f in main.js sessions.js; do node --check "$APP/ui/$f" 2>/dev/null || { fail=$((fail+1)); echo "FAIL $f does not parse"; }; done
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
