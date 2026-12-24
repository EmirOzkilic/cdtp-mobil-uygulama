# ÇDTP Mobil Uygulama: devir notu

DENGE robotunun telefon uygulaması (Android, Kotlin, Jetpack Compose). Şartnamedeki **modül D / puan C4**'ü karşılamak için yazılıyor: robottan eğim ve şarj bilgisini almak, kamerayla robotun hareketini izlemek, görevi değerlendirip rapor üretmek.

Durum tarihi: **24 Aralık 2026.**

**Kısaca:** Uygulama robotun Wi-Fi'ından canlı eğim, mod ve hata bilgisini okuyor; bu, **gerçek robotla emülatörden denendi** (21.12.2026). Robotun kendi kumanda paneli (ARM, Drive, kalibrasyon) uygulamanın içinden açılabiliyor. Gerçek telefonda bağlantı ve Drive **henüz doğrulanmadı**. Kamera takibi, görev testi ve imzalı kayıt yazıldı, simülatörde ve emülatörde denendi; **gerçek telefon kamerası ve gerçek robotla denenmedi**.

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
| 1. Robottan eğim ve şarj bilgisi, en az 1 Hz, 2 s'den uzun kopma yok | **Eğim hazır**, robotla doğrulandı (emülatörde ~1,7 paket/s). Kopma ve kayıp paket sayılıyor. **2 s koşulu telefonda ölçülmeli** (aşağıda). **Şarj yok:** robot ölçmüyor. |
| 2. Hareket ve yönü kameradan algılayıp canlı göstermek | **Simülatörde çalışıyor** (Kamera sekmesi). Gerçek telefonda denenmedi. |
| 3. Seçilen görevin otomatik değerlendirilmesi | **Simülatörde çalışıyor** (Test sekmesi). Şarjlı görevler, robot şarj bilgisi göndermeden **geçemez**. |
| 4. Video veya zaman damgalı kayıtla, sonradan değiştirilemeyen rapor | **Hazır:** 0,2 s aralıklı, zaman damgalı ve imzalı kayıt. Video çekilmiyor. |

Uygulamada üç veri kaynağı var; "Bağlantı" sekmesinden seçiliyor:

| Kaynak | Ne yapar | Ne zaman kullanılır |
|---|---|---|
| Sahte robot | Senaryolarla (denge, düşme, şarj, kopma, paket kaybı) sahte veri üretir, 1 Hz | Ekranı ve sayaçları geliştirirken |
| Gerçek kayıt · balance-08 | Robotun kalıcı gainlerle aldığı 6 s'lik gerçek denge kaydını 10 Hz oynatır | Robotsuz ama gerçek veriyle çalışırken |
| Gerçek robot · Wi-Fi | Robotun `/api/state` adresini 0,5 s'de bir okur | Robotla |

"Gerçek robot · Wi-Fi" seçiliyken **"Robot panelini aç"** düğmesi, robotun kendi web panelini (`http://192.168.4.1/`) uygulamanın içinde açar: ARM, motorları kapat, modlar, kalibrasyon, Hold/Glove adımları, Drive, konsol. Panelin kodu robotta (`RobotWebPage.h`); uygulama onu yalnız gösterir.

### Kamera takibi

"Kamera" sekmesi robotun üstündeki ve istasyondaki ArUco marker'larından robotun yerini ölçer: hareket yazısı, gidilen yol, dönüş, hız, istasyona uzaklık. Görüntü telefonda işlenir, kaydedilmez.

| Marker (DICT_4X4_50) | Siyah karenin kenarı | Yeri |
|---|---|---|
| 1, robot | 57 mm | L3 kapağın üstü, yerden 184,6 mm, eksenin 24 mm arkası (önde acil stop var); alt kenarı robotun önüne bakar |
| 2, istasyon | 50 mm | Kulenin üstü, yerden 142 mm; alt kenarı istasyonun arkasına bakar |

Boy veya yer değişirse `Markers` (`kamera/FloorTracker.kt`) güncellenmeli; yanlış boy bütün mesafeleri aynı oranda bozar.

