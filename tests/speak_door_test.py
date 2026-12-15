"""speak_door_test.py — /api/speak and /api/speak/voices on the host (see.py), against a fake Kokoro.

Run with the engine's own python:  ~/venvs/s2s/bin/python -m unittest tests/speak_door_test.py
"""
import importlib.util
import json
import os
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

from fastapi import FastAPI
from fastapi.testclient import TestClient

SEE = Path(__file__).resolve().parent.parent / "patch" / "see.py"
spec = importlib.util.spec_from_file_location("see", SEE)
see = importlib.util.module_from_spec(spec)
spec.loader.exec_module(see)

WAV = b"RIFF" + b"\x00" * 200
SEEN = []


class Fake(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        SEEN.append((self.path, body))
        self.send_response(200)
        self.send_header("Content-Type", "audio/wav")
        self.end_headers()
        self.wfile.write(WAV)

    def log_message(self, *a):
        pass


class SpeakDoor(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.srv = HTTPServer(("127.0.0.1", 0), Fake)
        threading.Thread(target=cls.srv.serve_forever, daemon=True).start()
        os.environ["KOKORO_URL"] = f"http://127.0.0.1:{cls.srv.server_port}"
        app = FastAPI()
        app.include_router(see.router)
        cls.c = TestClient(app)

    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown()

    def setUp(self):
        SEEN.clear()

    def test_the_words_become_a_wav_from_kokoro_with_the_chosen_voice(self):
        r = self.c.post("/api/speak", json={"text": "Hello there.", "voice": "bm_george", "lang": "en"})
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.headers["content-type"], "audio/wav")
        self.assertEqual(r.content, WAV)
        path, body = SEEN[0]
        self.assertEqual(path, "/v1/audio/speech")
        self.assertEqual((body["voice"], body["lang"], body["input"]), ("bm_george", "en-gb", "Hello there."))

    def test_the_default_voice_and_the_length_cap(self):
        self.c.post("/api/speak", json={"text": "x" * 5000})
        body = SEEN[0][1]
        self.assertEqual(body["voice"], "af_nicole")
        self.assertEqual(len(body["input"]), see.SPEAK_MAX)

    def test_swedish_has_no_house_voice_and_the_phone_is_told_why(self):
        r = self.c.post("/api/speak", json={"text": "Hej", "lang": "sv"})
        self.assertEqual(r.status_code, 422)
        self.assertIn("Swedish", r.json()["detail"])
        self.assertEqual(SEEN, [])

    def test_bad_requests_never_reach_the_engine(self):
        self.assertEqual(self.c.post("/api/speak", json={"text": " "}).status_code, 400)
        self.assertEqual(self.c.post("/api/speak", json={"text": "a", "voice": "../x"}).status_code, 400)
        self.assertEqual(self.c.post("/api/speak", json={"text": "a", "voice": "jf_alpha"}).status_code, 400)
        self.assertEqual(SEEN, [])

    def test_a_dead_engine_is_a_503_the_app_can_fall_back_on(self):
        old = os.environ["KOKORO_URL"]
        os.environ["KOKORO_URL"] = "http://127.0.0.1:9"
        try:
            r = self.c.post("/api/speak", json={"text": "Hello"})
        finally:
            os.environ["KOKORO_URL"] = old
        self.assertEqual(r.status_code, 503)

    def test_the_voice_list_always_has_the_default(self):
        see._voices_cache.update(at=0.0, list=[])
        r = self.c.get("/api/speak/voices").json()
        self.assertEqual(r["default"], "af_nicole")
        ids = [v["id"] for v in r["voices"]]
        self.assertTrue(ids)
        self.assertTrue(all(i[0] in "ab" for i in ids))


if __name__ == "__main__":
    unittest.main()
