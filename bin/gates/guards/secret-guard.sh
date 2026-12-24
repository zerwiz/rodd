#!/usr/bin/env bash
# secret-guard.sh — refuse to commit obvious secrets or private env files.
#
#   bin/gates/guards/secret-guard.sh --session-scan [--home DIR] [--transcript-file FILE] ...
#   bin/gates/guards/secret-guard.sh            # scan the staged change (used as pre-commit)
#   bin/gates/guards/secret-guard.sh --install  # wire it into .git/hooks/pre-commit
#   bin/gates/guards/secret-guard.sh --all      # scan every tracked file once
#   bin/gates/guards/secret-guard.sh --range <base> <head>  # the files a push adds, read at <head>
#
# Exit 1 on any hit, so a commit is blocked before a secret leaves the machine.
set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR" && while [ ! -e "$PWD/.pi" ] || [ ! -d "$PWD/RULES" ]; do
  [ "$PWD" = / ] && break; cd ..; done; pwd)"
CODE="$ROOT"   # the ward's own tree: its libraries; ROOT becomes the repository judged
_t="$(python3 -I "$(dirname "${BASH_SOURCE[0]}")/target.py" "$ROOT" "$@")" || exit 2; eval "$_t"

# The scan itself is ONE Python pass (plan 448, P-0169). It used to run `git show | sed | grep`
# for every tracked file: on 7,471 files that was ~29,000 processes per --all and a 32-second
# burst for one guard run. Reading every blob through one `git cat-file --batch` keeps the
# process count flat from N to 10N files. config/fork-budget.yaml holds the row.
case "${1:-}" in
  -v|-V|--version) printf '1.0.0\n'; exit 0 ;;
  -h|--help) sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
  --install)
    # ONE HOME FOR THE HOOK TEXT (2026-11-20). This used to GENERATE a pre-commit body here, and the
    # shipped `.githooks/pre-commit` carried a different one: the generated copy wove the catalogue and
    # ran public/docs/private/vault/confidential-guard plus no-delete-guard, while the shipped file ran
    # the NDA gate, the secret scan and the retired-path gate. Two bodies meant the gate a commit met
    # depended on `core.hooksPath`. Worse, once the install seats the hooks with `core.hooksPath
    # .githooks`, `git rev-parse --git-path hooks` ANSWERS `.githooks` — so this heredoc would have
    # overwritten a TRACKED hook in the working tree. The shipped file is the one pre-commit (it now
    # carries the weaver and the staged wards too); this installer seats THAT file, and seats nothing
    # when the shipped directory is already the hooks directory.
    SRC="$ROOT/.githooks/pre-commit"
    if [ ! -r "$SRC" ]; then
      printf 'error: %s is missing\nhelp: the pre-commit hook has one home and it is that file\n' "$SRC" >&2
      exit 1
    fi
    # `git rev-parse --git-path hooks` resolves the hooks dir for a clone AND for a worktree, where
    # `$ROOT/.git` is a FILE — an installer that assumed a directory could seat no ward at all in the
    # place all the work happens (found 2026-11-03, installing from a worktree), and it honours
    # `core.hooksPath`, which is where a seat's hooks now live.
    hook="$(cd "$ROOT" && git rev-parse --git-path hooks 2>/dev/null || printf '%s/.git/hooks' "$ROOT")"
    case "$hook" in /*) ;; *) hook="$ROOT/$hook" ;; esac   # git may answer absolute or relative
    if [ -d "$hook" ] && [ "$(cd "$hook" && pwd -P)" = "$(cd "$ROOT/.githooks" && pwd -P)" ]; then
      printf 'secret-guard[1]{action,path}:\n  "install",".githooks/pre-commit (core.hooksPath names the shipped hook — nothing to copy)"\n'
      exit 0
    fi
    mkdir -p "$hook" || exit 1
    cp "$SRC" "$hook/pre-commit" && chmod +x "$hook/pre-commit" || exit 1
    printf 'secret-guard[1]{action,path}:\n  "install","%s"\n' "${hook#"$ROOT"/}/pre-commit"
    exit 0 ;;
esac

# SCAN_REV is what `git show <rev>:<path>` reads: the index (empty) for a commit, a commit for a range.
if [ "${1:-}" = "--session-scan" ]; then
  shift
  # Plan 440 item 1: the session-end hook scans the transcript and recent scratch files for a secret.
  exec python3 "$SCRIPT_DIR/../../vault/session_scan.py" "$@"
fi
SCAN_MODE="staged"; SCAN_BASE=""; SCAN_REV=""
if [ "${1:-}" = "--all" ]; then
  SCAN_MODE="all"
elif [ "${1:-}" = "--range" ]; then
  # THE PARKING ROAD (plan 339.1): a parked push is judged by what it ADDS, read from the pushed
  # commit itself — never the working tree, which a crash-survival push may not even match.
  [ -n "${2:-}" ] && [ -n "${3:-}" ] || { printf 'error: --range needs <base> <head>\n' >&2; exit 2; }
  SCAN_MODE="range"; SCAN_BASE="$2"; SCAN_REV="$3"
fi

python3 - "$ROOT" "$SCAN_MODE" "$SCAN_BASE" "$SCAN_REV" <<'PY'
import fnmatch, os, re, subprocess, sys
from pathlib import Path

ROOT = Path(sys.argv[1])
MODE, BASE, REV = sys.argv[2], sys.argv[3], sys.argv[4]

PATTERNS = re.compile(
    rb"(AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|(ghp|gho|ghs|ghr)_[A-Za-z0-9]{36}"
    rb"|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9-]+"
    rb"|AIza[0-9A-Za-z_-]{35}"
    rb"|(CLOUDFLARE_API_TOKEN|OPENCODE_GO_API_KEY|GITHUB_TOKEN|OPENAI_API_KEY|ANTHROPIC_API_KEY)"
    rb"\s*=\s*[A-Za-z0-9_./+=-]{8,})")

IGNORE = ROOT / ".secret-guardignore"
ignore = []
try:
    for line in IGNORE.read_text(encoding="utf-8", errors="replace").splitlines():
        p = line.strip()
        if p and not p.startswith("#"):
            ignore.append(p)
except OSError:
    pass


def ignored(rel):
    return any(fnmatch.fnmatchcase(rel, p) for p in ignore)


def git(*args):
    r = subprocess.run(["git", "-c", "safe.directory=*", "-C", str(ROOT), *args], capture_output=True)
    if r.returncode != 0:
        return []
    return [p for p in r.stdout.decode(errors="replace").splitlines() if p]


if MODE == "all":
    files = git("ls-files")
elif MODE == "range":
    files = git("diff", "--name-only", "--diff-filter=ACM", BASE, REV)
else:
    files = git("diff", "--cached", "--name-only", "--diff-filter=ACM")

hit = False
wanted = []
for rel in files:
    if not rel or ignored(rel):
        continue
    # A GUARD CONTAINS THE SHAPES IT LOOKS FOR. The guards shelf is where the patterns live,
    # so moving one made it newly staged and it flagged ITSELF — a false positive produced by a
    # rename. The detection shapes are the work; nothing in here is a credential.
    if rel.startswith("bin/gates/guards/") or rel == "bin/backend/fm-vendor-auth-probe.sh":
        continue
    if fnmatch.fnmatchcase(rel, ".env.local") or fnmatch.fnmatchcase(rel, "*/.env.local") \
            or fnmatch.fnmatchcase(rel, "*.env.local") or fnmatch.fnmatchcase(rel, ".env.realm") \
            or fnmatch.fnmatchcase(rel, "*/.env.realm"):
        print(f"secret-guard: private env file: {rel}", file=sys.stderr)
        hit = True
        continue
    spec = f"{REV}:{rel}" if REV else f":{rel}"
    wanted.append((rel, spec))

if wanted:
    inp = "".join(spec + "\n" for _rel, spec in wanted).encode("utf-8", errors="surrogateescape")
    proc = subprocess.run(["git", "-c", "safe.directory=*", "-C", str(ROOT), "cat-file", "--batch"],
                          input=inp, capture_output=True)
    data = proc.stdout
    pos = 0
    for rel, _spec in wanted:
        nl = data.find(b"\n", pos)
        if nl < 0:
            break
        header = data[pos:nl]
        pos = nl + 1
        parts = header.split()
        content = b""
        if len(parts) >= 3 and parts[1] == b"blob":
            try:
                size = int(parts[2])
            except ValueError:
                size = 0
            content = data[pos:pos + size]
            pos += size + 1
        cleaned = content.replace(b"AKIAIOSFODNN7EXAMPLE", b"")
        if any(PATTERNS.search(line) for line in cleaned.splitlines()):
            print(f"secret-guard: possible secret in {rel}", file=sys.stderr)
            hit = True

if hit:
    print("secret-guard: blocked — remove the secret or move it to a .example file", file=sys.stderr)
    raise SystemExit(1)
raise SystemExit(0)
PY
