"""see.py — Rödd's eyes and ears for the phone (plan 420, phases 3 and 4).

patch-ui.py copies this file beside the face's server.py and mounts its router there, so the phone reaches
it through the same hall login as the page itself: the doors are the page's own origin, nothing else.

  POST /api/see    {"session": id, "frame": "data:image/jpeg;base64,…"}        keep the newest frame
                   {"session": id, "text": "what do I tap?", "lang": "sv"|"en"} answer about that frame
                   {"session": id, "end": true}                                 forget the session now
  POST /api/see    {"session": id, "question": …, "context": …, "frame": {mime,data,width,height}, "lang": …}
                   Skydive on the phone (plan 433): {answer, marks, actions}, through skydive/door.mjs; nothing kept
  POST /api/record {"started": ms, "lang": …, "lines": […]}   "record this": filed as a meeting and noted in the well
  POST /api/wake   {"device": id, "loudness": n}   who heard "Hey Vár" best answers: {answer: bool}
  POST /api/state  {"device": id, "state": "awake"|"asleep"|"off"}      GET /api/state: every device's
  POST /api/hear?lang=sv|en   body: a 16-bit mono WAV                           the words in it (whisper)
  POST /api/speak  {"text": …, "voice": "af_nicole", "lang": "en"}             the house voice (Kokoro) as audio/wav
  GET  /api/speak/voices                                                       the Kokoro voices the host holds
  GET  /api/see/health        which minds the eyes would ask, and whether the ear can load

What it must never do, and therefore does not:

  · A frame is HELD IN MEMORY ONLY — one per session, replaced by the next, dropped when the session ends
    or after FRAME_TTL seconds. Nothing is written to disk and nothing is logged but the timing.
  · A frame goes to a mind the house already holds a key for (pi's own store, ~/.pi/agent/auth.json),
    online first and the fleet's own rail after it (RODD_SEE_MODELS). No other door.
  · A recording is transcribed and dropped; it is never kept.
"""
from __future__ import annotations

import asyncio
import base64
import io
import json
import logging
import os
import re
import subprocess
import threading
import time
import wave
from pathlib import Path

import httpx
from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import JSONResponse, Response

router = APIRouter()
log = logging.getLogger("rodd.see")

FRAME_MAX = 3_000_000        # decoded bytes; a 720-wide JPEG is ~60-150 kB
FRAME_TTL = 60               # seconds a frame stays answerable after it arrived
SESSION_TTL = 900            # a session nobody touched for this long is forgotten
TURNS_KEPT = 6               # the last few questions and answers, so "and then?" makes sense
WAV_MAX = 4_000_000          # ~2 minutes of 16 kHz mono

# Online first, the fleet's rail after it. Each is <provider>/<model> as pi names it; a provider the house
# holds no key or address for is skipped, never guessed. Both defaults see images and answered a test frame
# in 2.7 s and 5.3 s (plan 420, 2026-12-13).
DEFAULT_MODELS = "opencode-go/glm-5.3-flash,opencode-go/mimo-v2.6-flash"
# The address of a provider pi carries built in (it is in no models.json). It is the provider's own public
# door, not an address of the house.
BUILT_IN_BASE = {"opencode-go": "https://opencode.ai/inference/go/openai/v1"}

PI_DIR = Path(os.environ.get("PI_CODING_AGENT_DIR") or Path.home() / ".pi" / "agent")

LANGS = {"sv": "Swedish", "en": "English"}

_sessions: dict[str, dict] = {}
_lock = threading.Lock()


def _now() -> float:
    return time.monotonic()


def _sweep() -> None:
    cut = _now() - SESSION_TTL
    with _lock:
        for sid in [k for k, v in _sessions.items() if v["seen"] < cut]:
            del _sessions[sid]


def _session(sid: str) -> dict:
    with _lock:
        s = _sessions.get(sid)
        if s is None:
            s = _sessions[sid] = {"frame": None, "frame_at": 0.0, "turns": [], "seen": _now()}
        s["seen"] = _now()
        return s


def _read_json(path: Path) -> dict:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}


