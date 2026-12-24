"""python3 -m unittest test_sunucu.py"""
import json
import threading
import unittest
import urllib.error
import urllib.request
from http.client import HTTPException
from http.server import ThreadingHTTPServer

import sunucu


def uygulama_gibi_oku(metin):
    """DengeState.parseJson ile aynı kural: bozuksa log'dan önceki kısım kullanılır."""
    try:
        return json.loads(metin)
    except ValueError:
        return json.loads(metin[:metin.index(',"log":')] + "}")


class Sunucu(unittest.TestCase):
    def setUp(self):
        sunucu.SIM = sunucu.Sim()
        self.s = ThreadingHTTPServer(("127.0.0.1", 0), sunucu.Istek)
        threading.Thread(target=self.s.serve_forever, daemon=True).start()
        self.b = f"http://127.0.0.1:{self.s.server_port}"

    def tearDown(self):
        self.s.shutdown()
        self.s.server_close()

    def al(self, yol):
        return urllib.request.urlopen(self.b + yol, timeout=2).read().decode()

    def komut(self, ad, deger=None):
        return json.loads(urllib.request.urlopen(self.b + "/sim/komut", json.dumps({"ad": ad, "deger": deger}).encode(), 2).read())

    def test_uygulamanin_istedigi_alanlar(self):
        s = json.loads(self.al("/api/state?log=-1"))
        for ad in ("armed", "pitch", "fault", "timeMs", "speed", "yawRate", "busy", "mode", "logVersion", "log"):
            self.assertIn(ad, s)
        self.assertNotIn("charging", s)         # gerçek robotta yok
        self.assertNotIn("log", json.loads(self.al("/api/state?log=1")))

    def test_kamera_goruntusu_lens_ve_yonle_gelir(self):
        jpg = sunucu.cv2.imencode(".jpg", sunucu.np.full((90, 160), 128, "uint8"))[1].tobytes()
        with self.assertRaises(urllib.error.HTTPError) as h:     # eski sekme: yön bilgisi yok
            urllib.request.urlopen(self.b + "/sim/kare?fov=65", jpg, 2)
        self.assertEqual(h.exception.code, 400)
        urllib.request.urlopen(self.b + "/sim/kare?fov=65&yukari=0,-0.8,-0.6", jpg, 2).read()
        y = urllib.request.urlopen(self.b + "/kamera.jpg", timeout=2)
        self.assertEqual(y.read(), jpg)
        self.assertEqual(float(y.headers["X-Fov"]), 65)
        self.assertEqual([float(v) for v in y.headers["X-Yukari"].split(",")], [0, -0.8, -0.6])
        self.assertGreater(int(y.headers["X-Zaman"]), 0)

    def test_yarida_kesik_yanit_onarilir(self):
        self.komut("ariza", "kesik")
        ham = self.al("/api/state?log=1")
        self.assertRaises(ValueError, json.loads, ham)
        self.assertEqual(uygulama_gibi_oku(ham)["fault"], "none")

    def test_wifi_kesilince_yanit_yok_sonra_doner(self):
        self.komut("ariza", "wifi")
        self.assertRaises((urllib.error.URLError, HTTPException, OSError), self.al, "/api/state")
        self.komut("ariza", "wifi")
        self.assertIn("pitch", self.al("/api/state"))

    def test_paket_kaybi_yuzde_otuz(self):
        self.komut("ariza", "kayip")
        kayip = 0
        for _ in range(400):
            try: self.al("/api/state?log=1")
            except urllib.error.HTTPError as e: kayip += e.code == 503
        self.assertAlmostEqual(kayip / 400, 0.3, delta=0.1)

    def test_sarj_alani_istenince_gelir(self):
        self.komut("sarj_alani", True)
        self.assertIs(json.loads(self.al("/api/state"))["charging"], False)

    def test_batarya_dusunce_ir_ile_kendi_doner(self):
        sim = sunucu.SIM
        sim.rng = sim.yanasma.rng = sim.alicilar.rng = sunucu.np.random.default_rng(4)
        sim.robot.rng.seed(4)
        self.komut("sarj_alani", True); self.komut("batarya", 18)
        for _ in range(200 * 7): sim.adim()
        self.assertIsNone(sim.robot.gorev)
        for _ in range(200 * 180):
            sim.adim()
            if sim.robot.sarj and not sim.robot.motor: break
        s = json.loads(self.al("/api/state"))
        self.assertIs(s["charging"], True)
        self.assertGreater(s["batteryPercent"], 5)

    def test_nano_kapaliyken_istasyon_bulunmaz(self):
        sim = sunucu.SIM
        self.komut("ariza", "nano"); self.komut("sarja_gir")
        for _ in range(200 * 45): sim.adim()
        self.assertEqual(self.komut("dur")["ir"]["adim"], "yok")

    def test_pin_sayfasi(self):
        self.assertIn("Pin bağlantıları", self.al("/baglanti"))
        p = json.loads(self.al("/sim/pinler"))
        pinler = list(p["alici"].values()) + [p["gerilim"], p["chg"]]
        self.assertEqual(len(set(pinler)), len(pinler))      # aynı pin iki işe verilmemiş

    def test_kutu_duser_ve_geri_konur(self):
        self.assertEqual(self.komut("kutu", "yerde")["kutu"], "yerde")
        self.assertEqual(self.komut("kutu", "robotta")["kutu"], "robotta")


if __name__ == "__main__":
    unittest.main()
