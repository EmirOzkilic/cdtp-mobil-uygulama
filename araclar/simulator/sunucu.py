"""DENGE 3D simülatörü: robot, istasyon, sanal telefon kamerası.

    python3 araclar/simulator/sunucu.py          # tarayıcıda http://127.0.0.1:8090

Uygulamaya iki şey verir:
  GET /api/state   robotun kendi yanıtıyla aynı alanlar (RobotWeb.cpp, makeState())
  GET /kamera.jpg  sanal telefon kamerasının son karesi (sayfa açıkken yenilenir)
Kontrol için: GET /sim/durum gerçek konumu, GET /sim/olcum kameradan ölçüleni verir.

Gereken: Python 3.10+, opencv-python. Varsayılan olarak yalnız bu bilgisayardan
erişilir; aynı ağdaki gerçek telefon için --ag ekle.
"""
import argparse
import json
import random
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from math import cos, degrees, hypot, radians, sin
from pathlib import Path
from urllib.parse import parse_qs, urlparse

import cv2
import numpy as np

import ir
from batarya import BOLME, CHG_PIN, GERILIM_PIN, Batarya
from fizik import DT, Robot

KOK = Path(__file__).resolve().parent
KARE_SINIRI = 8 * 1024 * 1024

# Marker'lar: DICT_4X4_50, metre. Robot ve istasyon, basılacak PDF'lerle aynı.
# Kutunun numarası, boyutu ve yeri VARSAYIM; ekip karar verince değiştir.
ROBOT_ID, ISTASYON_ID, KUTU_ID = 1, 2, 3
MARKER = {
    "robot": {"id": ROBOT_ID, "kenar": 0.057, "yukseklik": 0.1846, "ileri": -0.024},
    "istasyon": {"id": ISTASYON_ID, "kenar": 0.050, "yukseklik": 0.142, "x": 0.1165},
    "kutu": {"id": KUTU_ID, "kenar": 0.036},
}
SOZLUK = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50)
_ayar = cv2.aruco.DetectorParameters()
_ayar.cornerRefinementMethod = cv2.aruco.CORNER_REFINE_SUBPIX
BULUCU = cv2.aruco.ArucoDetector(SOZLUK, _ayar)


