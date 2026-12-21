package com.cdtp.mobil.robot

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Robotla Android üzerinden konuşmanın ayrıntıları. Robot sınıfları bunları
 * fonksiyon olarak alır; birim testleri Android olmadan çalışır.
 */
object AndroidTransport {

    private const val TIMEOUT_MS = 1_500

    /**
     * `GET` yapar. `DENGE-ROBOT` ağında internet yoktur; Android bu durumda
     * istekleri mobil veriden göndermeye kalkabilir. Bu yüzden istek, varsa
     * doğrudan Wi-Fi ağı üzerinden açılır. Telefonun kendisine giden adresler
     * (127.0.0.1, `adb reverse` ile test) hiçbir ağdan geçmediği için bağlanmaz.
     *
     * Bağlantı açık bırakılır (keep-alive) ve sonraki sorguda yeniden kullanılır.
     * Her sorguda yeni bağlantı açmak, Wi-Fi'da ilk paket kaybolduğunda sorguyu
     * saniyelerce bekletiyordu (robotla ölçüldü, 21.12.2026).
     */
    fun httpGet(context: Context): suspend (String) -> String {
        val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        // Bağlantı havuzu Network nesnesine bağlıdır: her sorguda yeni nesne almak
        // havuzu boşaltır ve her sorgu yeni bağlantı açar. Bu yüzden nesne saklanır.
        var wifi: Network? = null
        return { url ->
            withContext(Dispatchers.IO) {
                val target = URL(url)
                val network = if (isLoopback(target.host)) {
                    null
                } else {
                    val current = wifi?.takeIf { connectivity?.getNetworkCapabilities(it) != null }
                    current ?: wifiNetwork(connectivity).also { wifi = it }
                }
                val connection = (network?.openConnection(target) ?: target.openConnection()) as HttpURLConnection
                try {
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.useCaches = false
                    val code = connection.responseCode
                    if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                    // Gövdeyi sonuna kadar okuyup kapatmak bağlantıyı yeniden kullanıma bırakır.
                    connection.inputStream.bufferedReader().use { it.readText() }
                } catch (e: IOException) {
                    connection.disconnect() // Bozuk bağlantı havuza geri dönmesin.
                    throw e
                }
            }
        }
    }

    private fun isLoopback(host: String): Boolean = host == "localhost" || host.startsWith("127.")

    @Suppress("DEPRECATION") // allNetworks: tek seferlik seçim için yeterli ve API 26'da da var.
    private fun wifiNetwork(connectivity: ConnectivityManager?): Network? =
        connectivity?.allNetworks?.firstOrNull { network ->
            connectivity.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }

    /**
     * Uygulamanın bütün trafiğini (robot paneli WebView'i dahil) Wi-Fi'a bağlar.
     * Mobil veri açıkken WebView'in robot adresini mobil veriden aramasını önler.
     * Wi-Fi yoksa false döner ve hiçbir şey değişmez.
     */
    fun bindProcessToWifi(context: Context): Boolean {
        val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        val network = wifiNetwork(connectivity) ?: return false
        return connectivity?.bindProcessToNetwork(network) == true
    }

    fun unbindProcess(context: Context) {
        context.applicationContext.getSystemService(ConnectivityManager::class.java)?.bindProcessToNetwork(null)
    }

    fun readRecording(context: Context, asset: String = ReplayRobotLink.DEFAULT_ASSET): List<ReplayRobotLink.Sample> =
        context.assets.open(asset).bufferedReader().useLines { ReplayRobotLink.parseCsv(it) }
}