def _minds() -> list[dict]:
    """The chain of minds that can see, each with its address and key resolved from pi's own files."""
    auth = _read_json(PI_DIR / "auth.json")
    models = _read_json(PI_DIR / "models.json").get("providers", {})
    out = []
    for item in (os.environ.get("RODD_SEE_MODELS") or DEFAULT_MODELS).split(","):
        item = item.strip()
        if "/" not in item:
            continue
        provider, model = item.split("/", 1)
        base = (models.get(provider) or {}).get("baseUrl") or BUILT_IN_BASE.get(provider, "")
        entry = auth.get(provider) or {}
        key = entry.get("key") if isinstance(entry, dict) else ""
        if not base:
            continue
        out.append({"provider": provider, "model": model, "base": base.rstrip("/"), "key": key or ""})
    return out


def _brief(lang: str) -> str:
    tongue = LANGS.get(lang, "the language he speaks")
    return (
        "You are Rödd, the house's voice, helping the Allfather use his Android phone. "
        "With each question you get the newest picture of his phone screen. "
        f"Answer aloud in {tongue}: one to three short spoken sentences, no markdown, no lists, no emoji. "
        "Say what is on the screen only as far as it helps, then say exactly what to tap: the words on the "
        "button or field and where it is (top left, bottom right, under the search bar). "
        "If no picture came with the question, say you cannot see the screen right now. "
        "Never read out a password, a code or a card number you can see."
    )


async def _ask(sid: str, s: dict, text: str, lang: str) -> dict:
    frame = s["frame"] if s["frame"] and _now() - s["frame_at"] < FRAME_TTL else None
    content: list[dict] = [{"type": "text", "text": text}]
    if frame:
        content.append({"type": "image_url",
                        "image_url": {"url": "data:image/jpeg;base64," + base64.b64encode(frame).decode()}})
    messages = [{"role": "system", "content": _brief(lang)}]
    for q, a in s["turns"][-TURNS_KEPT:]:
        messages += [{"role": "user", "content": q}, {"role": "assistant", "content": a}]
    messages.append({"role": "user", "content": content})

    minds = _minds()
    if not minds:
        raise HTTPException(status_code=503, detail="no mind that can see is configured on this host")
    tried = []
    for m in minds:
        headers = {"Content-Type": "application/json", "User-Agent": "rodd-see/1"}
        if m["key"]:
            headers["Authorization"] = "Bearer " + m["key"]
        if m["provider"].startswith("opencode"):
            # OpenCode routes a conversation by its session; without it the request is refused (HTTP 400).
            headers["x-opencode-session"] = "rodd-see-" + sid[:40]
            headers["x-opencode-client"] = "rodd"
        body = {"model": m["model"], "messages": messages, "max_tokens": 300, "temperature": 0.3}
        t = _now()
        try:
            async with httpx.AsyncClient(timeout=30.0) as http:
                r = await http.post(m["base"] + "/chat/completions", headers=headers, json=body)
            if r.status_code != 200:
                tried.append(f"{m['provider']}/{m['model']}: HTTP {r.status_code}")
                continue
            answer = (r.json()["choices"][0]["message"].get("content") or "").strip()
            if not answer:
                tried.append(f"{m['provider']}/{m['model']}: an empty answer")
                continue
        except Exception as exc:  # one mind away is a reason to ask the next, not to fail
            tried.append(f"{m['provider']}/{m['model']}: {type(exc).__name__}")
            continue
        ms = int((_now() - t) * 1000)
        with _lock:
            s["turns"] = (s["turns"] + [(text, answer)])[-TURNS_KEPT:]
        log.info("see: answered in %d ms by %s/%s (frame: %s)", ms, m["provider"], m["model"], bool(frame))
        return {"answer": answer, "model": f"{m['provider']}/{m['model']}", "saw": bool(frame), "ms": ms}
    raise HTTPException(status_code=502, detail="no mind answered: " + "; ".join(tried))


# ---- Skydive on the phone (plan 433) -----------------------------------------------------------------

# patch-ui.py copies skydive/ beside this file; in the repository it sits one level up.
SKYDIVE = next((d for d in (Path(__file__).resolve().parent / "skydive",
                            Path(__file__).resolve().parent.parent / "skydive") if (d / "door.mjs").is_file()), None)
WAKE_WINDOW = 1.2            # seconds in which two devices that heard one "Hey Vár" are compared
_wakes: list[dict] = []
_states: dict[str, dict] = {}