class Sim:
    def __init__(self):
        self.kilit = threading.RLock()
        self.robot = Robot()
        self.baslangic = time.monotonic()
        self.kutu = "robotta"
        self.kutu_yer = None
        self.ariza = {"wifi": False, "kayip": False, "kesik": False, "nano": False, "arka": False}
        self.sarj_alani = False
        self.kare, self.kare_bilgi = None, {}
        self.olcum = {"var": False}
        self.rng = np.random.default_rng()
        self.alicilar = ir.Alicilar(self.rng)
        self.yanasma = ir.Yanasma(self.robot, self.rng)
        self.batarya = Batarya()
        self.ir_t = 0.0
        self.donus_denendi = False

    def adim(self):
        r, b = self.robot, self.batarya
        r.adim()
        b.adim(DT, r.sarj, r.motor)
        self.ir_t += DT
        if self.ir_t >= ir.TUR_S:
            self.ir_t -= ir.TUR_S
            self.alicilar.acik = not self.ariza["nano"]
            self.alicilar.kapali = {"arka"} if self.ariza["arka"] else set()
            self.yanasma.olcum(self.alicilar.oku(r))
        self.yanasma.adim(b.chg_volt() < 1)
        # Batarya düşükse, elde iş yokken kendiliğinden bir kez istasyona döner.
        if not b.don:
            self.donus_denendi = False
        elif not self.donus_denendi and r.motor and not r.mesgul and r.gorev is None:
            self.donus_denendi = self.yanasma.basla()

    def dongu(self):
        son = time.monotonic()
        while True:
            time.sleep(0.005)
            simdi = time.monotonic()
            with self.kilit:
                son = max(son, simdi - 0.25)      # bilgisayar uyuyunca birikmesin
                while son + DT <= simdi:
                    self.adim()
                    son += DT
                if self.kutu == "robotta" and abs(self.robot.th) > radians(25):
                    self.kutu_dusur()

    def kutu_dusur(self):
        r = self.robot
        self.kutu = "yerde"
        # Robotun önüne-yanına düşer.
        self.kutu_yer = [r.x - 0.16 * cos(r.psi) - 0.08 * sin(r.psi), r.y - 0.16 * sin(r.psi) + 0.08 * cos(r.psi)]

    def komut(self, ad, deger):
        r = self.robot
        with self.kilit:
            if ad == "yer" and deger in ("saha", "yaklasma", "istasyon", "rastgele"):
                r.yerlestir("saha" if deger == "rastgele" else deger)
                if deger == "rastgele":
                    r.x = -random.uniform(0.6, 1.5)
                    r.y = random.uniform(-0.5, 0.5) * min(1.0, -r.x)
                    r.psi = random.uniform(-3.1, 3.1)
                    r._kontrol_sifirla()
                self.kutu = "robotta"
                self.yanasma.adim_ad = None
            elif ad == "batarya":
                self.batarya.dolu = max(0.0, min(100.0, float(deger)))
                self.batarya.volt = None
            elif ad == "ilerle": r.ilerle(max(-1.5, min(1.5, float(deger))))
            elif ad == "don": r.don(max(-180.0, min(180.0, float(deger))))
            elif ad == "dur": r.dur()
            elif ad == "motor": r.motor_ac() if deger else r.motor_kapat()
            elif ad == "it": r.it(max(-40.0, min(40.0, float(deger))))
            elif ad == "cek": r.cek()
            elif ad == "sarja_gir": self.yanasma.basla()
            elif ad == "sarjdan_cik": r.sarjdan_cik()
            elif ad == "kutu" and deger in ("robotta", "yerde"):
                if deger == "yerde": self.kutu_dusur()
                else: self.kutu = deger
            elif ad == "ariza" and deger in self.ariza: self.ariza[deger] = not self.ariza[deger]
            elif ad == "sarj_alani": self.sarj_alani = bool(deger)
            else: return False
            return True

    def durum(self):
        """Gerçek durum; uygulamanın ölçümünü bununla karşılaştır."""
        with self.kilit:
            r = self.robot
            return {
                "t": round(r.t, 3), "x": r.x, "y": r.y, "psi": degrees(r.psi), "egim": degrees(r.th),
                "yukseklik": r.yukseklik(), "teker": r.teker, "motor": r.motor, "sarj": r.sarj,
                "hata": r.hata, "mod": r.mod, "gorev": r.gorev, "duty": r.duty if r.motor else 0.0,
                "elde": r.elde, "kutu": self.kutu, "kutuYer": self.kutu_yer,
                "ariza": dict(self.ariza), "sarjAlani": self.sarj_alani,
                "ir": self.ir_durum(), "batarya": self.batarya_durum(),
            }

    def ir_durum(self):
        y = self.yanasma
        o = {"alici": {a: sorted(y.gor[a]) if a in y.gor else None for a in ir.ALICI},
             "adim": y.adim_ad, "adimAd": ir.Yanasma.ADIM.get(y.adim_ad), "tahmin": None}
        if y.calisiyor:
            t, s = y.tahmin, y.sapma
            o["deneme"] = y.deneme
            o["tahmin"] = {"x": float(t[0]), "y": float(t[1]), "psi": degrees(t[2]), "sapma": hypot(s[0], s[1])}
        return o

    def batarya_durum(self):
        b = self.batarya
        return {"volt": b.volt, "yuzde": b.yuzde, "don": b.don, "gpio35": b.pin_volt(), "gpio13": b.chg_volt()}

    def state(self, log):
        with self.kilit:
            r = self.robot
            s = {
                "armed": r.motor, "calibrated": True, "calibrating": False, "busy": r.mesgul,
                "pitch": round(degrees(r.egim), 5), "pitchRef": round(degrees(r.egim_ref), 5),
                "distance": round(r.mesafe, 5), "speed": round(r.hiz, 5),
                "yaw": round(degrees(r.psi), 5), "yawRate": round(r.yaw_hiz, 5),
                "requestedSpeed": round(r.hiz_ref, 5), "requestedYawRate": round(r.yaw_ref, 5),
                "leftDuty": round(r.duty, 5), "rightDuty": round(r.duty, 5),
                "timeMs": int(r.t * 1000), "mode": r.mod, "fault": r.hata, "logVersion": 1,
            }
            if self.sarj_alani:
                b = self.batarya
                s["charging"] = b.chg_volt() < 1
                s["batteryVoltage"] = b.volt and round(b.volt, 2)
                s["batteryPercent"] = b.yuzde and round(b.yuzde)
            kesik = self.ariza["kesik"]
        if log != "1" or kesik:
            s["log"] = "simulator hazir\n" * 40
        govde = json.dumps(s, separators=(",", ":"))
        return govde[:-200] if kesik else govde

    def kare_isle(self, jpg, fov, yukari=""):
        zaman = int(time.monotonic() * 1000)
        im = cv2.imdecode(np.frombuffer(jpg, np.uint8), cv2.IMREAD_GRAYSCALE)
        if im is None:
            raise ValueError("resim okunamadı")
        o = olc(im, fov)
        with self.kilit:
            self.kare, self.olcum = jpg, o
            # Telefon uygulaması için: sanal lens ve yerçekimi sensörü.
            self.kare_bilgi = {"X-Fov": str(fov), "X-Yukari": yukari, "X-Zaman": str(zaman)}
        return o


