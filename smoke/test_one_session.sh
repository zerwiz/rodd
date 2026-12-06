#!/usr/bin/env bash
# test_one_session.sh — one window holds one realtime session (2026-12-06).
# Measured 2026-12-05: one window held two sockets to the engine, because the recovery path called doStart() without
# a teardown and client.close() does not stop the microphone. The patcher now makes doStart() tear down a live session
# first, and closes a stray client at assignment. Runs on copies; the real face is never touched.
set -u
APP_SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENGINE="${RODD_ENGINE_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/ymir/rodd-engine}"   # allow-home-default: a cache, overridable
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0
ok()  { pass=$((pass+1)); printf 'ok   %s\n' "$1"; }
bad() { fail=$((fail+1)); printf 'FAIL %s\n' "$1"; }

if [ ! -f "$ENGINE/demo/main.js" ]; then
  printf 'skip no upstream face at %s (run setup.sh once)\n' "$ENGINE/demo"; exit 0
fi
cp -a "$ENGINE/demo" "$T/ui"

python3 "$APP_SRC/patch/patch-ui.py" "$T/ui" >/dev/null 2>&1 || bad "the patcher ran on the upstream face"
M="$T/ui/main.js"

n=$(grep -c 'rodd: one session' "$M")
[ "$n" = 1 ] && ok "doStart carries the one-session guard once" || bad "guard count after one run: $n"

awk '/^async function doStart\(audioContext = null\) \{/{getline a; getline b; print a; print b; exit}' "$M" \
  | grep -q 'if (client) { try { await teardown()' && ok "doStart tears a live session down before it starts" \
  || bad "the teardown is not the first act of doStart"

grep -B1 -E '^  client = c;$' "$M" | grep -q 'stray.close()' && ok "a racing stray client is closed at assignment" \
  || bad "no stray-client close before client = c"

python3 "$APP_SRC/patch/patch-ui.py" "$T/ui" >/dev/null 2>&1
n=$(grep -c 'rodd: one session' "$M"); s=$(grep -c 'stray.close()' "$M")
[ "$n" = 1 ] && [ "$s" = 1 ] && ok "a second patch run adds nothing" || bad "after a re-run: guard=$n stray=$s"

if command -v node >/dev/null 2>&1; then
  cp "$M" "$T/check.mjs"
  node --check "$T/check.mjs" 2>/dev/null && ok "the dressed main.js still parses" || bad "the dressed main.js does not parse"
fi

printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
