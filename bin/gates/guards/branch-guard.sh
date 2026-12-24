#!/usr/bin/env bash
# branch-guard.sh — Rule 08: no push may land on a protected branch.
#
# Extracted from the ad-hoc .git/hooks/pre-push so the delivery gate is
# versioned and reproducible (installed by bin/gates/guards/fixes-guard.sh --install,
# or run by hand). A local merge on a verbal word is a decision, not a
# delivery — the gate is only fed by a PR (RULES/08-delivery-gate.md).
#
#   bin/gates/guards/branch-guard.sh            # pre-push: refs on stdin (hook mode)
#   bin/gates/guards/branch-guard.sh --branch X # check one branch name
#
#   bin/gates/guards/branch-guard.sh --documents <base> <head>
#                                    # exit 0 when base..head changes documents only
#   bin/gates/guards/branch-guard.sh --range <base> <head>
#                                    # judge the OUTBOUND diff: identity, keystore names, deny list
#
# OUTBOUND (plan 440 item 2): every push, to any branch and in any repository the fleet pushes to,
# is judged over the diff it sends: a personal mailbox in an added commit (identity-guard), a
# keystore/*.jks/keystore.properties asset or password in what it adds, and the home's deny list
# (public-guard --strict-names) on the added lines. A refusal names the rule, never the value.
#
# THE DOCUMENT ROAD (RULES/08, appended 2026-11-12). A push that lands on `main`
# is allowed when EVERY file it changes is a document, by this exact set:
#   docs/**/*.md         added or modified — except docs/features/_catalogue/**
#                        (fragments woven into FEATURES.md)
#   docs/fixes/<c>/*.md  added only (a fix note is never rewritten)
#   RULES/*.md           added, or modified with ZERO deleted lines (append-only)
# and the push is a fast-forward of what the branch already is. Any other path —
# code, config, script, app, AGENTS.md, a skill, a deletion, a rename — still
# leaves by PR.
#
# Exit codes: 0 = clear, 1 = blocked, 2 = usage.
set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR" && while [ ! -e "$PWD/.pi" ] || [ ! -d "$PWD/RULES" ]; do
  [ "$PWD" = / ] && break; cd ..; done; pwd)"
CODE="$ROOT"   # the ward's own tree: its libraries; ROOT becomes the repository judged
_t="$(python3 -I "$(dirname "${BASH_SOURCE[0]}")/target.py" "$ROOT" "$@")" || exit 2; eval "$_t"

PROTECTED="main master release production"

usage() {
  sed -n '2,26p' "$0" | sed 's/^# \{0,1\}//'
  exit 2
}

block() {  # <branch> [why]
  cat >&2 <<EOF
⛔ Rule 08 violation: direct push to '$1' is forbidden.
   Work leaves by PR: branch → commit → push → gh pr create → Glitnir review.
   Only a push whose every changed file is a document may land on '$1' directly.
   See RULES/08-delivery-gate.md
EOF
  [ -n "${2:-}" ] && printf 'why: %s\n' "$2" >&2
  printf 'error: branch-guard blocked a push to protected branch "%s"\n' "$1" >&2
  printf 'help: push a feature branch and open a PR instead (gh pr create)\n' >&2
  exit 1
}

is_protected() {  # <branch> — exit 0 when protected
  local b=${1-} p
  [ -n "$b" ] || return 1
  for p in $PROTECTED; do [ "$b" = "$p" ] && return 0; done
  return 1
}