- **Telefon:** Sabit dursun, yaklaşık 1,5 m yukarıdan ve olabildiğince dik baksın, iki marker'ı da görsün. İstasyona yakın dursun: robotun önünden bakınca acil stop marker'ın kenarını kapatır, robot istasyondayken okunmaz. Yandan bakınca kutu veya acil stop, robot dönerken marker'ı kapatabilir ("Aranıyor" yazar, görünce sürer).
- **Nasıl ölçüyor:** Zeminin yönü telefonun yerçekimi sensöründen, telefonun yüksekliği marker'ın bilinen boyundan gelir. Robotun eğimi Wi-Fi'dan gelen değerle düzeltilir. İstasyon görülürse sıfır noktası park yeridir.
- **Simülatörde ölçülen hata** (gerçek konuma göre): yukarıdan ortalama 3 mm (en çok 9), tripoddan 14–21 mm (en çok 35); yön ortalama 1°, dönerken ~3°.
- **Lens:** Odak uzaklığı üreticinin bildirdiği değerden hesaplanır. İlk iş gerçek telefonda 1 m'lik cetvelle karşılaştır. Emülatör bu değeri yanlış bildirir (gerçeğin yarısı), onun sanal kamerasında ölçülen mesafelere bakma.
- **Simülatörle deneme:** "Bağlantı"da `127.0.0.1:8090`'a bağlan, "Kamera"da "Simülatör"ü seç. Simülatör sayfası tarayıcıda açık ve görünür olmalı.
- **Ölçümü kaydetme:** `adb shell setprop log.tag.KameraOlcum DEBUG`, sonra `adb logcat -s KameraOlcum`.

### Görev testi

"Test" sekmesinde görev seçilir, "Testi başlat"a basılır. Test tamamlanınca kendiliğinden, istenirse "Testi bitir" ile biter. Bütün ölçütler tutarsa GEÇTİ (5/5), biri bile tutmazsa KALDI (0/5).

