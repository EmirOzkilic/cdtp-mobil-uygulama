# ÇDTP Mobil Uygulama: devir notu

DENGE robotunun telefon uygulaması (Android, Kotlin, Jetpack Compose). Şartnamedeki **modül D / puan C4**'ü karşılamak için yazılıyor: robottan eğim ve şarj bilgisini almak, kamerayla robotun hareketini izlemek, görevi değerlendirip rapor üretmek.

Durum tarihi: **21 Aralık 2026.**

**Kısaca:** Uygulama robotun Wi-Fi'ından canlı eğim, mod ve hata bilgisini okuyabiliyor. Bu kısım emülatörde sahte robotla denendi; **gerçek robotla ve gerçek telefonda henüz denenmedi**. Kamera, görev seçimi ve rapor kısmı **hiç yazılmadı**.

## Önce bunları oku

`../` ile başlayan dosyalar bu repoda değil, ekibin ortak `CDTP` proje klasöründe; bu repo o klasördeki `mobil/` klasörüdür.

| Dosya | İçinde ne var |
|---|---|
| Bu dosya | Uygulamanın durumu, nasıl çalıştırılır, sıradaki işler |
| `../DENGE_ROBOTU/OKU_BENI.md` | Robotun devir notu: Wi-Fi parolası, dokunulmayacaklar, güvenlik |
| `../DENGE_ROBOTU/docs/referans/api.md` | Robotun HTTP API'si. Başka bir robottan uyarlandı; sayılar için dosyanın başındaki nota bak. |
| `../YTU_EEF_CDTP_..._v14.pdf` | Şartname. Uygulamayla ilgili kısımlar: bölüm 5.2 ve puan tablosunda C4. |

## Neler hazır

| Şartname (C4) | Durum |
|---|---|
| 1. Robottan eğim ve şarj bilgisi, en az 1 Hz, 2 s'den uzun kopma yok | **Eğim hazır** (2 Hz). Kopma ve kayıp paket sayılıyor. **Şarj yok:** robot ölçmüyor. |
| 2. Hareket ve yönü kameradan algılayıp canlı göstermek | Yok |
| 3. Seçilen görevin otomatik değerlendirilmesi | Yok |
| 4. Video veya zaman damgalı kayıtla, sonradan değiştirilemeyen rapor | Yok |

Uygulamada üç veri kaynağı var; ekrandaki "Kaynak" bölümünden seçiliyor:

| Kaynak | Ne yapar | Ne zaman kullanılır |
|---|---|---|
| Sahte robot | Senaryolarla (denge, düşme, şarj, kopma, paket kaybı) sahte veri üretir, 1 Hz | Ekranı ve sayaçları geliştirirken |
| Gerçek kayıt · balance-08 | Robotun kalıcı gainlerle aldığı 6 s'lik gerçek denge kaydını 10 Hz oynatır | Robotsuz ama gerçek veriyle çalışırken |
| Gerçek robot · Wi-Fi | Robotun `/api/state` adresini 0,5 s'de bir okur | Robotla |

## ⛔ Dikkat

- **Uygulama robota yalnız okuyarak bağlanır.** `GET /api/state` dışında istek göndermez: oturum açmaz, komut göndermez, kumandayı almaz. Bu yüzden motorları çalıştıramaz ve robotu yöneten bilgisayarın ya da eldivenin komutlarına karışmaz. Komut göndermek gerekirse önce ekiple ve Cem'le konuşun. Robotta Wi-Fi koparsa motorlar durmaz (`DENGE_ROBOTU/OKU_BENI.md`, Güvenlik).
- **Robotun yazılımına dokunma.** Uygulama için robotta değişiklik gerekiyorsa `DENGE_ROBOTU/OKU_BENI.md`'deki "Nereye dokunabilirsin" tablosuna uy.
- **Parolayı bu repoya yazma.** Robotun Wi-Fi parolası `DENGE_ROBOTU/OKU_BENI.md`'de duruyor.

## Çalıştırma

Gerekenler: Android Studio, Android SDK (`~/Library/Android/sdk`), Java 25 (Gradle bunu istiyor). Telefon için Android 8 (API 26) veya üstü.

`adb` ve `emulator` bu Mac'te PATH'te değil. Ya tam yolunu kullan ya da `~/.zshrc`'ye ekle:

```sh
export ANDROID_HOME=$HOME/Library/Android/sdk
export PATH=$PATH:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator
```

