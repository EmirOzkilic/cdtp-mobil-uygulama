"""Batarya ve şarj sinyali: GPIO35 (gerilim bölücü) ve GPIO13 (şarj kartının CHG çıkışı).

Okuma kuralı BatteryMonitor.h ile aynı. Batarya kapasitesi ve akımlar TAHMİN.
CHG varsayımı: çıkış şarj sırasında GND'ye çeker, 10k ile 3,3 V'a bağlıdır.
"""
VOLT = (9.6, 10.2, 10.8, 11.4, 12.0, 12.6)
YUZDE = (0.0, 10.0, 20.0, 50.0, 80.0, 100.0)
R1, R2 = 68.0, 20.0                     # [kohm]; 15k takıldıysa R2 = 15
BOLME = (R1 + R2) / R2
CHG_PIN, GERILIM_PIN = 13, 35
KAPASITE_AH, BEKLEME_A, HAREKET_A, SARJ_A = 2.2, 0.25, 0.9, 1.0
SARJ_HIZLI = 30                         # şarj ekranda görülebilsin diye 30 kat hızlı


def _ara(v, a, b):
    if v <= a[0]: return b[0]
    for i in range(len(a) - 1):
        if v <= a[i + 1]:
            return b[i] + (v - a[i]) / (a[i + 1] - a[i]) * (b[i + 1] - b[i])
    return b[-1]


class Batarya:
    def __init__(self, yuzde=78.0):
        self.dolu = yuzde               # gerçek doluluk
        self.sarj = False
        self.volt = self.yuzde = None   # robotun okuduğu; None: ölçüm yok
        self.don = False                # returnToDock
        self.takili = True
        self._t = self._oku_t = 0.0
        self._dusuk_t = None

    def pin_volt(self):
        """GPIO35'teki gerçek gerilim."""
        if not self.takili:
            return 0.0
        v = _ara(self.dolu, YUZDE, VOLT) + (0.15 if self.sarj else 0.0)
        return min(v, 12.6) / BOLME

    def chg_volt(self):
        """GPIO13: şarj olurken 0 V, yoksa 3,3 V."""
        return 0.0 if self.sarj else 3.3

    def adim(self, dt, sarj, motor):
        self._t += dt
        self.sarj = sarj and self.takili
        akim = SARJ_A * SARJ_HIZLI if self.sarj else -(HAREKET_A if motor else BEKLEME_A)
        self.dolu = max(0.0, min(100.0, self.dolu + akim * dt / 36 / KAPASITE_AH))
        if self._t - self._oku_t >= 0.2:
            self._oku_t = self._t
            self._oku()

    def _oku(self):
        ham = self.pin_volt() * BOLME
        if ham < 8:
            self.volt = self.yuzde = self._dusuk_t = None
            return
        self.volt = ham if self.volt is None else self.volt + 0.15 * (ham - self.volt)
        self.yuzde = _ara(self.volt, VOLT, YUZDE)
        if self.chg_volt() < 1 and self.yuzde > 95:
            self.don, self._dusuk_t = False, None
        elif self.yuzde <= 20:
            self._dusuk_t = self._t if self._dusuk_t is None else self._dusuk_t
            if self._t - self._dusuk_t >= 8:
                self.don = True
        elif self.yuzde >= 25:
            self._dusuk_t = None
