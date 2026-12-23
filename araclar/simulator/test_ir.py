"""python3 -m unittest test_ir.py   (yaklaşık yarım dakika)"""
import re
import unittest
from collections import Counter
from concurrent.futures import ProcessPoolExecutor
from math import cos, degrees, pi, radians
from pathlib import Path

import numpy as np

import ir
from batarya import BOLME, Batarya
from fizik import DT, Robot


def yanas(tohum, guc=1.0, kayma=0.0, nano=True, sure=260):
    g = np.random.default_rng(tohum)
    r = Robot(tohum)
    r.x = -g.uniform(.5, 1.6); r.y = g.uniform(-.5, .5) * min(1, -r.x); r.psi = g.uniform(-pi, pi)
    r._kontrol_sifirla()
    a, y = ir.Alicilar(g, guc, kayma), ir.Yanasma(r, g)
    a.acik = nano
    for _ in range(200): r.adim()
    y.basla(); n = 0
    while r.t < sure and y.calisiyor and r.hata == "none":
        r.adim(); n += 1
        if n % 13 == 0: y.olcum(a.oku(r))
        y.adim(r.sarj)
    return y.adim_ad if r.hata == "none" else "dustu"


def _bir(a):
    return yanas(*a)


class Kod(unittest.TestCase):
    def test_nano_koduyla_ayni(self):
        ino = Path(__file__).with_name("istasyon_nano") / "istasyon_nano.ino"
        m = ino.read_text()
        for ad in ir.KANAL:
            self.assertEqual(int(re.search(rf"KOD_{ad.upper()}\s*=\s*(0x\w+)", m)[1], 16), ir.KOD[ad])
            self.assertEqual("D" + re.search(rf"PIN_{ad.upper()}\s*=\s*(\d+)", m)[1], ir.NANO_PIN[ad])
        self.assertEqual(int(re.search(r"BIRIM_US = (\d+)", m)[1]), ir.BIRIM)

    def test_uzamis_darbe_cozulur_bozuk_elenir(self):
        for ad, k in ir.KOD.items():
            d = ir.cerceve(k)
            for uz in (-150, 0, 200):
                self.assertEqual(ir.coz([v + (uz if i % 2 == 0 else -uz) for i, v in enumerate(d)]), ad)
            bozuk = list(d); bozuk[3] = 1200 if bozuk[3] == 600 else 600
            self.assertIsNone(ir.coz(bozuk))
        self.assertIsNone(ir.coz([600] * 7))


class Isik(unittest.TestCase):
    def gor(self, x, y, psi=0):
        e = ir.isik(x, y, radians(psi), 0)[0]
        return {a: {k for j, k in enumerate(ir.KANAL) if e[i, j] > ir.ESIK} for i, a in enumerate(ir.TAKILI)}

    def test_ortada_iki_kod_yanda_tek_kod(self):
        self.assertEqual(self.gor(-.5, 0)["arka"], {"sol", "sag", "fener"})
        self.assertNotIn("sag", self.gor(-.5, .12)["arka"])
        self.assertIn("sol", self.gor(-.5, .12)["arka"])
        self.assertNotIn("sol", self.gor(-.5, -.12)["arka"])

    def test_dogru_alici_gorur(self):
        # Robot sola (saat yönü tersi) 90 derece dönünce arkası -Y'ye, solu istasyona bakar.
        w = {"arka": (1, 0), "sol": (0, -1), "sag": (0, 1)}
        for psi in (0, 90, -90):
            c, s = round(cos(radians(psi))), round(np.sin(radians(psi)))
            bakan = [a for a, (nx, ny) in w.items() if nx * c - ny * s == 1]
            g = self.gor(-.6, 0, psi)
            self.assertEqual([a for a in g if g[a]], bakan)


class Yanasma(unittest.TestCase):
    def test_rastgele_yerlerden(self):
        isler = [(s, 1.0) for s in range(24)] + [(s, .4) for s in range(24, 36)] + [(s, 2.5) for s in range(36, 48)] \
              + [(s, 1.0, 2.0) for s in range(48, 60)]
        with ProcessPoolExecutor(6) as p:
            son = list(p.map(_bir, isler))
        for ad, a, b, en_az in (("katalog", 0, 24, 23), ("sönük", 24, 36, 10), ("parlak", 36, 48, 10), ("LED 2 derece eğri", 48, 60, 9)):
            print(ad, dict(Counter(son[a:b])))
            self.assertGreaterEqual(son[a:b].count("bitti"), en_az, ad)

    def test_nano_kapaliysa_vazgecer(self):
        self.assertEqual(yanas(3, nano=False, sure=60), "yok")

    def test_baska_komut_iptal_eder(self):
        g = np.random.default_rng(1); r = Robot(1); y = ir.Yanasma(r, g)
        r.adim(); y.basla(); self.assertTrue(y.calisiyor)
        r.dur(); y.adim(False)
        self.assertFalse(y.calisiyor); self.assertIsNone(y.adim_ad)


class BataryaT(unittest.TestCase):
    def kos(self, b, sn, sarj=False):
        for _ in range(int(sn / DT)): b.adim(DT, sarj, False)

    def test_pin_gerilimi(self):
        self.assertAlmostEqual(Batarya(100).pin_volt(), 12.6 / 4.4, 3)

    def test_yuzde_20_altinda_8_saniye_sonra_doner(self):
        b = Batarya(18); self.kos(b, 7); self.assertFalse(b.don)
        self.kos(b, 2); self.assertTrue(b.don)

    def test_sarj_sinyali_ve_dolunca_bayrak_iner(self):
        b = Batarya(18); self.kos(b, 10); self.assertEqual(b.chg_volt(), 3.3)
        self.kos(b, 1, True); self.assertEqual(b.chg_volt(), 0.0); self.assertTrue(b.don)
        self.kos(b, 260, True); self.assertFalse(b.don)

    def test_batarya_yoksa_don_demez(self):
        b = Batarya(50); b.takili = False; self.kos(b, 20)
        self.assertFalse(b.don); self.assertIsNone(b.yuzde)


if __name__ == "__main__":
    unittest.main()
