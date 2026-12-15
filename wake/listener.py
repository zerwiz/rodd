#!/usr/bin/env python3
"""listener.py — the on-device ear for the wake phrase: microphone → Vosk (a fixed small grammar) → one JSON line
per finished utterance that carried words. No audio is kept and nothing leaves the machine.

  listener.py --model <vosk model dir> --grammar '<json list>' [--target <pipewire node>] [--stdin]

The capture stream is named ymir-rodd, so the desk's "is there a call" check does not count it as a call.
"""
import argparse
import json
import subprocess
import sys

from vosk import KaldiRecognizer, Model, SetLogLevel

RATE = 16000


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--grammar", required=True)
    ap.add_argument("--target", default="", help="a PipeWire node to record from instead of the default source")
    ap.add_argument("--stdin", action="store_true", help="raw 16 kHz mono s16 on stdin (tests)")
    a = ap.parse_args()
    SetLogLevel(-1)
    rec = KaldiRecognizer(Model(a.model), RATE, a.grammar)
    rec.SetWords(True)
    mic = None
    source = sys.stdin.buffer
    if not a.stdin:
        cmd = ["pw-record", "--rate", str(RATE), "--channels", "1", "--format", "s16",
               "-P", '{ application.name = "ymir-rodd" node.name = "ymir-rodd-wake" }']
        if a.target:
            cmd += ["--target", a.target]
        mic = subprocess.Popen(cmd + ["-"], stdout=subprocess.PIPE)
        source = mic.stdout

    def say(result: str) -> None:
        words = json.loads(result).get("result") or []
        if not words:
            return
        known = [w["conf"] for w in words if w["word"] != "[unk]"]
        if known:
            print(json.dumps({"text": " ".join(w["word"] for w in words), "conf": min(known)}), flush=True)

    try:
        while data := source.read(8000):
            if rec.AcceptWaveform(data):
                say(rec.Result())
        say(rec.FinalResult())
    finally:
        if mic:
            mic.terminate()


if __name__ == "__main__":
    main()
