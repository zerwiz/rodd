import http.server, json, sys, os
os.chdir(sys.argv[1])
class H(http.server.SimpleHTTPRequestHandler):
    def do_GET(self):
        if self.path.startswith('/api/config'):
            b = json.dumps({"s2sUrl": "wss://rodd.invalid/v1/realtime", "rtc": True, "iceServers": [], "auth": False}).encode()
            self.send_response(200); self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b); return
        if self.path.startswith('/api/') or self.path.startswith('/toolbox'):
            self.send_response(404); self.end_headers(); return
        return super().do_GET()
http.server.ThreadingHTTPServer(('0.0.0.0', 18931), H).serve_forever()
