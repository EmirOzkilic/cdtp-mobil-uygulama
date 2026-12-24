"""DENGE robotunun istasyonla birlikte hareket modeli (SI birimleri).

Kontrol döngüsü ve sınırlar robotun yazılımından (RobotControl.cpp, RobotConfig.h)
aktarıldı. Ağırlık, denge noktası ve motor tepkisi TAHMİN; robot tartılınca
aşağıdaki değerleri değiştir.

Eksenler: istasyona park etmiş robotun aksı (0, 0). +X istasyona doğru (robotun
arkası), robotun önü psi=0 iken -X'e bakar. theta pozitif: öne eğilme.
"""
import random
from math import copysign, cos, exp, pi, radians, sin, sqrt

# --- Tahminler (ölçülünce değiştir)
GOVDE_KG = 0.964
DENGE_YUKSEKLIGI = 0.0336   # akstan [m]
GOVDE_ATALET = 1.389e-3
TEKER_KG = 0.14             # iki teker
MOTOR_TEPKI = 1.6           # 1: katalog. Kayıtlarda motor düşük hızda daha hızlı tepki veriyor.

# --- Robotun yazılımından
G, R, DT = 9.80665, 0.0325, 0.005
KILIT_TORK = 3.1 * 0.0980665        # motor başına [Nm], katalog
BOSTA_HIZ = 530 * 2 * pi / 60
OFSET_ILERI, OFSET_GERI = 0.1549, 0.1382
KP, KD, HIZ_KP, HIZ_KI, KONUM_KP = 1.18, 0.07, 0.715467527, 0.373561517, 0.4
YAW_KP, YAW_IVME = 1.5, 0.6
MAX_DUTY, MAX_PWM, MAX_IVME = 0.30, 0.43, 0.10
REF_SINIR, ARM_SINIR, DUSME_SINIR = radians(10), radians(6), radians(18)

# --- İstasyon
YASLANMA = radians(5)
ESIK, TABAN = 0.0004, 0.0004
YERE_DEGME = radians(80)
ALT_ADIM = 20


def sinirla(v, s):
    return max(-s, min(s, v))


def aci(a):
    return (a + pi) % (2 * pi) - pi


def _zemin():
    """Teker merkezinin yüksekliği; s istasyondan uzaklaşma [0,1 mm adım]."""
    y = []
    for i in range(-200, 900):
        s, en = i * 1e-4, -TABAN
        for a, b, h in ((-0.03, 0.030, 0.0), (0.0056, 0.018, ESIK)):
            d = max(a - s, s - b, 0.0)
            if d < R:
                en = max(en, h - R + sqrt(R * R - d * d))
        y.append(en)
    return y


ZEMIN = _zemin()


def zemin(s):
    """(yükseklik, eğim)"""
    i = int(round(s * 1e4)) + 200
    if i >= len(ZEMIN) - 1:
        return -TABAN, 0.0
    i = max(1, i)
    return ZEMIN[i], (ZEMIN[i + 1] - ZEMIN[i - 1]) / 2e-4


# Pogo yüzü: akstan geriye 64,7 mm, yukarı 86,5 mm; bakır robota göre 20 derece eğik.
PA, PB = 0.0647, 0.0865
P0 = (PA * cos(YASLANMA) + PB * sin(YASLANMA), PB * cos(YASLANMA) - PA * sin(YASLANMA))
PN = (cos(YASLANMA + radians(20)), -sin(YASLANMA + radians(20)))


