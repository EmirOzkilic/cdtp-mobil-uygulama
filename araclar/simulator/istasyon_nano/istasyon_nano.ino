// DENGE - sarj istasyonu IR yayini (Arduino Nano, ATmega328P, 16 MHz)
// Kutuphane gerekmez.
//
// Baglanti (her kanal ayni):
//   Nano pini -> 1k -> BC337 beyz,  BC337 emitor -> GND
//   5V -> 68 ohm -> LED -> LED -> BC337 kolektor
//   Fener kanalinda bu seriden iki tane paralel (her birinin kendi 68 ohm'u var).
//
// SOL / SAG: istasyona ONDEN bakan kisiye gore.
//   Sadece SOL kodu gorunuyorsa robot, onden bakinca istasyonun solunda kalmistir.
//   SOL ve SAG birlikte gorunuyorsa robot ortadadir.
//
// Cerceve: 1200 us isik, 600 us bosluk, sonra 8 bit (once buyuk bit), sonda 600 us isik.
//   bit = 600 us isik + bosluk (0: 600 us, 1: 1200 us)
//   Bayt = kimlik (4 bit) + kimligin tersi (4 bit); alici boylece bozuk kodu ayiklar.

#if F_CPU != 16000000UL
#error "Bu kod 16 MHz icin yazildi (Arduino Nano)."
#endif

const uint8_t PIN_SOL   = 2;   // orta sol sutun
const uint8_t PIN_SAG   = 3;   // orta sag sutun
const uint8_t PIN_FENER = 4;   // yanlardaki 4 LED

const uint8_t KOD_SOL   = 0x1E;
const uint8_t KOD_SAG   = 0x2D;
const uint8_t KOD_FENER = 0x4B;

const uint16_t BIRIM_US = 600;
const uint8_t  ARA_MS   = 8;   // iki cerceve arasi sessizlik

// 38 kHz tasiyici: periyot 421 cevrim (26,3 us), yaklasik 1/3'u acik.
const uint8_t DALGA_BIRIM  = 23;   // ~600 us
const uint8_t DALGA_BASLIK = 46;   // ~1200 us

// D2-D4 pinleri PORTD'nin ayni numarali bitleridir.
static void isik(uint8_t maske, uint8_t dalga) {
  noInterrupts();
  const uint8_t acik   = PORTD | maske;
  const uint8_t kapali = PORTD & ~maske;
  do {
    PORTD = acik;
    __builtin_avr_delay_cycles(139);
    PORTD = kapali;
    __builtin_avr_delay_cycles(277);
  } while (--dalga);
  interrupts();
}

static void gonder(uint8_t pin, uint8_t kod) {
  const uint8_t maske = 1 << pin;
  isik(maske, DALGA_BASLIK);
  delayMicroseconds(BIRIM_US);
  for (uint8_t bit = 0x80; bit; bit >>= 1) {
    isik(maske, DALGA_BIRIM);
    delayMicroseconds((kod & bit) ? 2 * BIRIM_US : BIRIM_US);
  }
  isik(maske, DALGA_BIRIM);
  delay(ARA_MS);
}

void setup() {
  const uint8_t pinler[] = {PIN_SOL, PIN_SAG, PIN_FENER};
  for (uint8_t pin : pinler) {
    digitalWrite(pin, LOW);
    pinMode(pin, OUTPUT);
  }
  pinMode(LED_BUILTIN, OUTPUT);
}

void loop() {
  gonder(PIN_SOL, KOD_SOL);
  gonder(PIN_SAG, KOD_SAG);
  gonder(PIN_FENER, KOD_FENER);

  // Kart uzerindeki LED yaklasik saniyede bir yanip soner: kod calisiyor.
  static uint8_t tur = 0;
  digitalWrite(LED_BUILTIN, (++tur & 8) ? HIGH : LOW);
}