async def _skydive(body: dict) -> dict:
    if SKYDIVE is None:
        raise HTTPException(status_code=503, detail="the Skydive core is not installed on this host")
    frame = body.get("frame")
    if frame is not None and (not isinstance(frame, dict) or len(str(frame.get("data") or "")) > FRAME_MAX * 4 // 3):
        raise HTTPException(status_code=413, detail="the frame is too large")
    proc = await asyncio.create_subprocess_exec(
        os.environ.get("RODD_NODE", "node"), str(SKYDIVE / "door.mjs"),
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
    try:
        out, err = await asyncio.wait_for(proc.communicate(json.dumps(body).encode()), timeout=100)
    except asyncio.TimeoutError:
        proc.kill()
        await proc.wait()
        raise HTTPException(status_code=504, detail="no mind answered in time")
    if proc.returncode != 0:
        raise HTTPException(status_code=502, detail=err.decode("utf-8", "replace")[:200])
    reply = json.loads(out)
    log.info("skydive: answered by %s (frame: %s)", reply.get("road"), bool(frame))
    return reply


async def _json(request: Request) -> dict:
    try:
        body = await request.json()
    except Exception:
        raise HTTPException(status_code=400, detail="a JSON body is required")
    if not isinstance(body, dict):
        raise HTTPException(status_code=400, detail="a JSON object is required")
    return body


@router.post("/api/wake")
async def wake(request: Request):
    body = await _json(request)
    mine = {"device": str(body.get("device") or "")[:40], "loudness": int(body.get("loudness") or 0), "at": _now()}
    _wakes[:] = [w for w in _wakes if mine["at"] - w["at"] < WAKE_WINDOW] + [mine]
    await asyncio.sleep(WAKE_WINDOW / 2)
    heard = [w for w in _wakes if abs(w["at"] - mine["at"]) < WAKE_WINDOW]
    best = max(heard or [mine], key=lambda w: (w["loudness"], w["device"]))
    return {"answer": best["device"] == mine["device"]}


@router.post("/api/state")
async def set_state(request: Request):
    body = await _json(request)
    state = body.get("state")
    device = str(body.get("device") or "")[:40]
    if state not in ("awake", "asleep", "off") or not device:
        raise HTTPException(status_code=400, detail="a device and a state are required")
    if len(_states) >= 32 and device not in _states:
        del _states[min(_states, key=lambda k: _states[k]["at"])]
    _states[device] = {"state": state, "at": _now()}
    return {"ok": True}


@router.get("/api/state")
def get_state():
    return {k: v["state"] for k, v in _states.items()}


def _file_recording(started: float, lines: list[str]) -> str:
    """One meeting folder on the home's shelf, then Snotra's ladder and one line in the well."""
    root = Path(os.environ.get("YMIR_ROOT") or Path.home() / "ymir-runtime")
    home = os.environ.get("YMIR_HOME")
    if not home:
        got = subprocess.run(["bash", "-c", '. "$1/bin/vault/hoard-lib.sh" && ymir_home_root H && printf %s "$H"',
                              "_", str(root)], capture_output=True, text=True, timeout=15)
        home = got.stdout.strip()
    if not home or not Path(home).is_dir():
        raise RuntimeError("the home could not be resolved on this host")
    when = time.localtime(started)
    name = time.strftime("%Y-%m-%d-phone-%H%M%S", when)
    folder = Path(home) / "life" / "meetings" / "self" / name
    folder.mkdir(parents=True, exist_ok=True)
    head = f"# Recorded on the phone, {time.strftime('%Y-%m-%d %H:%M', when)}\n\n"
    (folder / "transcript.md").write_text(head + "\n".join(lines) + "\n", encoding="utf-8")
    env = {**os.environ, "YMIR_HOME": home}
    quiet = {"stdout": subprocess.DEVNULL, "stderr": subprocess.DEVNULL, "env": env, "start_new_session": True}
    ladder, well = root / "bin/records/snotra-ladder.sh", root / "bin/records/well-write.sh"
    if ladder.is_file():
        subprocess.Popen(["bash", str(ladder), "run", str(folder)], **quiet)
    if well.is_file():
        subprocess.Popen(["bash", str(well), "observe", f"A talk was recorded on the phone: meeting {name}.",
                          "--store", "episodic", "--source", "rodd", "--key", f"rodd-record-{name}"], **quiet)
    return name


@router.post("/api/record")
async def record(request: Request):
    body = await _json(request)
    lines = [str(x)[:2000] for x in (body.get("lines") or []) if str(x).strip()][:5000]
    if not lines:
        raise HTTPException(status_code=400, detail="nothing was recorded")
    try:
        started = float(body.get("started") or 0) / 1000 or time.time()
        name = await asyncio.to_thread(_file_recording, started, lines)
    except (OSError, RuntimeError, ValueError, OverflowError, subprocess.SubprocessError) as exc:
        raise HTTPException(status_code=503, detail=f"the recording was not filed: {exc}"[:200])
    return {"filed": name}


@router.post("/api/see")
async def see(request: Request):
    body = await _json(request)
    if body.get("question"):
        return await _skydive(body)
    sid = str(body.get("session") or "").strip()
    if not sid or len(sid) > 80:
        raise HTTPException(status_code=400, detail="a session id is required")
    _sweep()
    if body.get("end"):
        with _lock:
            _sessions.pop(sid, None)
        return {"ended": True}
    s = _session(sid)
    out: dict = {}
    frame = body.get("frame")
    if frame:
        raw = str(frame).split(",", 1)[-1]
        try:
            data = base64.b64decode(raw, validate=False)
        except Exception:
            raise HTTPException(status_code=400, detail="the frame is not base64")
        if len(data) > FRAME_MAX:
            raise HTTPException(status_code=413, detail="the frame is too large")
        with _lock:
            s["frame"], s["frame_at"] = data, _now()
        out["kept"] = True
    text = str(body.get("text") or "").strip()
    if text:
        lang = str(body.get("lang") or "")[:2]
        out.update(await _ask(sid, s, text[:2000], lang))
    return out


# ---- the ear ---------------------------------------------------------------------------------------

_ear = {"model": None, "error": ""}
_ear_lock = threading.Lock()


def _load_ear():
    with _ear_lock:
        if _ear["model"] is None and not _ear["error"]:
            try:
                from faster_whisper import WhisperModel  # the voice host's own ear, in the same venv
                name = os.environ.get("RODD_HEAR_MODEL", "small")
                threads = int(os.environ.get("RODD_HEAR_THREADS", "4"))
                _ear["model"] = WhisperModel(name, device="cpu", compute_type="int8", cpu_threads=threads)
            except Exception as exc:
                _ear["error"] = f"{type(exc).__name__}: {exc}"[:200]
        return _ear["model"]


def _transcribe(wav: bytes, lang: str) -> dict:
    import numpy as np
    with wave.open(io.BytesIO(wav)) as w:
        if w.getsampwidth() != 2:
            raise ValueError("16-bit PCM only")
        rate, chans = w.getframerate(), w.getnchannels()
        pcm = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768.0
    if chans > 1:
        pcm = pcm.reshape(-1, chans).mean(axis=1)
    if rate != 16000:
        idx = np.linspace(0, len(pcm) - 1, int(len(pcm) * 16000 / rate))
        pcm = np.interp(idx, np.arange(len(pcm)), pcm).astype(np.float32)
    model = _load_ear()
    if model is None:
        raise RuntimeError(_ear["error"] or "the ear did not load")
    with _ear_lock:  # one transcription at a time: the host is shared with the voice engine
        segs, info = model.transcribe(pcm, language=lang or None, beam_size=1, vad_filter=True)
        text = " ".join(seg.text.strip() for seg in segs).strip()
    return {"text": text, "language": info.language, "seconds": round(len(pcm) / 16000, 2)}


@router.post("/api/hear")
async def hear(request: Request, lang: str = ""):
    wav = await request.body()
    if not wav:
        raise HTTPException(status_code=400, detail="a WAV body is required")
    if len(wav) > WAV_MAX:
        raise HTTPException(status_code=413, detail="the recording is too long")
    lang = lang[:2] if lang[:2] in LANGS else ""
    t = _now()
    try:
        out = await asyncio.to_thread(_transcribe, wav, lang)
    except (wave.Error, ValueError, EOFError) as exc:
        raise HTTPException(status_code=400, detail=f"not a 16-bit WAV: {exc}")
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"the ear is not available here: {exc}"[:240])
    out["ms"] = int((_now() - t) * 1000)
    return JSONResponse(out)


# ---- the house voice for the phone (the phone's second ask, 2026-12-15) ---------------------------------------
# The phone used to speak with its own text-to-speech. This door hands it the house's Kokoro instead: the app posts
# the words, the host asks its own Kokoro engine and returns the WAV. The engine's address is the one value the
# host already has (KOKORO_URL, else KOKORO_SERVICE_URL, else the engine's loopback default) and never leaves here.
SPEAK_MAX = 1500             # characters in one request; the app sends one reply at a time
SPEAK_TIMEOUT = 60
DEFAULT_VOICE = "af_nicole"
# Kokoro's first letter is the language, the second the gender. Only these have a Kokoro voice; Swedish has none.
KOKORO_LANGS = {"a": "en-us", "b": "en-gb"}
VOICE_RE = re.compile(r"^[a-z]{2}_[a-z0-9]{2,24}$")
_voices_cache: dict = {"at": 0.0, "list": []}


def _kokoro_speech_url() -> str:
    explicit = os.environ.get("KOKORO_URL", "").strip().rstrip("/")
    if explicit:
        return explicit if explicit.endswith("/v1/audio/speech") else explicit + "/v1/audio/speech"
    base = os.environ.get("KOKORO_SERVICE_URL", "").strip().rstrip("/") or "http://127.0.0.1:8765"
    return base + "/v1/audio/speech"


def speak_plan(body: dict) -> dict:
    """The Kokoro request for one phone request, or raises HTTPException saying why there is none."""
    text = str(body.get("text", "")).strip()
    if not text:
        raise HTTPException(status_code=400, detail="text is required")
    if len(text) > SPEAK_MAX:
        text = text[:SPEAK_MAX]
    lang = str(body.get("lang", "en"))[:2]
    if lang not in ("en", ""):
        # Kokoro has no Swedish voice: say so, so the phone speaks it itself and tells him why
        raise HTTPException(status_code=422, detail=f"the house voice has no {LANGS.get(lang, lang)} voice")
    voice = str(body.get("voice", "") or DEFAULT_VOICE)
    if not VOICE_RE.match(voice) or voice[0] not in KOKORO_LANGS:
        raise HTTPException(status_code=400, detail="that is not a house voice")
    return {"model": "kokoro", "input": text, "voice": voice, "lang": KOKORO_LANGS[voice[0]],
            "response_format": "wav"}


@router.post("/api/speak")
async def speak(request: Request):
    plan = speak_plan(await _json(request))
    t = _now()
    try:
        async with httpx.AsyncClient(timeout=SPEAK_TIMEOUT) as client:
            r = await client.post(_kokoro_speech_url(), json=plan)
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=503, detail=f"the house voice is not answering: {type(exc).__name__}")
    if r.status_code != 200 or len(r.content) < 64:
        raise HTTPException(status_code=503, detail=f"the house voice answered {r.status_code}")
    log.info("speak: %d chars, %s, %d ms", len(plan["input"]), plan["voice"], int((_now() - t) * 1000))
    return Response(content=r.content, media_type="audio/wav", headers={"Cache-Control": "no-store"})