def olc(gri, fov):
    """Marker'ları bulur; robotun yerini istasyona göre ölçer. fov: yatay görüş açısı [derece]."""
    h, w = gri.shape
    f = w / 2 / np.tan(radians(fov) / 2)
    K = np.array([[f, 0, w / 2], [0, f, h / 2], [0, 0, 1.0]])
    kose, no, _ = BULUCU.detectMarkers(gri)
    bul = {} if no is None else {int(i): k.reshape(4, 2) for i, k in zip(no.ravel(), kose)}
    o = {"var": True, "zaman": time.time(), "boy": [w, h], "konum": None,
         "marker": {str(i): {"kose": k.tolist(), "px": float(min(hypot(*(k[j] - k[j - 1])) for j in range(4)))}
                    for i, k in bul.items()}}
    if ISTASYON_ID not in bul or ROBOT_ID not in bul:
        return o
    a = MARKER["istasyon"]["kenar"] / 2
    # İstasyon marker'ının alt kenarı istasyonun arkasına (+X) bakar.
    nesne = np.array([[-a, -a, 0], [-a, a, 0], [a, a, 0], [a, -a, 0]])
    n, rv, tv, _ = cv2.solvePnPGeneric(nesne, bul[ISTASYON_ID].astype(np.float64), K, None, flags=cv2.SOLVEPNP_IPPE)
    fark = MARKER["robot"]["yukseklik"] - MARKER["istasyon"]["yukseklik"]
    b = MARKER["robot"]["kenar"]
    aday = []
    for r, t in zip(rv, tv):
        R = cv2.Rodrigues(r)[0]
        goz = (-R.T @ t).ravel()
        if goz[2] <= 0:
            continue
        isin = np.c_[(bul[ROBOT_ID] - [w / 2, h / 2]) / f, np.ones(4)] @ R
        if (isin[:, 2] >= 0).any():
            continue
        p = goz + isin * ((fark - goz[2]) / isin[:, 2])[:, None]
        kenar = [hypot(*(p[j] - p[j - 1])[:2]) for j in range(4)]
        # İki çözümden robot marker'ını doğru boyda gösteren seçilir.
        aday.append((sum(abs(k - b) for k in kenar), p))
    if aday:
        p = min(aday, key=lambda q: q[0])[1]
        orta = p.mean(0)
        on = (p[2] + p[3] - p[0] - p[1])[:2]        # alt kenar = robotun önü
        on /= hypot(*on)
        x = orta[0] + MARKER["istasyon"]["x"] - on[0] * MARKER["robot"]["ileri"]
        y = orta[1] - on[1] * MARKER["robot"]["ileri"]
        o["konum"] = {"x": float(x), "y": float(y), "psi": float(np.degrees(np.arctan2(-on[1], -on[0])))}
    return o