```sh
./gradlew testDebugUnitTest          # birim testleri (28 test)
./gradlew assembleDebug              # APK: app/build/outputs/apk/debug/app-debug.apk
emulator -avd Pixel_10 &             # emülatörü başlat
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Gerçek telefonda: Geliştirici seçenekleri → USB hata ayıklama açılır, telefon USB ile bağlanır, aynı `adb install` komutu çalıştırılır.

## Robota bağlanma

Robot sunucu, diğer her şey istemcidir. Uygulama, robotu yöneten bilgisayar ve eldiven aynı anda bağlı olabilir.

Telefonun (veya emülatör kullanılıyorsa bilgisayarın) robotla **aynı ağda** olması yeterli:

| Robot hangi ağda | Telefon/bilgisayar ne yapar | Uygulamadaki adres |
|---|---|---|
| Kendi ağı `DENGE-ROBOT` (varsayılan) | `DENGE-ROBOT`'a bağlanır | `192.168.4.1` |
| Başka bir bilgisayarın hotspot'u veya modem | Aynı ağa bağlanır | Robotun IP'si: `DENGE_MENU.bat` → 1 |

- **Cihaz sınırı:** Robotun kendi ağı en fazla **4 cihaz** kabul eder (ESP32 varsayılanı).
- **İnternet yok uyarısı:** `DENGE-ROBOT` ağında internet yoktur. Telefon bu ağdan kendiliğinden ayrılmak isteyebilir; çıkan uyarıda "bağlı kal" seçilmeli. Uygulama isteği bilerek Wi-Fi üzerinden açıyor (`AndroidTransport.httpGet`), mobil veriyi kapatmak gerekmemeli. **Bu, gerçek telefonda denenmedi.**
- **Emülatör:** İnternete Mac'in Wi-Fi'ı üzerinden çıkar. Mac robotun ağındaysa emülatördeki uygulama da robota ulaşır.
- **Sorun olursa:** Uygulama hataları logcat'e yazar:
  ```sh
  adb logcat -s WifiRobotLink
  ```

### Robotsuz deneme (sahte robot sunucusu)

```sh
python3 araclar/sahte_robot.py       # bu bilgisayarda 127.0.0.1:8080
adb reverse tcp:8080 tcp:8080        # emülatörün 127.0.0.1:8080'ini bilgisayara yönlendirir
```

Uygulamada "Gerçek robot · Wi-Fi" seçilir, adres `127.0.0.1:8080` yazılır.

`10.0.2.2` (emülatörden bilgisayara giden özel adres) çalışmaz. Uygulama istekleri Wi-Fi üzerinden gönderiyor, emülatörün Wi-Fi'ı ise bu adrese ulaşmıyor. Bu yüzden `adb reverse` kullanılıyor.

### İlk gerçek robot testi (henüz yapılmadı)

Motorlar kapalıyken, salt okuma:
1. Uygulamayı bağla. Görülmesi gerekenler: "Bağlı · 2 Hz", "Durum · (mod)", "Motorlar kapalı", şarj "ölçülmüyor".
2. Robotu elle öne ve arkaya eğ. Uygulamadaki eğim, robotun panelindekiyle (`http://192.168.4.1`) aynı değişmeli; işaret (+/−) de aynı olmalı.
3. Wi-Fi'ı 3–4 s kapatıp aç. "Bağlantı koptu" çıkmalı, sayaç artmalı, sonra bağlantı kendiliğinden geri gelmeli.
4. Sonraki denemede robot dengedeyken durum "Dengede" görünmeli. Dururken "Hareket ediyor" görünüyorsa `DengeState.MOVING_SPEED` yükseltilmeli.

## Kod nasıl düzenlendi

Uygulamanın robota açılan tek kapısı `RobotLink` arayüzü. Her veri kaynağı bunu uygular. Ekran hangi kaynağın bağlı olduğunu bilmez; yeni kaynak eklemek ekranı değiştirmez.

```
MockRobotLink ─┐
ReplayRobotLink┼─► Flow<Telemetry> ─► watchLink() (2,1 s bekçi) ─► DashboardViewModel ─► ekran
WifiRobotLink ─┘
```