def _voice_list() -> list[dict]:
    """The Kokoro voices this host holds, read from the engine's own list (bin/voice/voices.py), kept 10 minutes."""
    if _voices_cache["list"] and _now() - _voices_cache["at"] < 600:
        return _voices_cache["list"]
    root = Path(os.environ.get("YMIR_RUNTIME_DIR") or Path.home() / "ymir-runtime")
    found: list[dict] = []
    try:
        out = subprocess.run(["python3", str(root / "bin" / "voice" / "voices.py"), "list", "--json"],
                             capture_output=True, text=True, timeout=20)
        for v in json.loads(out.stdout).get("voices", []):
            if v.get("id", "")[:1] in KOKORO_LANGS and VOICE_RE.match(v["id"]):
                found.append({"id": v["id"], "name": v.get("name", v["id"]),
                              "language": v.get("language", ""), "gender": v.get("gender", "")})
    except (OSError, ValueError, subprocess.SubprocessError):
        found = []
    if not found:
        found = [{"id": DEFAULT_VOICE, "name": "nicole", "language": "American English", "gender": "female"}]
    _voices_cache.update(at=_now(), list=found)
    return found


@router.get("/api/speak/voices")
async def speak_voices():
    voices = await asyncio.to_thread(_voice_list)
    return {"default": DEFAULT_VOICE, "voices": voices}


@router.get("/api/see/health")
def health():
    return {
        "minds": [f"{m['provider']}/{m['model']}" + ("" if m["key"] or not m["provider"].startswith("opencode")
                                                       else " (no key)") for m in _minds()],
        "sessions": len(_sessions),
        "ear": "loaded" if _ear["model"] is not None else (_ear["error"] or "loads on first use"),
    }
