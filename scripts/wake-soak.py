#!/usr/bin/env python3
"""wake-soak.py — how often does the wake ear trigger on audio that is not the wake phrase?

Runs the window's real listener (wake/listener.py, the same Vosk grammar) over audio files and counts what the
shared rules (skydive/core/wake.mjs) would do with each finished utterance. No microphone, no network.

  wake-soak.py --model <vosk model dir> [--expect none|wake|sleep|off] <audio file>...

--expect none   (default) every file is ordinary speech: any wake, sleep or off is a false trigger; exit 1 if any.
--expect <what> every file carries that command: a file that does not produce it is a miss; exit 1 if any.
Prints one line per file and a total with the audio's length. Needs ffmpeg and node 20+.
"""
import argparse
import json
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
LISTENER = HERE.parent / "wake" / "listener.py"
CLASSIFY = HERE.parent / "skydive" / "core" / "wake.mjs"


def grammar() -> str:
    code = f"import({json.dumps(CLASSIFY.as_uri())}).then(m=>console.log(JSON.stringify(m.GRAMMAR)))"
    return subprocess.run(["node", "-e", code], capture_output=True, text=True, check=True).stdout.strip()


def classify(text: str, conf: float) -> str:
    code = (f"import({json.dumps(CLASSIFY.as_uri())}).then(m=>console.log(m.classify(process.argv[1], Number(process.argv[2])) ?? ''))")
    return subprocess.run(["node", "-e", code, text, str(conf)], capture_output=True, text=True, check=True).stdout.strip()


def seconds(path: str) -> float:
    out = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", path],
                         capture_output=True, text=True)
    return float(out.stdout.strip() or 0)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--expect", default="none", choices=["none", "wake", "sleep", "off"])
    ap.add_argument("files", nargs="+")
    a = ap.parse_args()
    gram, bad, total = grammar(), 0, 0.0
    for f in a.files:
        raw = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", f, "-ar", "16000", "-ac", "1", "-f", "s16le", "-"],
                             capture_output=True, check=True).stdout + b"\0" * 32000
        out = subprocess.run([sys.executable, str(LISTENER), "--model", a.model, "--grammar", gram, "--stdin"],
                             input=raw, capture_output=True).stdout.decode().splitlines()
        events = []
        for line in out:
            try:
                heard = json.loads(line)
            except ValueError:
                continue
            ev = classify(heard["text"], heard["conf"])
            if ev:
                events.append(ev)
        total += seconds(f)
        ok = (not events) if a.expect == "none" else (a.expect in events)
        bad += 0 if ok else 1
        print(f"{'ok  ' if ok else 'FAIL'} {f}  events={events}")
    verdict = "false triggers" if a.expect == "none" else "misses"
    print(f"{len(a.files)} files, {total / 60:.1f} minutes of audio, {bad} {verdict}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
