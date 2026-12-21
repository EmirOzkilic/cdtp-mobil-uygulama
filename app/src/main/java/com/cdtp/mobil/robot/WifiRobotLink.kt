package com.cdtp.mobil.robot

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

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
 */
class WifiRobotLink(
    val address: String,
    /** `GET http://...` yapıp gövdeyi döndürür; hata olursa fırlatır. */
    private val fetch: suspend (url: String) -> String,
    private val periodMs: Long = PERIOD_MS,
    /** Başarısız her sorguda çağrılır; tanı için. Akışı durdurmaz. */
    private val onError: (Exception) -> Unit = {},
) : RobotLink {

    override fun telemetry(): Flow<Telemetry> = flow {
        var seq = 0L
        // Robot konsol metnini yalnız sürümü değişince gönderir; metni istemiyoruz.
        var logVersion = -1L
        while (true) {
            val packet = try {
                val json = DengeState.parseJson(fetch(stateUrl(address, logVersion)))
                logVersion = json.optLong("logVersion", logVersion)
                DengeState.toTelemetry(json, seq)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
                null // Yanıt yok veya bozuk: paket kayıp sayılır, bekçi kopmayı yakalar.
            }
            if (packet != null) emit(packet)
            seq++
            delay(periodMs)
        }
    }

    companion object {
        /** Robotun kendi paneli de yaklaşık 500 ms'de bir sorgular. */
        const val PERIOD_MS = 500L
        const val DEFAULT_ADDRESS = "192.168.4.1"

        fun stateUrl(address: String, logVersion: Long): String {
            val host = address.trim().removePrefix("http://").trimEnd('/')
            return "http://$host/api/state?log=$logVersion"
        }
    }
}
