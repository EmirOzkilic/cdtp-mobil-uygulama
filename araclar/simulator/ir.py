"""IR ile istasyona yanaşma: LED ışınları, alıcılar, kod çözme ve sürüş.

Sürüş kodu robotun gerçek yerini KULLANMAZ. Yalnız gerçek robotta da olacak
bilgileri kullanır: alıcıların gördüğü kodlar, enkoder yolu, jiroskop dönüşü,
eğim ve şarj kartının CHG sinyali.

Işık değerleri TAHMİN: LTE-4208 ve TSOP38238 veri sayfalarından hesaplandı,
gerçek LED'le ölçülmedi. Geometri basılan kule ve kapakla aynı.
"""
from math import atan2, copysign, cos, degrees, hypot, pi, radians, sin

import numpy as np

from fizik import DT, aci, sinirla

# --- Nano yayını (istasyon_nano.ino ile aynı)
KOD = {"sol": 0x1E, "sag": 0x2D, "fener": 0x4B}
KANAL = ("sol", "sag", "fener")
NANO_PIN = {"sol": "D2", "sag": "D3", "fener": "D4"}
BIRIM = 600                      # [us]
TUR_S = 0.066                    # üç kodun bir turu

# --- ESP32 alıcı pinleri. Sol/sağ robotun kendi solu/sağı.
ALICI = ("arka", "sol", "sag", "on")
ALICI_PIN = {"arka": 27, "sol": 14, "sag": 4, "on": 34}
TAKILI = ("arka", "sol", "sag")  # elde 3 alıcı var; ön yuva boş

# --- Işık (tahmin)
LED_SIDDET = 6.0                 # [mW/sr], 68 ohm ile ~35 mA
LED_YARI = 10.0                  # yarı şiddet açısı [derece]
ESIK = 0.25                      # alıcının gördüğü en zayıf ışık [mW/m2]

# Montaj ekseni [mm]: aks z=-81, zemin z=-113,9. (kanal, y, z, yana açı, tüp boyu)
_LED = [("sol", 8, z, 8, 20) for z in (14.7, 21.7)] + [("sag", -8, z, -8, 20) for z in (14.7, 21.7)] \
     + [("fener", s * y, 17, s * a, 5) for s in (1, -1) for y, a in ((21, 15), (42, 45))]


def _ledler():
    yer, yon, tup, kanal = [], [], [], []
    e = radians(6)
    for k, y, z, a, boy in _LED:
        v = np.array([-cos(radians(a)) * cos(e), sin(radians(a)) * cos(e), sin(e)])
        agiz = np.array([83.11 - (28.1 - z) * 0.46632, y, z + 113.9])
        yer.append((agiz - v * boy) / 1000); yon.append(v); tup.append(boy / 1000); kanal.append(KANAL.index(k))
    return np.array(yer), np.array(yon), np.array(tup), np.array(kanal)


LED_YER, LED_YON, LED_TUP, LED_KANAL = _ledler()
# Gövde ekseninde (aks merkezli) alıcı yerleri ve baktıkları yön. Robotun önü -X, solu -Y.
_A = {"arka": ((.0566, 0, .1455), (1, 0)), "on": ((-.0566, 0, .1455), (-1, 0)),
      "sol": ((0, -.0816, .1455), (0, -1)), "sag": ((0, .0816, .1455), (0, 1))}