class Robot:
    def __init__(self, tohum=None):
        self.rng = random.Random(tohum)
        self.t = 0.0
        self.yerlestir("saha")

    # ---- yerleştirme ve komutlar
    def yerlestir(self, yer):
        self.x, self.y, self.psi = {"saha": (-1.3, 0.0, 0.0), "yaklasma": (-0.35, 0.02, radians(-4)),
                                    "istasyon": (0.0, 0.0, 0.0)}[yer]
        self.th = -YASLANMA if yer == "istasyon" else 0.0
        self.v = self.w = self.yaw_hiz = 0.0
        self.elde = False
        self.hata = "none"
        self.motor = False
        self.temas = False
        self.temas_t = 0.0
        self.sarj = False
        self.duty = 0.0
        self.gorev = None
        self._kontrol_sifirla()
        self.kalkis_x = 0.0
        if yer != "istasyon":
            self.motor_ac()

    def _kontrol_sifirla(self):
        self.mod = "hold"
        self.teker = 0.0            # gövdeye göre teker dönmesi [rad]
        self.mesafe = 0.0
        self.th0 = self.th
        self.gecmis = [0.0] * 4
        self.hiz = self.hiz_ref = self.integral = self.gecikmis = 0.0
        self.egim = self.th
        self.egim_hizi = self.egim_ref = 0.0
        self.hedef = 0.0
        self.yaw_hedef = self.psi
        self.istek_hiz = self.istek_yaw = self.yaw_ref = 0.0
        self.oncelik, self.doyum, self.toparlanma = False, 0.0, 0.0
        self.mesgul = False
        self.sakin = 0.0

    def motor_ac(self):
        """Robotun arm() koşulu: hata yok, eğim 6 derecenin içinde."""
        if self.motor:
            return True
        if self.elde or abs(self.th) > ARM_SINIR:
            return False
        self.hata = "none"
        self._kontrol_sifirla()
        self.motor = True
        return True

    def motor_kapat(self):
        self.motor, self.gorev, self.mesgul = False, None, False

    def ilerle(self, metre):
        if self.motor:
            self.gorev, self.mod, self.mesgul = None, "glove", True
            self.hedef, self.yaw_hedef = self.mesafe + metre, self.psi

    def don(self, derece):
        if self.motor:
            self.gorev, self.mod, self.mesgul = None, "glove", True
            self.hedef, self.yaw_hedef = self.mesafe, self.psi + radians(derece)

    def sur(self, hiz):
        if self.motor:
            self.gorev, self.mod, self.istek_hiz, self.istek_yaw, self.mesgul = None, "drive", hiz, 0.0, hiz != 0

    def dur(self):
        if self.motor:
            self.gorev, self.mod, self.mesgul = None, "glove", True
            self.hedef, self.yaw_hedef = self.mesafe, self.psi

    def it(self, derece):
        """Elle itme: gövdeye bu kadar eğim verir."""
        if not self.elde:
            self.th += radians(derece)

    def cek(self):
        """Biri robotu istasyondan alıp 30 cm öne koyuyor ve dik tutuyor."""
        self.motor_kapat()
        self.x, self.y, self.psi, self.th = -0.35, 0.0, 0.0, 0.0
        self.v = self.w = self.yaw_hiz = 0.0
        self.elde = True

    def sarja_gir(self):
        """Gerçek yeri bilerek yanaşma; yalnız fizik testi için. Simülatör ir.py kullanır."""
        if self.motor:
            self.gorev, self.mod, self.mesgul = "yanas", "drive", True

    def sarjdan_cik(self):
        if self.motor_ac():
            self.gorev, self.gorev_t = "cik", self.t

    # ---- kontrol (200 Hz)
    def _yanas(self):
        if self.gorev == "yanas":
            self.istek_hiz = -0.08 if self.x < -0.12 else -0.05
            hedef_psi = -sinirla(4.0 * self.y, 0.35)
            self.istek_yaw = sinirla(3.0 * aci(hedef_psi - self.psi), 0.5)
            if self.temas and self.t - self.temas_t > 0.4:
                self.motor_kapat()
        elif self.gorev == "cik" and self.t - self.gorev_t > 2.5:
            self.mod, self.mesgul = "drive", True
            self.istek_hiz, self.istek_yaw = 0.08, 0.0
            if self.x < -0.30:
                self.dur()

    def _kontrol(self):
        g = self.rng.gauss
        self.egim = self.th + g(0, radians(0.05))
        k15, k8 = exp(-2 * pi * 15 * DT), exp(-2 * pi * 8 * DT)
        self.egim_hizi = k15 * self.egim_hizi + (1 - k15) * (self.w + g(0, radians(0.2)))
        adim = 2 * pi / 825
        self.mesafe = R * round(self.teker / adim) * adim + R * (self.egim - self.th0)
        self.hiz = k8 * self.hiz + (1 - k8) * (self.mesafe - self.gecmis[0]) / (4 * DT)
        self.gecmis = self.gecmis[1:] + [self.mesafe]
        self._yanas()
        if not self.motor:
            return
        if self.mod == "drive":
            onceki = abs(self.gecikmis)
            self.doyum = self.doyum + DT if onceki >= 0.25 else 0.0
            risk = (abs(self.egim) >= radians(12) or self.doyum >= 0.06
                    or abs(self.egim + 0.15 * self.egim_hizi) >= radians(15))
            self.oncelik = self.oncelik or risk
            iyi = (not risk and abs(self.egim - self.egim_ref) < radians(4) and onceki < 0.15
                   and abs(self.egim_hizi) < radians(15) and abs(self.hiz) < 0.06)
            self.toparlanma = self.toparlanma + DT if self.oncelik and iyi else 0.0
            if self.toparlanma >= 0.35:
                self.oncelik, self.toparlanma = False, 0.0
            hiz_hedef = 0.0 if self.oncelik else self.istek_hiz
            yaw_hedef = 0.0 if self.oncelik else self.istek_yaw
        else:
            self.oncelik = False
            hiz_hedef = KONUM_KP * (self.hedef - self.mesafe)
            if self.mod == "hold":
                hiz_hedef = sinirla(hiz_hedef, 0.15)
            e = aci(self.yaw_hedef - self.psi)
            yaw_hedef = copysign(min(YAW_KP * abs(e), sqrt(2 * 0.65 * YAW_IVME * abs(e))), e)
            varildi = abs(self.hedef - self.mesafe) < 0.01 and abs(e) < radians(1) and abs(self.hiz) < 0.01
            self.sakin = self.sakin + DT if varildi else 0.0
            if self.sakin > 0.5:
                self.mesgul = False
        self.hiz_ref += sinirla(hiz_hedef - self.hiz_ref, MAX_IVME * DT)
        self.yaw_ref += sinirla(yaw_hedef - self.yaw_ref, YAW_IVME * DT)
        ham_ref = HIZ_KP * (0.25 * self.hiz_ref - self.hiz) + self.integral
        self.egim_ref = sinirla(ham_ref, REF_SINIR)
        ham = KP * (self.egim - self.egim_ref) + KD * self.egim_hizi
        duty = sinirla(ham, MAX_DUTY)
        izlenen = self.egim + KD / KP * self.egim_hizi - duty / KP
        self.integral += DT * (HIZ_KI * (self.hiz_ref - self.hiz) + 4 * (self.egim_ref - ham_ref)
                               + 4 * (izlenen - self.egim_ref))
        self.duty, self.gecikmis = self.gecikmis, duty   # 5 ms gecikme

    # ---- fizik
    def adim(self):
        self._kontrol()
        self.t += DT
        if self.elde:
            self.sarj = self.temas = False
            return
        u = self.duty if self.motor else 0.0
        o = OFSET_ILERI if u >= 0 else OFSET_GERI
        pwm = copysign(min((1 - o) * abs(u) + o * min(abs(u) / 0.02, 1), MAX_PWM), u)
        guc = 2 * KILIT_TORK * MOTOR_TEPKI
        m, l = GOVDE_KG, DENGE_YUKSEKLIGI
        a11 = m + TEKER_KG + 0.65 * TEKER_KG
        a22 = GOVDE_ATALET + m * l * l
        h = DT / ALT_ADIM
        # Dönme basit: robot yaw hedefini 0,1 s gecikmeyle izler.
        self.yaw_hiz += ((self.yaw_ref if self.motor else 0.0) - self.yaw_hiz) * DT / 0.1
        self.psi += self.yaw_hiz * DT
        sapma = aci(self.psi)               # tam tur dönmüş olabilir
        hizali = abs(self.y) < 0.0075 and abs(sapma) < radians(6)
        if self.x > -0.038 and hizali:      # yan duvarlar tekeri ortalar
            k = min(1.0, (self.x + 0.038) / 0.03)
            self.y = sinirla(self.y, 0.0075 - 0.004 * k)
            self.psi += sinirla(sapma, radians(6 - 3 * k)) - sapma
        en_pen = -1.0
        for _ in range(ALT_ADIM):
            s = -self.x
            bagil = self.v / R - self.w
            surtunme = guc * (OFSET_ILERI if bagil > 0 else OFSET_GERI) / MOTOR_TEPKI ** 0.5
            tau = -surtunme * sinirla(bagil / 0.15, 1.0)
            if self.motor:
                tau += guc * (pwm - bagil / BOSTA_HIZ)
            egim = zemin(s)[1] if hizali and s < 0.088 else 0.0
            fx = mc = 0.0
            if s < 0.03 and abs(self.y) < 0.06:
                p = -self.th
                X, Z = -s + PA * cos(p) + PB * sin(p), PB * cos(p) - PA * sin(p)
                pen = (X - P0[0]) * PN[0] + (Z - P0[1]) * PN[1]
                en_pen = max(en_pen, pen + 0.0006)   # yaylı uçlar 0,6 mm dışarıda
                if pen > 0:
                    f = 300 * min(pen, 0.0005) + 2e4 * max(pen - 0.0005, 0)
                    dX = -self.v - (PB * cos(p) - PA * sin(p)) * self.w
                    dZ = (PB * sin(p) + PA * cos(p)) * self.w
                    f = max(0.0, f + 25 * (dX * PN[0] + dZ * PN[1]))
                    fx += f * PN[0]
                    mc = f * (PN[0] * Z - PN[1] * X)
            dayanak = -0.00064 if hizali else 0.070   # hizasızsa teker yuvasının önüne çarpar
            if s < dayanak and s > dayanak - 0.02:
                fx += max(0.0, 3e4 * (dayanak - s) - 60 * self.v)
            a12 = m * l * cos(self.th)
            r1 = tau / R + m * l * sin(self.th) * self.w ** 2 - (m + TEKER_KG) * G * egim + fx
            r2 = m * G * l * sin(self.th) - tau + mc
            det = a11 * a22 - a12 * a12
            self.v += h * (r1 * a22 - a12 * r2) / det
            self.w += h * (a11 * r2 - a12 * r1) / det
            self.x -= h * self.v * cos(self.psi)
            self.y -= h * self.v * sin(self.psi)
            self.th += h * self.w
            self.teker += h * (self.v / R - self.w)
            if abs(self.th) > YERE_DEGME:
                self.th = copysign(YERE_DEGME, self.th)
                self.w = 0.0
                self.v *= 0.98
        temas = en_pen > 0.0001 and hizali and abs(aci(self.psi)) < radians(1)
        if temas and not self.temas:
            self.temas_t = self.t
        self.temas = temas
        self.sarj = temas and self.t - self.temas_t > 0.5
        if self.motor and abs(self.th) > DUSME_SINIR:
            self.motor_kapat()
            self.hata = "fall angle"

    def yukseklik(self):
        """Aksın zeminden yüksekliği [m]."""
        s = -self.x
        return R + TABAN + (zemin(s)[0] if abs(self.y) < 0.0075 and s < 0.088 else -TABAN)