# is_document_path <status> <path> <deleted-lines> — exit 0 when this one change is
# a document change by the set in the header. Status is git's A/M letter.
is_document_path() {
  local st="$1" p="$2" del="${3:-0}"
  case "$st" in A|M) ;; *) return 1 ;; esac
  case "$p" in
    docs/features/_catalogue/*) return 1 ;;
    docs/fixes/*/*.md) [ "$st" = A ] ;;
    docs/*.md) return 0 ;;
    RULES/*/*) return 1 ;;
    RULES/*.md) [ "$st" = A ] || [ "$del" = 0 ] ;;
    *) return 1 ;;
  esac
}

# DOC_WHY carries the first reason a range is not document-only, for the refusal.
DOC_WHY=""
documents_only() {  # <base> <head> — exit 0 when base..head changes documents only
  local base="$1" head="$2" st p del n=0 numstat names
  DOC_WHY=""
  git -C "$ROOT" cat-file -e "$base^{commit}" 2>/dev/null \
    || { DOC_WHY="the remote tip $base is not in this clone — fetch first"; return 1; }
  git -C "$ROOT" cat-file -e "$head^{commit}" 2>/dev/null \
    || { DOC_WHY="cannot read the pushed commit $head"; return 1; }
  git -C "$ROOT" merge-base --is-ancestor "$base" "$head" 2>/dev/null \
    || { DOC_WHY="not a fast-forward — a rewrite is never a document change"; return 1; }
  numstat="$(git -C "$ROOT" diff --no-renames --numstat "$base" "$head")"
  names="$(git -C "$ROOT" diff --no-renames --name-status "$base" "$head")"
  while IFS=$'\t' read -r st p; do
    [ -n "${p:-}" ] || continue
    n=$((n+1))
    del="$(printf '%s\n' "$numstat" | awk -F'\t' -v f="$p" '$3==f{print $2; exit}')"
    if ! is_document_path "$st" "$p" "${del:-0}"; then
      DOC_WHY="$p ($st) is not a document by the RULES/08 set"
      return 1
    fi
  done <<<"$names"
  [ "$n" -gt 0 ] || { DOC_WHY="the push changes no file"; return 1; }
  return 0
}

WARD_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_WHY=""
range_base() {  # <local_sha> <remote_sha> — where a pushed range starts
  local lsha="$1" rsha="$2" ZERO=0000000000000000000000000000000000000000
  if [ -n "${rsha:-}" ] && [ "$rsha" != "$ZERO" ] && git -C "$ROOT" cat-file -e "$rsha^{commit}" 2>/dev/null; then
    printf '%s' "$rsha"; return 0
  fi
  git -C "$ROOT" merge-base "$lsha" origin/main 2>/dev/null \
    || git -C "$ROOT" merge-base "$lsha" origin/master 2>/dev/null \
    || git -C "$ROOT" rev-list --max-parents=0 "$lsha" 2>/dev/null | tail -1
}

outbound_judge() {  # <base> <head> [label] — exit 1 when the diff must not leave
  local base="$1" head="$2" label="${3:-$2}" f i
  local -a files=()
  BASE_WHY=""
  git -C "$ROOT" cat-file -e "$base^{commit}" 2>/dev/null \
    || { printf 'branch-guard: outbound refused %s — the base %s is not in this clone\n' "$label" "$base" >&2; return 1; }
  git -C "$ROOT" cat-file -e "$head^{commit}" 2>/dev/null \
    || { printf 'branch-guard: outbound refused %s — cannot read %s\n' "$label" "$head" >&2; return 1; }
  while IFS= read -r f; do [ -n "$f" ] && files+=("$f"); done \
    < <(git -C "$ROOT" diff --name-only --diff-filter=ACMR "$base" "$head")

  # 1. identity: no commit in the pushed range may carry a personal mailbox
  if [ -r "$WARD_DIR/identity-guard.sh" ]; then
    local ident_out
    if ! ident_out="$(bash "$WARD_DIR/identity-guard.sh" --repo "$ROOT" --range "$base" "$head" 2>&1)"; then
      printf '%s\n' "$ident_out" >&2
      printf 'branch-guard: outbound refused %s — identity-guard refused a commit mailbox\n' "$label" >&2
      return 1
    fi
  fi

  # 2. keystore assets and password files never leave by any push, public or private
  for f in "${files[@]}"; do
    case "$(basename "$f")" in
      *.jks|*.keystore|*.p12|*.pfx|keystore.properties|release.keystore)
        printf 'branch-guard: outbound refused %s — a signing keystore file is in the diff: %s\n' "$label" "$f" >&2
        return 1 ;;
    esac
    case "$f" in
      bin/gates/guards/*|bin/gates/tests/*|*/tests/*|docs/*|*.md) continue ;;
    esac
    if git -C "$ROOT" diff -U0 --no-color "$base" "$head" -- "$f" 2>/dev/null \
       | grep -E '^\+' | grep -vE '^\+\+\+' | grep -vE '^\+\s*#' \
       | grep -Eq '(storePassword[[:space:]]*=|keyPassword[[:space:]]*=|keyAlias[[:space:]]*=|android\.key\.alias)'; then
      printf 'branch-guard: outbound refused %s — a keystore password/alias is in the diff: %s\n' "$label" "$f" >&2
      return 1
    fi
  done

  # 3. the home's deny list (operator words, machine names, private addresses) over the added lines
  if [ "${#files[@]}" -gt 0 ] && [ -r "$WARD_DIR/public-guard.py" ]; then
    local deny_out
    if ! deny_out="$(YMIR_GUARD_ROOT="$ROOT" python3 "$WARD_DIR/public-guard.py" --added "$base" "${files[@]}" --strict-names 2>&1)"; then
      printf '%s\n' "$deny_out" >&2
      printf 'branch-guard: outbound refused %s — the deny list refused what the diff adds\n' "$label" >&2
      return 1
    fi
  fi
  return 0
}

case "${1:-}" in
  -v|-V|--version) printf '1.1.0\n'; exit 0 ;;
  --documents)
    { [ -n "${2:-}" ] && [ -n "${3:-}" ]; } || usage
    if documents_only "$2" "$3"; then
      printf 'branch-guard[1]{gate,result}:\n  "documents","only documents"\n'; exit 0
    fi
    printf 'branch-guard[1]{gate,result}:\n  "documents","not documents only — %s"\n' "$DOC_WHY"; exit 1 ;;
  -h|--help) usage ;;
  --branch)
    b="${2:-}"; [ -n "$b" ] || usage
    is_protected "$b" && block "$b"
    printf 'branch-guard[1]{gate,result}:\n  "branch","ok"\n'; exit 0 ;;
  --range)
    { [ -n "${2:-}" ] && [ -n "${3:-}" ]; } || usage
    outbound_judge "$2" "$3" "$2..$3" || exit 1
    printf 'branch-guard[1]{gate,result}:\n  "outbound","clean"\n'; exit 0 ;;
  "") : ;;
  *) usage ;;
esac

# Judge the DESTINATION refs the push names, and nothing else. A push lands only
# on the branch it names, so standing on `main` while pushing — or deleting — a
# FEATURE branch is legal. The earlier "block when HEAD is protected" pre-check
# refused every such push, so deleting a merged branch from `main` needed
# --no-verify (found 2026-10-18). RULES/08 is about where a push LANDS, not about
# where the operator happens to be standing.
saw_ref=0
ZERO=0000000000000000000000000000000000000000
while read -r _local_ref local_sha remote_ref remote_sha; do
  [ -n "${remote_ref:-}" ] || continue
  saw_ref=1
  rb="${remote_ref#refs/heads/}"
  if [ "${local_sha:-$ZERO}" != "$ZERO" ]; then
    _base="$(range_base "$local_sha" "${remote_sha:-$ZERO}")"
    if [ -n "$_base" ] && [ "$_base" != "$local_sha" ]; then
      outbound_judge "$_base" "$local_sha" "$rb" || exit 1
    fi
  fi
  is_protected "$rb" || continue
  # The document road: an existing protected branch, moved forward, by documents only.
  # A creation or a deletion of a protected branch is never a document change.
  if [ "${local_sha:-$ZERO}" != "$ZERO" ] && [ "${remote_sha:-$ZERO}" != "$ZERO" ] \
     && documents_only "$remote_sha" "$local_sha"; then
    printf 'branch-guard: %s — documents only, the document road (RULES/08, 2026-11-12)\n' "$rb"
    continue
  fi
  block "$rb" "$DOC_WHY"
done

# No refs on stdin — run by hand rather than as a pre-push hook: judge the
# current branch, which is what a bare `git push` would land on.
if [ "$saw_ref" = 0 ]; then
  current="$(git -C "$ROOT" symbolic-ref --short HEAD 2>/dev/null || echo '')"
  is_protected "$current" && block "$current"
fi

printf 'branch-guard[1]{gate,result}:\n  "branch","ok"\n'
exit 0