SIM = Sim()
TIP = {".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".stl": "model/stl"}


class Istek(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def yolla(self, govde, tip="application/json", kod=200, ek=None):
        if isinstance(govde, (dict, list)):
            govde = json.dumps(govde)
        if isinstance(govde, str):
            govde = govde.encode()
        self.send_response(kod)
        self.send_header("Content-Type", tip)
        self.send_header("Content-Length", str(len(govde)))
        self.send_header("Cache-Control", "no-store")
        for ad, deger in (ek or {}).items():
            self.send_header(ad, deger)
        self.end_headers()
        self.wfile.write(govde)

    def do_GET(self):
        u = urlparse(self.path)
        yol = u.path
        if yol == "/api/state":
            if SIM.ariza["wifi"]:
                self.close_connection = True     # robot cevap vermiyor
                return
            if SIM.ariza["kayip"] and random.random() < 0.3:
                # Sessizce kapatınca istemci kendiliğinden yeniden dener ve kayıp azalır.
                return self.yolla({"hata": "paket kaybı"}, kod=503)
            self.yolla(SIM.state(parse_qs(u.query).get("log", [""])[0]))
        elif yol == "/sim/durum": self.yolla(SIM.durum())
        elif yol == "/sim/olcum": self.yolla(SIM.olcum)
        elif yol == "/sim/ayar": self.yolla(MARKER)
        elif yol == "/sim/pinler":
            self.yolla({"alici": ir.ALICI_PIN, "takili": ir.TAKILI, "nano": ir.NANO_PIN, "bolme": BOLME,
                        "gerilim": GERILIM_PIN, "chg": CHG_PIN})
        elif yol == "/kamera.jpg":
            with SIM.kilit:
                kare, bilgi = SIM.kare, SIM.kare_bilgi
            if kare: self.yolla(kare, "image/jpeg", ek=bilgi)
            else: self.yolla({"hata": "simülatör sayfası açık değil"}, kod=503)
        elif yol.startswith("/marker/"):
            no = yol[8:].removesuffix(".png")
            if not (no.isdigit() and int(no) < 50):
                return self.yolla({"hata": "yok"}, kod=404)
            m = cv2.aruco.generateImageMarker(SOZLUK, int(no), 384, borderBits=1)
            self.yolla(cv2.imencode(".png", m)[1].tobytes(), "image/png")
        else:
            d = {"/": KOK / "sayfa/index.html", "/sahne.js": KOK / "sayfa/sahne.js",
                 "/baglanti": KOK / "sayfa/baglanti.html"}.get(yol)
            if yol.startswith("/model/"):
                d = KOK / "model" / Path(yol).name
            if d and d.is_file(): self.yolla(d.read_bytes(), TIP.get(d.suffix, "application/octet-stream"))
            else: self.yolla({"hata": "yok"}, kod=404)

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        if not 0 < n <= KARE_SINIRI:
            self.close_connection = True
            return self.yolla({"hata": "boyut"}, kod=413)
        govde = self.rfile.read(n)
        u = urlparse(self.path)
        try:
            if u.path == "/sim/komut":
                k = json.loads(govde)
                if SIM.komut(k["ad"], k.get("deger")):
                    return self.yolla(SIM.durum())
            elif u.path == "/sim/kare":
                q = parse_qs(u.query)
                fov = float(q["fov"][0])
                if "yukari" not in q:       # eski sürümü açık kalmış sekme
                    raise ValueError("sayfayı yenile")
                yukari = [float(v) for v in q["yukari"][0].split(",")]
                if len(yukari) != 3:
                    raise ValueError("yukari 3 sayı olmalı")
                return self.yolla(SIM.kare_isle(govde, max(20.0, min(120.0, fov)), ",".join(f"{v:.6f}" for v in yukari)))
        except (ValueError, KeyError, TypeError) as e:
            return self.yolla({"hata": str(e)}, kod=400)
        self.yolla({"hata": "bilinmeyen istek"}, kod=400)

    def log_message(self, *a):
        pass


if __name__ == "__main__":
    p = argparse.ArgumentParser(description="DENGE 3D simülatörü")
    p.add_argument("--port", type=int, default=8090)
    p.add_argument("--ag", action="store_true", help="aynı ağdaki telefonlar da bağlanabilsin")
    a = p.parse_args()
    threading.Thread(target=SIM.dongu, daemon=True).start()
    print(f"Simülatör: http://127.0.0.1:{a.port}", flush=True)
    try:
        ThreadingHTTPServer(("0.0.0.0" if a.ag else "127.0.0.1", a.port), Istek).serve_forever()
    except KeyboardInterrupt:
        pass
