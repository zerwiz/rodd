#!/usr/bin/env bash
# test_skydive_dock.sh — the built face lays out its bottom buttons in one dock (Skydive switch + ask buttons +
# camera chip) with the wake badge in its own right slot, and lifts the camera preview above the bar.
# Needs a built ui/ (bash setup.sh).
set -u
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -f "$APP/ui/index.html" ] || { echo "skip: no built face (bash setup.sh)"; exit 0; }
pass=0; fail=0
has()  { if grep -qF -- "$2" "$APP/ui/$1"; then pass=$((pass+1)); echo "ok   $3"; else fail=$((fail+1)); echo "FAIL $3"; fi; }
hasnt() { if grep -qF -- "$2" "$APP/ui/$1"; then fail=$((fail+1)); echo "FAIL $3"; else pass=$((pass+1)); echo "ok   $3"; fi; }
has   index.html '<div id="rodd-bottom-bar">'                  "the bottom bar exists"
has   index.html '<div id="rodd-bottom-dock">'                 "the bottom-left dock exists"
has   index.html '<div id="rodd-bottom-right">'                "the wake badge has its own right slot"
has   index.html 'dockRow.appendChild(camShow)'                "the camera Show chip joins the dock"
has   index.html 'right.appendChild(w)'                        "the wake badge joins the right slot"
has   index.html 'var(--rodd-bar-h'                            "the camera preview clears the bar height"
has   index.html '#rodd-cam-hide { position: fixed;'           "the Hide button stays on the preview"
hasnt index.html '#rodd-skydive { position: fixed'             "the Skydive switch is no longer fixed by itself"
hasnt index.html 'show.style.top'                              "the Show chip is no longer placed over the preview by script"
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