def isik(x, y, psi, th, alicilar=TAKILI, kayma=0.0):
    """Her alıcıya her koddan gelen ışık [mW/m2]; dizi (n, alıcı, kanal). kayma: ışın sapması [derece]."""
    x, y, psi = (np.atleast_1d(np.asarray(v, float)) for v in (x, y, psi))
    yon_led = LED_YON
    if kayma:
        c, s = cos(radians(kayma)), sin(radians(kayma))
        yon_led = LED_YON @ np.array([[c, s, 0], [-s, c, 0], [0, 0, 1]])
    cp, sp, ct, st = np.cos(psi), np.sin(psi), cos(th), sin(th)
    cikis = np.zeros((len(x), len(alicilar), 3))
    for i, ad in enumerate(alicilar):
        (ax, ay, az), (nx, ny) = _A[ad]
        bx, bz = ax * ct - az * st, ax * st + az * ct
        p = np.stack([x + bx * cp - ay * sp, y + bx * sp + ay * cp, np.full_like(x, 0.0325 + bz)], 1)
        d = p[:, None, :] - LED_YER[None]
        uz = np.linalg.norm(d, axis=2)
        acik = np.arccos(np.clip((d * yon_led[None]).sum(2) / uz, -1, 1))
        siddet = LED_SIDDET * 0.5 ** ((np.degrees(acik) / LED_YARI) ** 2)
        # Tüpün kestiği kısım: ışık diski 4,5 mm, ağız 5,3 mm
        q = LED_TUP[None] * np.tan(np.minimum(acik, 1.5)) * 1000
        siddet = siddet * np.clip(1 - (q - 0.4) / 4.5, 0, 1)
        # Alıcının yuvası yana 45 dereceden sonra kapanır, 56 derecede tamamen kapalı
        wx, wy = nx * cp - ny * sp, nx * sp + ny * cp
        ileri = -(d[:, :, 0] * wx[:, None] + d[:, :, 1] * wy[:, None])
        yan = np.degrees(np.arccos(np.clip(ileri / np.hypot(d[:, :, 0], d[:, :, 1]), -1, 1)))
        kazanc = np.clip((56 - yan) / 11, 0, 1) * np.cos(np.radians(np.minimum(yan, 90)))
        e = siddet * kazanc / uz ** 2
        for k in range(3):
            cikis[:, i, k] = e[:, LED_KANAL == k].sum(1)
    return cikis


# ---- çerçeve: Nano'nun yolladığı ve ESP32'nin çözeceği darbeler [us]
def cerceve(kod):
    """[ışık, boşluk, ışık, ...]"""
    d = [2 * BIRIM, BIRIM]
    for b in range(7, -1, -1):
        d += [BIRIM, 2 * BIRIM if kod >> b & 1 else BIRIM]
    return d + [BIRIM]


def coz(d):
    """Darbe dizisinden kanal adı; bozuksa None. TSOP darbeyi birkaç yüz us uzatıp kısaltabilir."""
    if len(d) != 19 or not 900 <= d[0] <= 1500:
        return None
    kod = 0
    for i in range(8):
        toplam = d[2 + 2 * i] + d[3 + 2 * i]      # ışık+boşluk: uzama birbirini götürür
        if not 900 <= toplam <= 2100:
            return None
        kod = kod << 1 | (toplam > 1500)
    if kod >> 4 ^ kod & 15 != 15:
        return None
    return next((k for k, v in KOD.items() if v == kod), None)


class Alicilar:
    """Gerçek dünya tarafı: robotun gerçek yerine göre hangi alıcı hangi kodu aldı."""

    def __init__(self, rng, guc=1.0, kayma=0.0):
        self.rng, self.guc, self.kayma = rng, guc, kayma
        self.acik = True                 # istasyondaki Nano çalışıyor mu
        self.kapali = set()              # kablosu çıkan alıcılar

    def oku(self, r):
        g = {}
        e = isik(r.x, r.y, r.psi, r.th, TAKILI, self.kayma)[0] * self.guc
        for i, ad in enumerate(TAKILI):
            g[ad] = set()
            if not self.acik or ad in self.kapali or r.elde:
                continue
            for k, kanal in enumerate(KANAL):
                if e[i, k] * self.rng.lognormal(0, 0.15) < ESIK or self.rng.random() < 0.02:
                    continue
                uz = self.rng.normal(60, 40)           # TSOP darbe uzatması
                d = [v + (uz if j % 2 == 0 else -uz) + self.rng.normal(0, 15) for j, v in enumerate(cerceve(KOD[kanal]))]
                ad_ = coz(d)
                if ad_:
                    g[ad].add(ad_)
        return g


