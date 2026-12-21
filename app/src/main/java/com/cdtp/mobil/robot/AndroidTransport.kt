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
     */
    fun httpGet(context: Context): suspend (String) -> String {
        val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        return { url ->
            withContext(Dispatchers.IO) {
                val target = URL(url)
                val network = if (isLoopback(target.host)) null else wifiNetwork(connectivity)
                val connection = (network?.openConnection(target) ?: target.openConnection()) as HttpURLConnection
                try {
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.useCaches = false
                    val code = connection.responseCode
                    if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                    connection.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    connection.disconnect()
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

    fun readRecording(context: Context, asset: String = ReplayRobotLink.DEFAULT_ASSET): List<ReplayRobotLink.Sample> =
        context.assets.open(asset).bufferedReader().useLines { ReplayRobotLink.parseCsv(it) }
}
