"""python3 -m unittest test_fizik.py"""
import unittest
from math import degrees
from fizik import Robot


def kos(r, sure):
    for _ in range(int(sure / 0.005)):
        r.adim()
    return r


class Fizik(unittest.TestCase):
    def test_30_saniye_dengede_durur(self):
        r = kos(Robot(1), 30)
        self.assertTrue(r.motor)
        self.assertLess(abs(degrees(r.th)), 3)
        self.assertLess(abs(r.x + 1.3), 0.1)

    def test_yarim_metre_ilerler(self):
        r = kos(Robot(1), 2); x = r.x; r.ilerle(0.5); kos(r, 14)
        self.assertAlmostEqual(x - r.x, 0.5, delta=0.06)

    def test_sola_90_doner(self):
        r = kos(Robot(1), 2); r.don(90); kos(r, 8)
        self.assertAlmostEqual(degrees(r.psi), 90, delta=2)

    def test_istasyona_yaslanip_sarj_olur(self):
        for tohum in range(5):
            r = Robot(tohum); r.yerlestir("yaklasma"); kos(r, 1); r.sarja_gir(); kos(r, 20)
            self.assertTrue(r.sarj, f"tohum {tohum}: x={r.x*1000:.1f} mm y={r.y*1000:.1f} egim={degrees(r.th):.1f} hata={r.hata}")
            self.assertFalse(r.motor)
            self.assertAlmostEqual(degrees(r.th), -5, delta=0.7)

    def test_sarjdan_kendi_cikar(self):
        for tohum in range(5):
            r = Robot(tohum); r.yerlestir("istasyon"); kos(r, 2)
            self.assertTrue(r.sarj)
            r.sarjdan_cik(); kos(r, 14)
            self.assertTrue(r.motor, r.hata)
            self.assertFalse(r.sarj)
            self.assertLess(r.x, -0.25)

    def test_cok_itilince_duser_ve_motor_kesilir(self):
        r = kos(Robot(1), 1); r.it(25); kos(r, 3)
        self.assertEqual(r.hata, "fall angle")
        self.assertGreater(degrees(r.th), 70)

    def test_elle_cekince_sarj_kesilir(self):
        r = Robot(1); r.yerlestir("istasyon"); kos(r, 2); r.cek(); kos(r, 0.1)
        self.assertFalse(r.sarj)


if __name__ == "__main__":
    unittest.main()