| Görev | Geçme koşulu |
|---|---|
| Statik denge | 30 ± 2 s, en çok 10 cm kayma* |
| Yönlendirme | İleri/geri 0,8–1,2 m, en çok 20° sapma*; sağa/sola 90 ± 20°*; sonunda 3 s durma |
| Şarja yanaşma | Park yerine 10–45 cm uzaktan başlama*, yanaşma, 5 s içinde şarj |
| Şarj bilgisi | Çekilince 2 s içinde kesilme, geri konunca 5 s içinde başlama |
| Bütünleşik görev | En az 0,8 m gidiş, 5 s bekleme, yanaşma, 5 s içinde şarj |
| Hepsinde | Kamera robotu karelerin %80'inde ölçer, 2 s'den uzun kaybetmez* (Şarj bilgisi'nde 5 s); robot bağlantısı 2 s'den uzun kopmaz; eğim 45°'nin altında* |

\* Şartnamede yok, uygulamanın kendi eşiği; ekranda da öyle yazar. Hepsi `gorev/TaskRun.kt` sonunda.

- **Kutunun yeri:** Telefon yandan bakıyorsa kutuyu kapağın telefona **uzak** tarafına koy. Yakındaki kutu robotun marker'ını kapatır, test başlamaz.
- **İstasyon** şarjlı görevlerde baştan görünmeli. Test sırasında görüş alanına girerse ölçüm sıfırlanır ve test kalır.
- **Kayıt:** Uygulamanın kendi klasöründe durur, telefonun anahtar kasasındaki anahtarla imzalanır. Değiştirilen kayıt "GEÇERSİZ" görünür. Dışarı kaydedilen dosya aynı telefonda "Kayıt dosyası doğrula" ile denetlenir. Uygulama silinirse anahtar ve kayıtlar da silinir.
- **Sınırları:** İlaç kutusunun robotun üstünde kalıp kalmadığına bakmaz; şartnameye göre kutu düşerse test kalır, bunu gözle izle. Komutun eldivenden mi geldiğini ve robota elle dokunulup dokunulmadığını bilemez. Şarj göstergesinin ışığına değil, robotun gönderdiği şarj bilgisine bakar.

## ⛔ Dikkat

- **Robot, Kamera ve Test sekmeleri yalnız okur.** `GET /api/state` dışında istek göndermez: oturum açmaz, komut göndermez, kumandayı almaz. Motorları çalıştıramaz, robotu yöneten bilgisayara veya eldivene karışmaz.
- **Robot paneli komut gönderir, motorlar çalışır.** Panel açıkken elin güç kesicide olsun; robotta Wi-Fi koparsa motorlar durmaz (`DENGE_ROBOTU/OKU_BENI.md`, Güvenlik). İlk sürüşler tekerler havadayken. Robot aynı anda tek kumandaya izin verir; başka cihaz kumandadaysa komut reddedilir.
- **Paneldeki Tuning sekmesine dokunma.** Değişiklik robota anında uygulanır.
- **Jüride panel kullanılmaz.** Şartname 5.1: kabul testinde komutlar yalnız eldivenden gelir, telefondan elle komut yasak.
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
./gradlew testDebugUnitTest          # birim testleri (67 test)
./gradlew assembleDebug              # APK: app/build/outputs/apk/debug/app-debug.apk
emulator -avd ADI &                # emülatörü başlat
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Gerçek telefonda iki yol:
- **USB:** Geliştirici seçenekleri → USB hata ayıklama açılır, telefon USB ile bağlanır, aynı `adb install` komutu çalıştırılır. Ekran ve loglar `adb` ile izlenebilir.
- **Wi-Fi ile indirme:** Bilgisayar ve telefon aynı ağdayken bilgisayarda `python3 -m http.server 8000 --bind BILGISAYAR_IP --directory APK_KLASORU` çalıştırılır, telefonda `http://BILGISAYAR_IP:8000/app-debug.apk` açılır. Kurulumda "bilinmeyen uygulamalar" izni ve Play Koruma uyarısı çıkar. Bu yolda telefon izlenemez; hata ekranda "Son hata" olarak görünür.

## Robota bağlanma

Robot sunucu, diğer her şey istemcidir. Uygulama, robotu yöneten bilgisayar ve eldiven aynı anda bağlı olabilir.

Telefonun (veya emülatör kullanılıyorsa bilgisayarın) robotla **aynı ağda** olması yeterli:

| Robot hangi ağda | Telefon/bilgisayar ne yapar | Uygulamadaki adres |
|---|---|---|
| Kendi ağı `DENGE-ROBOT` (varsayılan) | `DENGE-ROBOT`'a bağlanır | `192.168.4.1` |
| Başka bir bilgisayarın hotspot'u veya modem | Aynı ağa bağlanır | Robotun IP'si: `DENGE_MENU.bat` → 1 |

- **Cihaz sınırı:** Robotun kendi ağı en fazla **4 cihaz** kabul eder (ESP32 varsayılanı).
- **Yerel ağ izni (Android 16+):** Yeni Android sürümleri yerel ağdaki cihazlara erişimi bir izne bağlıyor (`ACCESS_LOCAL_NETWORK`, ekranda "yakındaki cihazlar"). İzin yoksa istekler robota hiç ulaşmaz ve ekran "Bağlanıyor…"da kalır. Uygulama izni "Bağlan"da ve paneli açarken ister. Emülatörde robot yerel ağda görünmediği için bu sorun yalnız telefonda çıktı.
- **İnternet yok uyarısı:** `DENGE-ROBOT` ağında internet yoktur. Telefon bu ağdan kendiliğinden ayrılmak isteyebilir; çıkan uyarıda "bağlı kal" seçilmeli. Uygulama istekleri bilerek Wi-Fi üzerinden açıyor (`AndroidTransport`); panel açıkken bütün uygulama Wi-Fi'a bağlanıyor. Mobil veriyi kapatmak gerekmemeli. **Gerçek telefonda henüz doğrulanmadı.**
- **Emülatör:** İnternete Mac'in Wi-Fi'ı üzerinden çıkar. Mac robotun ağındaysa emülatördeki uygulama da robota ulaşır. Mac'in aynı anda internete de çıkması gerekiyorsa (ör. yapay zekâyla çalışırken) internet ikinci bir yoldan (Ethernet, USB) gelmeli ve ağ servis sırasında Wi-Fi'ın üstünde olmalı.
- **Emülatör yavaş:** Emülatörün sanal ağı her isteğe ~0,5 s ekliyor. Kopma ölçümü için emülatör değil telefon kullanılmalı.
- **Sorun olursa:** Son hata ekranda bağlantı rozetinin altında görünür. Ayrıca logcat'e yazılır:
  ```sh
  adb logcat -s WifiRobotLink
  ```

### Robotsuz deneme (sahte robot sunucusu)

```sh
python3 araclar/sahte_robot.py       # bu bilgisayarda 127.0.0.1:8080
adb reverse tcp:8080 tcp:8080        # emülatörün 127.0.0.1:8080'ini bilgisayara yönlendirir
```

Uygulamada "Gerçek robot · Wi-Fi" seçilir, adres `127.0.0.1:8080` yazılır.

### 3D simülatör

Robotu, şarj istasyonunu ve sanal telefon kamerasını tarayıcıda gösterir. Hareket hesapla üretilir; robotun ağırlığı ve denge noktası tahmindir.

```sh
pip3 install opencv-python                 # bir kez
python3 araclar/simulator/sunucu.py        # http://127.0.0.1:8090
adb reverse tcp:8090 tcp:8090
```

Uygulamada adres: `127.0.0.1:8090`. Gerçek telefon için `sunucu.py --ag` ile başlat, adres olarak bilgisayarın IP'sini ve `:8090` yaz.

| Adres | Ne verir |
|---|---|
| `/api/state` | Robotun yanıtıyla aynı alanlar |
| `/kamera.jpg` | Sanal kameranın son karesi (sayfa açıkken yenilenir). Kamera kodu bununla denenebilir. |
| `/sim/durum` | Robotun gerçek konumu ve eğimi; ölçümü bununla karşılaştır |
| `/baglanti` | ESP32 ve istasyon Nano'sunun pin şeması, canlı değerlerle |

**IR ile yanaşma** (`ir.py`): İstasyondaki Nano (`istasyon_nano/`) sol, sağ ve fener LED'lerinden ayrı kod yollar. Robot 3 alıcının gördüğü kod, enkoder, jiroskop ve şarj kartının CHG sinyaliyle yanaşır; gerçek konumunu kullanmaz. Batarya %20'nin altında 8 s kalırsa kendiliğinden döner (`batarya.py`).

Robotta henüz olmayanlar: IR ile yanaşma, düşük bataryada dönüş ve `charging`, `batteryVoltage`, `batteryPercent` alanları (alanlar sayfadan açılır, varsayılan kapalı; adları öneridir). LED parlaklığı, batarya kapasitesi, CHG'nin şarjda GND'ye çekmesi, kutu marker'ının numarası (3), boyutu ve kutunun yeri varsayımdır. Şarj ekranda 30 kat hızlı dolar.

Testler: `cd araclar/simulator && python3 -m unittest` (yaklaşık 40 s)

`10.0.2.2` (emülatörden bilgisayara giden özel adres) çalışmaz. Uygulama istekleri Wi-Fi üzerinden gönderiyor, emülatörün Wi-Fi'ı ise bu adrese ulaşmıyor. Bu yüzden `adb reverse` kullanılıyor.

### Gerçek robotla ilk test (21.12.2026, emülatörden)

| Ne | Sonuç |
|---|---|
| Bağlantı ve değerler | ✅ "Bağlı", "Durum · hold", "Motorlar kapalı", şarj "ölçülmüyor"; değerler robotunkiyle aynı |
| Eğim işareti | ✅ Robot **öne eğilince +, arkaya eğilince −**. Uygulama aynı işaretle gösteriyor. |
| Kopma | ✅ Wi-Fi kapanınca "Bağlantı koptu", sayaç bir kez artıyor |
| Yeniden bağlanma | ✅ Robot yeniden başladıktan sonra kendiliğinden bağlandı |
| Hız | Düzeltmelerden sonra ~1,7 paket/s (önce 0,7) |
| 2 s'den uzun kopma | ⚠️ Robot ara sıra ~1,5 s geç yanıt veriyor. Mac'ten 60 s ölçümde en uzun boşluk 1,95 s (sınıra çok yakın). Emülatörde ek gecikme yüzünden dakikada ~1–2 kopma. **Telefonda ölçülmeli.** |
| Durum eşikleri | Robot hareket ederken henüz denenmedi. Dururken "Hareket ediyor" görünürse `DengeState.MOVING_SPEED` yükseltilmeli. |

Bu testte bulunup düzeltilenler (`WifiRobotLink`, `AndroidTransport`):
- Sorgular yanıtı beklemeden sabit tempoda (0,5 s) başlıyor; takılan sorgu varken ikincisi paralel başlıyor (en fazla 2). Sonradan gelen eski yanıt atılıyor.
- Bağlantı açık tutulup yeniden kullanılıyor. Android'in bağlantı havuzu `Network` nesnesine bağlı; nesne her sorguda yeniden alınınca her seferinde yeni bağlantı açılıyordu.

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
| `robot/WifiRobotLink.kt` | Gerçek robot. Sabit tempo, paralel sorgu (en fazla 2). Yanıt gelmeyen sorgu sıra numarasını atlatır, kayıp paket olarak sayılır. |
| `robot/DengeState.kt` | Robot yanıtını pakete çevirir, yarıda kesilen yanıtı onarır, durumu belirler |
| `robot/AndroidTransport.kt` | Android'e özel kısım: Wi-Fi üzerinden ve açık tutulan bağlantıyla HTTP, uygulamayı Wi-Fi'a bağlama, kayıt dosyasını okuma |
| `ui/DashboardViewModel.kt` | Kaynak seçimi, adres, kayıp paket ve kopma sayaçları |
| `ui/MainActivity.kt` | Dört sekme, yerel ağ izni |
| `ui/RobotScreen.kt`, `ui/LinkScreen.kt`, `ui/CameraScreen.kt` | Sekmelerin ekranları |
| `ui/TestScreen.kt`, `ui/TestViewModel.kt` | Görev seçimi, canlı test, sonuç ve kayıtlar |
| `gorev/TaskRun.kt` | Görevler, ölçütler ve eşikler; düz Kotlin |
| `gorev/Record.kt`, `gorev/RecordStore.kt` | İmzalı kaydı yazma, doğrulama, saklama |
| `ui/CameraViewModel.kt` | Kareyi konuma ve harekete çevirir |
| `kamera/PhoneCamera.kt`, `kamera/PhoneSensors.kt` | Arka kamera (CameraX), lens bilgisi, yerçekimi ve jiroskop |
| `kamera/SimCamera.kt` | Simülatörün `/kamera.jpg` görüntüsü |
| `kamera/MarkerDetector.kt` | Marker köşeleri (OpenCV) |
| `kamera/FloorTracker.kt` | Köşelerden robotun yerdeki konumu; düz Kotlin |
| `kamera/MotionTracker.kt` | Konumlardan hareket, yol, dönüş; düz Kotlin |
| `ui/RobotPanelScreen.kt` | Robotun web panelini WebView'de açar; uygulama arka plana geçince ya da panel kapanınca panele kumandayı bırakmasını söyler |

**Durum nasıl belirleniyor** (`DengeState.classify`), şu sırayla:
1. Hata → "Hata"
2. Motorlar kapalı → "Motorlar kapalı"
3. Dönüş hızı > 0,3 rad/s → "Dönüyor"
4. Görevde veya hız > 0,08 m/s → "Hareket ediyor"
5. Diğer → "Dengede"

Eşikler kayda bakılarak seçildi, robotta denenmedi.

**Testler:** `app/src/test/`. Robota, ağa ve Android'e bağlı olmayan her şey burada sanal zamanla test ediliyor. Yeni mantık da bu şekilde yazılmalı.

## Sıradaki işler

1. **Telefonda doğrulama.** Bağlantı (yerel ağ izniyle), 2 dakikada kayıp paket ve 2 s'den uzun kopma sayısı, robot panelinden Drive (önce tekerler havada). Robot hareket ederken durumun "Hareket ediyor / Dönüyor / Dengede" doğru görünmesi.
2. **Şarj sinyali (robot tarafı, elektrik ekibi + Cem ile).** Şarj kartının CHG/STAT çıkışı robota bağlanıp `/api/state`'e bir alan olarak eklenmeli. Firmware'de istasyon için GPIO13 ayrılmış ama kullanılmıyor. Değişiklik `RobotWeb.cpp`'de, yani "dikkatle" bölgesinde. Bu olmadan C4.1'in şarj kısmı ve şarj görevi değerlendirilemez. **En uzun sürecek iş bu; erken başlanmalı.**
3. **Kamerayı gerçek telefonda doğrula.** Üç marker takılı robotla: 1 m ileri, 90° dönüş ve istasyona yanaşma; sonuçları cetvelle karşılaştır.
4. **Test sekmesini gerçek robotla doğrula.** Her görevi bir geçecek, bir kalacak şekilde dene. Uygulama eşikleri (kayma, sapma, kamera kaybı) gerçek ölçümlere göre ayarlanmalı.
5. **Toparlanma testi (C1.4)** yok: ±10°'den 10 s içinde toparlanma şartname 5.2'nin görev listesinde değil.

## Açık kararlar

- **Kamera düzeni:** Telefon test alanının neresinde duracak? Dik bakış daha doğru ölçer.
- **İşaretler:** Üçü de son değerlendirmeden önce takılmalı; sonra mekanik değişiklik yasak.

## Yapay zekâ ile devam edeceksen

Şunu yaz:

> Bu, DENGE denge robotunun Android uygulaması. Önce mobil/OKU_BENI.md ve DENGE_ROBOTU/OKU_BENI.md dosyalarını oku. Ana ekran robota yalnız okuyarak bağlanır; komutlar yalnız robotun kendi paneli üzerinden gider. Robota komut gönderen yeni bir şey ekleme, robotun yazılımını değiştirme; bunları önermeden önce bana sor. Motorları çalıştıran her adımdan önce benden açık onay al. Yeni mantığı kameradan ve Android'den bağımsız yaz ve birim testleriyle doğrula. Yapmak istediğim şey: ...
