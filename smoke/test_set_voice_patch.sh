#!/usr/bin/env bash
# test_set_voice_patch.sh — the patcher carries Forseti's live patch into source (2026-12-15): the mic-interruption
# sentence in the brief and the set_voice hook that moves the page to the voice he asked for.
# Runs on copies of the upstream face; the real face is never touched.
set -u
APP_SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENGINE="${RODD_ENGINE_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/ymir/rodd-engine}"   # allow-home-default: a cache, overridable
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0
ok()  { pass=$((pass+1)); printf 'ok   %s\n' "$1"; }
bad() { fail=$((fail+1)); printf 'FAIL %s\n' "$1"; }
[ -f "$ENGINE/demo/main.js" ] || { printf 'skip no upstream face at %s\n' "$ENGINE/demo"; exit 0; }
cp -a "$ENGINE/demo" "$T/ui"
python3 "$APP_SRC/patch/patch-ui.py" "$T/ui" >/dev/null 2>&1 || bad "the patcher ran"
M="$T/ui/main.js"
[ "$(grep -c 'rodd: set_voice' "$M")" = 1 ] && ok "the set_voice hook is in once" || bad "set_voice hook count"
python3 "$APP_SRC/patch/patch-ui.py" "$T/ui" >/dev/null 2>&1
[ "$(grep -c 'rodd: set_voice' "$M")" = 1 ] && ok "a second run adds nothing" || bad "not idempotent"
grep -q 'his microphone may interrupt you' "$M" && ok "the brief carries the mic-interruption sentence" || bad "no mic sentence"
if command -v node >/dev/null; then
  cp "$M" "$T/main.mjs"
  node --check "$T/main.mjs" 2>/dev/null && ok "the patched main.js parses" || bad "main.js does not parse"
fi
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" = 0 ]