class Yanasma:
    """Robotta çalışacak sürüş. Yerini parçacık süzgeciyle tahmin eder."""
    N = 1500
    HAZIR = 0.70                         # istasyonun önünde hizalanma uzaklığı [m]
    YANA = (0, 0, 0.01, -0.01, 0)        # denemelerde nişan alınan yan kaçıklık [m]; LED eğriyse işe yarar
    ADIM = {"ara": "İstasyonu arıyor", "git": "Öne geçiyor", "don": "Arkasını dönüyor",
            "yanas": "Geri geri yanaşıyor", "cekil": "Tutmadı, tekrar deniyor",
            "bitti": "Şarj oluyor", "yok": "İstasyon görünmüyor", "olmadi": "Yanaşamadı, durdu"}

    def __init__(self, robot, rng):
        self.r, self.rng = robot, rng
        self.adim_ad = None
        self.gor = {a: set() for a in TAKILI}
        self.tahmin = self.sapma = None

    @property
    def calisiyor(self):
        return self.r.gorev == "ir"

    def basla(self):
        r = self.r
        if not r.motor:
            return False
        r.gorev, r.mod, r.mesgul = "ir", "drive", True
        r.istek_hiz = r.istek_yaw = 0.0
        self.deneme = 1
        self._dagit()
        self._gec("ara")
        return True

    def _dagit(self):
        n, g = self.N, self.rng
        self.p = np.stack([g.uniform(-2.6, -0.15, n), g.uniform(-1.3, 1.3, n), g.uniform(-pi, pi, n),
                           g.normal(0, 0.8, n)])       # x, y, yön, LED parlaklığının katalogdan sapması (ln)
        self.w = np.full(n, 1 / n)
        self.donus = 0.0
        self.gorulen = 0
        self.son_yol, self.son_psi = self.r.mesafe, self.r.psi
        self._ozet()

    def _gec(self, ad):
        self.adim_ad, self.adim_t, self.adim_yol, self.durgun = ad, self.r.t, self.r.mesafe, 0.0

    def _ozet(self):
        x, y, a, _ = self.p
        w = self.w
        mx, my = (w * x).sum(), (w * y).sum()
        ma = atan2((w * np.sin(a)).sum(), (w * np.cos(a)).sum())
        fa = (a - ma + pi) % (2 * pi) - pi
        self.tahmin = (mx, my, ma)
        self.sapma = (float(np.sqrt((w * (x - mx) ** 2).sum())), float(np.sqrt((w * (y - my) ** 2).sum())),
                      float(np.sqrt((w * fa ** 2).sum())))

    def _yuru(self):
        """Enkoder ve jiroskopla tahmini kaydır."""
        r = self.r
        ds, da = r.mesafe - self.son_yol, aci(r.psi - self.son_psi)
        self.son_yol, self.son_psi = r.mesafe, r.psi
        self.donus += abs(da)
        n, g = self.N, self.rng
        a = self.p[2] + da * g.normal(1, 0.03, n) + g.normal(0, 0.002, n)
        ds = ds * g.normal(1, 0.05, n) + g.normal(0, 0.0007, n)
        self.p[0] -= ds * np.cos(a)
        self.p[1] -= ds * np.sin(a) + g.normal(0, 0.0004, n)
        self.p[2] = a

    def _tart(self):
        """Görülen kodlara uymayan tahminleri ele."""
        e = isik(*self.p[:3], self.r.egim) * np.exp(self.p[3])[:, None, None]
        p = np.clip(1 / (1 + (ESIK / np.maximum(e, 1e-9)) ** 2.5), 0.03, 0.97)
        var = np.array([[k in self.gor[a] for k in KANAL] for a in TAKILI])
        lg = np.where(var[None], np.log(p), np.log(1 - p)).sum((1, 2)) * 0.35
        w = self.w * np.exp(lg - lg.max())
        self.w = w / w.sum()
        if 1 / (self.w ** 2).sum() < self.N / 2:
            i = np.searchsorted(np.cumsum(self.w), (np.arange(self.N) + self.rng.random()) / self.N)
            self.p = self.p[:, np.minimum(i, self.N - 1)]
            s = self.sapma
            self.p += self.rng.normal(0, 1, self.p.shape) * np.array([[min(.02, .08 * s[0] + .0005)], [min(.02, .08 * s[1] + .0003)], [min(.05, .08 * s[2] + .001)], [.05]])
            # Uzak ve parlak ile yakın ve sönük aynı görünür: ikisini birlikte dene.
            f = self.rng.normal(0, 0.05, self.N)
            self.p[0] = 0.08 + (self.p[0] - 0.08) * np.exp(f)
            self.p[1] *= np.exp(f)
            self.p[3] = np.clip(self.p[3] + 2 * f, -2, 2)
            self.w = np.full(self.N, 1 / self.N)

    def olcum(self, gor):
        """Her Nano turunda bir kez (66 ms)."""
        self.gor = gor
        if not self.calisiyor:
            return
        self.gorulen += any(gor.values())
        self._yuru()
        self._tart()
        self._ozet()

    def adim(self, chg):
        """200 Hz. chg: şarj kartı 'şarj oluyor' diyor mu (GPIO13)."""
        r = self.r
        if not self.calisiyor:
            if self.adim_ad not in (None, "bitti", "yok", "olmadi"):
                self.adim_ad = None       # başka komut geldi, yanaşma iptal
            return
        if chg:
            self.chg_t = getattr(self, "chg_t", 0.0) + DT
            if self.chg_t > 0.3:
                r.motor_kapat()
                self._gec("bitti")
            return
        self.chg_t = 0.0
        x, y, a = self.tahmin
        sx, sy, sa = self.sapma
        sure = r.t - self.adim_t
        hiz = yaw = 0.0
        if self.adim_ad == "ara":
            yaw = 0.5
            if self.gorulen > 8 and (self.donus > 2 * pi or self.donus > 2.5 and max(sx, sy) < 0.12 and sa < radians(8)):
                self._gec("git")
            elif self.donus > 4 * pi:
                return self._birak("yok" if self.gorulen < 5 else "olmadi")
        elif self.adim_ad == "git":
            dx, dy = -self.HAZIR - x, -y
            uz = hypot(dx, dy)
            if (x < -0.42 and abs(y) < 0.25 * (-x - 0.30)) or uz < 0.05:
                self._gec("don")
            else:
                b = aci(atan2(dy, dx) - a)              # 0: hedef arkada
                geri = abs(b) < pi / 2
                e = b if geri else aci(b + pi)
                yaw = sinirla(2.0 * e, 0.5)
                if abs(e) < radians(20):
                    hiz = (-1 if geri else 1) * min(0.10, 0.03 + 0.5 * uz)
        elif self.adim_ad == "don":
            yaw = sinirla(2.0 * -a, 0.5)
            if abs(a) < radians(8):
                self._gec("yanas")
        elif self.adim_ad == "yanas":
            hiz = -0.07 if x < -0.30 else -0.05
            # Son 15 cm'de ortadaki kodlar görünmez: yön düz tutulur, kalanını teker yuvası toplar.
            yaw = sinirla(3.0 * aci(-sinirla((4.0 if x < -0.15 else 1.5) * (y - self.YANA[self.deneme - 1]), 0.35) - a), 0.4)
            self.durgun = self.durgun + DT if abs(r.hiz) < 0.012 and sure > 3 else 0.0
            if self.durgun > 0.8:
                # Dayandı ama şarj başlamadı: saniyede ~1,5 derece ile sağa sola kıpırda.
                yaw = 0.026 if (self.durgun + 1.2) % 8 < 4 else -0.026
            # Yuvanın ağzında takıldıysa bekleme: itmeye devam ederse geriye yaslanıp düşebilir.
            yuvada = x > -0.045
            if self.durgun > (11 if yuvada else 1.5) or sure > 60 or r.egim < -radians(13 if yuvada else 8):
                if self.deneme >= len(self.YANA):
                    return self._birak("olmadi")
                self.deneme += 1
                self._gec("cekil")
        elif self.adim_ad == "cekil":
            hiz = 0.07 if sure > 1 else 0.0        # önce dengesini toplasın
            if r.mesafe - self.adim_yol > 0.45 or sure > 14:
                self.p += self.rng.normal(0, 1, self.p.shape) * np.array([[.04], [.03], [.06], [.1]])
                self._gec("git")
        r.istek_hiz, r.istek_yaw = hiz, yaw

    def _birak(self, neden):
        self.r.dur()
        self._gec(neden)
