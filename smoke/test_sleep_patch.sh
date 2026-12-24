#!/usr/bin/env bash
# test_sleep_patch.sh — the built face carries the sleep/awake hook (needs a built ui/, bash setup.sh).
set -u
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -f "$APP/ui/main.js" ] || { echo "skip: no built face (bash setup.sh)"; exit 0; }
pass=0; fail=0
has()  { if grep -qF -- "$2" "$APP/ui/$1"; then pass=$((pass+1)); echo "ok   $3"; else fail=$((fail+1)); echo "FAIL $3"; fi; }
hasnt() { if grep -qF -- "$2" "$APP/ui/$1"; then fail=$((fail+1)); echo "FAIL $3"; else pass=$((pass+1)); echo "ok   $3"; fi; }
has    main.js  'rodd: sleep-awake'                       "the sleep/awake hook is seated"
has    main.js  'window.__roddWake = roddSleep'           "the window exposes the sleep/awake hooks"
has    main.js  'const muted = roddSleeping || micMuted || userAudioReplaying' "asleep mutes the capture path"
has    main.js  'camera_snapshot: raw.camera_snapshot ?? true' "the rest of the face is intact"
has    sleep.js 'export function createSleepWake'         "sleep.js is copied into the face"
hasnt  main.js  'SLEEP_JS'                                "no stop-button sleep path remains"
for f in main.js sleep.js; do node --check "$APP/ui/$f" 2>/dev/null || { fail=$((fail+1)); echo "FAIL $f does not parse"; }; done
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
