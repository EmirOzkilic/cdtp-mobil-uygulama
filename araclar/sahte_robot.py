"""DENGE robotunun /api/state ucunu taklit eden küçük sunucu.

Robot olmadan uygulamanın "Gerçek robot · Wi-Fi" kaynağını denemek içindir.
Yanıt biçimi robotun kendi kodundakiyle aynıdır
(DENGE_ROBOTU/yazilim/robot_esp32/RobotWeb.cpp, makeState()).

Kullanım (emülatörle):
    python3 araclar/sahte_robot.py
    adb reverse tcp:8080 tcp:8080
    Uygulamada adres: 127.0.0.1:8080

Yalnız bu bilgisayardan erişilir (127.0.0.1). Ctrl+C ile durur.
"""
import argparse
import json
import math
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

START = time.time()
LOG_VERSION = 7


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if not self.path.startswith("/api/state"):
            self.send_error(404)
            return
        t = time.time() - START
        state = {
            "armed": True, "calibrated": True, "calibrating": False, "busy": False,
            "pitch": round(0.8 * math.sin(t), 3), "pitchRef": -1.4, "distance": 0.0,
            "speed": 0.01, "yaw": 2.0, "yawRate": 0.02, "timeMs": int(t * 1000),
            "mode": "hold", "fault": "none", "logVersion": LOG_VERSION, "api": {"version": 1},
        }
        # Robot gibi: istemci son konsol sürümünü bilmiyorsa konsol metnini de gönder.
        if f"log={LOG_VERSION}" not in self.path:
            state["log"] = "sahte robot hazir\n"
        body = json.dumps(state).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        print(self.path, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--port", type=int, default=8080)
    port = parser.parse_args().port
    print(f"Sahte robot: http://127.0.0.1:{port}/api/state", flush=True)
    HTTPServer(("127.0.0.1", port), Handler).serve_forever()
