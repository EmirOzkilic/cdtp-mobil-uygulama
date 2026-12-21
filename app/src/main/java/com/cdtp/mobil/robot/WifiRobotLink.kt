package com.cdtp.mobil.robot

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Wi-Fi üzerinden gerçek DENGE robotu. Telefon `DENGE-ROBOT` ağına bağlanır,
 * robot `http://192.168.4.1` adresindedir.
 *
 * YALNIZ OKUR: `GET /api/state` dışında istek göndermez. Oturum açmaz, komut
 * göndermez, kontrolü almaz; bu yüzden motorları çalıştıramaz ve robotun
 * panelinden yapılan kumandayı engellemez.
 *
 * Robot paketleri kendisi numaralamaz. Her sorgu bir sıra numarası alır;
 * yanıt gelmezse numara yine ilerler, böylece kaybolan sorgular
 * [DashboardState.lostPackets][com.cdtp.mobil.ui.DashboardState] sayacında görünür.
 *
 * Paralel sorgu: sorgular [periodMs]'de bir, öncekinin yanıtını beklemeden başlar
 * (aynı anda en fazla [MAX_IN_FLIGHT]). Robot ara sıra ~1,5 s geç yanıt veriyor
 * (21.12.2026 ölçümü); tek sorgu sırayla beklenince bu, ekrana ~2 s veri gelmemesi
 * demekti. Takılan sorgu sonradan yanıt verirse, daha yeni bir paket zaten
 * gönderildiyse atılır: eski veri yeninin üstüne yazılmaz.
 */
class WifiRobotLink(
    val address: String,
    /** `GET http://...` yapıp gövdeyi döndürür; hata olursa fırlatır. */
    private val fetch: suspend (url: String) -> String,
    private val periodMs: Long = PERIOD_MS,
    /** Başarısız her sorguda çağrılır; tanı için. Akışı durdurmaz. */
    private val onError: (Exception) -> Unit = {},
    /** Milisaniye saati. Testler sanal saati verir. */
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) : RobotLink {

    override fun telemetry(): Flow<Telemetry> = channelFlow {
        // Robot konsol metnini yalnız sürümü değişince gönderir; metni istemiyoruz.
        val logVersion = AtomicLong(-1)
        val inFlight = AtomicInteger(0)
        val sendLock = Mutex()
        var newestSent = -1L // sendLock altında
        var seq = 0L
        var next = now()
        while (true) {
            // İki sorgu birden takılıysa bu tur atlanır; numarası kayıp sayılır.
            if (inFlight.get() < MAX_IN_FLIGHT) {
                inFlight.incrementAndGet()
                val mySeq = seq
                launch {
                    try {
                        val packet = poll(mySeq, logVersion)
                        if (packet != null) {
                            sendLock.withLock {
                                if (mySeq > newestSent) {
                                    newestSent = mySeq
                                    send(packet)
                                }
                            }
                        }
                    } finally {
                        inFlight.decrementAndGet()
                    }
                }
            }
            seq++
            next += periodMs
            val wait = next - now()
            if (wait > 0) {
                delay(wait)
            } else {
                // Tempo geride kaldı (ör. cihaz uyudu): kaçanları üst üste yollama.
                next = now()
                yield()
            }
        }
    }

    /** Tek sorgu. Yanıt yok veya bozuksa null: paket kayıp sayılır, bekçi kopmayı yakalar. */
    private suspend fun poll(seq: Long, logVersion: AtomicLong): Telemetry? =
        try {
            val json = DengeState.parseJson(fetch(stateUrl(address, logVersion.get())))
            logVersion.set(json.optLong("logVersion", logVersion.get()))
            DengeState.toTelemetry(json, seq)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            null
        }

    companion object {
        /** Robotun kendi paneli de yaklaşık 500 ms'de bir sorgular. */
        const val PERIOD_MS = 500L

        /** Aynı anda en fazla bu kadar sorgu. Robot toplam 6 bağlantı kaldırıyor. */
        const val MAX_IN_FLIGHT = 2
        const val DEFAULT_ADDRESS = "192.168.4.1"

        fun stateUrl(address: String, logVersion: Long): String {
            val host = address.trim().removePrefix("http://").trimEnd('/')
            return "http://$host/api/state?log=$logVersion"
        }
    }
}