| Dosya (`app/src/main/java/com/cdtp/mobil/`) | İşi |
|---|---|
| `robot/RobotLink.kt` | Kaynak arayüzü |
| `robot/Telemetry.kt` | Paket: sıra no, süre, batarya, şarj, eğim, durum, mod, hata. Batarya ve şarj boş olabilir. |
| `robot/LinkWatch.kt` | Bağlantı bekçisi: 2,1 s paket gelmezse "koptu" |
| `robot/MockRobotLink.kt` | Sahte robot ve senaryoları |
| `robot/ReplayRobotLink.kt` | CSV kaydını oynatır. Kayıt: `app/src/main/assets/balance-08.csv` (`DENGE_ROBOTU/olcumler`'den kopya). |
| `robot/WifiRobotLink.kt` | Gerçek robot. Yanıt gelmeyen sorgu sıra numarasını atlatır, kayıp paket olarak sayılır. |
| `robot/DengeState.kt` | Robot yanıtını pakete çevirir, yarıda kesilen yanıtı onarır, durumu belirler |
| `robot/AndroidTransport.kt` | Android'e özel kısım: Wi-Fi üzerinden HTTP, kayıt dosyasını okuma |
| `ui/DashboardViewModel.kt` | Kaynak seçimi, adres, kayıp paket ve kopma sayaçları |
| `ui/MainActivity.kt` | Ekran |

**Durum nasıl belirleniyor** (`DengeState.classify`), şu sırayla:
1. Hata → "Hata"
2. Motorlar kapalı → "Motorlar kapalı"
3. Dönüş hızı > 0,3 rad/s → "Dönüyor"
4. Görevde veya hız > 0,08 m/s → "Hareket ediyor"
5. Diğer → "Dengede"

Eşikler kayda bakılarak seçildi, robotta denenmedi.

**Testler:** `app/src/test/`. Robota, ağa ve Android'e bağlı olmayan her şey burada sanal zamanla test ediliyor. Yeni mantık da (hareket sınıflandırıcı, görev değerlendirici) bu şekilde yazılmalı.

## Sıradaki işler

1. **Gerçek robotla okuma testi.** Yukarıdaki dört adım.
2. **Şarj sinyali (robot tarafı, elektrik ekibi + Cem ile).** Şarj kartının CHG/STAT çıkışı robota bağlanıp `/api/state`'e bir alan olarak eklenmeli. Firmware'de istasyon için GPIO13 ayrılmış ama kullanılmıyor. Değişiklik `RobotWeb.cpp`'de, yani "dikkatle" bölgesinde. Bu olmadan C4.1'in şarj kısmı ve şarj görevi değerlendirilemez. **En uzun sürecek iş bu; erken başlanmalı.**
3. **Hareket sınıflandırıcı ve görev değerlendirici.** Düz Kotlin, kameradan bağımsız yazılır ve testle doğrulanır.
   - Konum geçmişinden: hareket ediyor / dönüyor / dengede; ileri / geri / sağ / sol. "Toparlanıyor" robotun eğiminden gelir.
   - Görev ölçütleri (şartname 5.2):
     - Statik denge: 30 s ±2
     - Yönlendirme: 0,8–1,2 m ve doğru yön
     - Şarj: yanaştıktan sonra 5 s içinde başlar
     - Bütünleşik görev: 5 s bekleme, ~1 m, kutu düşmez, istasyona varış
4. **Kamera takibi.** Önerilen yöntem: ArUco işaretleri (OpenCV) ve CameraX. İşaretin gerçek boyutu bilindiği için mesafe doğrudan metre olarak ölçülür. İşaret yerleri:
   - zemin (koordinat sistemi)
   - robotun 4 yüzü
   - ilaç kutusu (düştü mü)
   - şarj istasyonu

   Kamera görüntüsü telefonda işlenir, Wi-Fi'dan geçmez.
5. **Test ekranı.** Görev seçimi, "Testi Başlat / Bitir", sayaç, kamera kaydı, canlı durum, tamamlanma koşulunda otomatik bitiş.
6. **Rapor.** Her test için video, zaman damgalı ölçüm kaydı (konum + eğim) ve sonuç dosyası. Uygulamada düzenleme yolu yok; dosyaların SHA-256 özeti rapora yazılır ve ekranda gösterilir.

## Açık kararlar

- **Kamera düzeni:** Telefon test alanına yukarıdan mı (tripod, ~1,5–2 m) yoksa yandan mı bakacak? Yukarıdan bakış daha temiz ölçüm verir.
- **İşaretler:** Robota, kutuya ve istasyona işaret yapıştırılmasını ekip kabul ediyor mu? Son değerlendirmeden önce takılmalılar; sonra mekanik değişiklik yasak.
- **Dal:** `robot-wifi-baglantisi` dalı henüz `main`'e birleştirilmedi.

## Yapay zekâ ile devam edeceksen

Şunu yaz:

> Bu, DENGE denge robotunun Android uygulaması. Önce mobil/OKU_BENI.md ve DENGE_ROBOTU/OKU_BENI.md dosyalarını oku. Uygulama robota yalnız okuyarak bağlanır; robota komut gönderen bir şey ekleme, robotun yazılımını değiştirme, bunları önermeden önce bana sor. Yeni mantığı kameradan ve Android'den bağımsız yaz ve birim testleriyle doğrula. Yapmak istediğim şey: ...
