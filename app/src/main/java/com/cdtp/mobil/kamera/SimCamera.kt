package com.cdtp.mobil.kamera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.tan

/** Simülatörün sanal telefonu: araclar/simulator, `/kamera.jpg`. Kamerasız denemek için. */
class SimCamera(address: String) {
    class Shot(val picture: Bitmap, val frame: Frame)

    private val url = "http://" + address.trim().removePrefix("http://").trimEnd('/') + "/kamera.jpg"

    /** Bağlantı hatası akışı bitirmez; [onError] çağrılır ve yeniden denenir. */
    fun shots(onError: (String) -> Unit): Flow<Shot> = flow {
        val detector = MarkerDetector()
        var last = 0L
        while (currentCoroutineContext().isActive) {
            val shot = try {
                read(detector)
            } catch (e: IOException) {
                onError("Simülatör görüntüsü gelmiyor. Bilgisayarda simülatör sayfası açık olmalı.")
                null
            }
            // Sayfa yeni kare göndermeden sorulursa aynı kare gelir; iki kez ölçülmez.
            if (shot != null && shot.frame.timeMs != last) {
                last = shot.frame.timeMs
                emit(shot)
            }
            delay(if (shot == null) 1000 else 60)
        }
    }.flowOn(Dispatchers.IO)

    private fun read(detector: MarkerDetector): Shot {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = 2000
        if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
        val picture = c.inputStream.use { BitmapFactory.decodeStream(it) } ?: throw IOException("resim okunamadı")
        val fov = c.getHeaderField("X-Fov")?.toDoubleOrNull() ?: throw IOException("X-Fov yok")
        val up = c.getHeaderField("X-Yukari")?.split(",")?.mapNotNull { it.toDoubleOrNull() }
            ?.takeIf { it.size == 3 } ?: throw IOException("X-Yukari yok")
        return Shot(
            picture,
            Frame(
                timeMs = c.getHeaderField("X-Zaman")?.toLongOrNull() ?: SystemClock.elapsedRealtime(),
                width = picture.width,
                height = picture.height,
                focalPx = picture.width / 2.0 / tan(fov * PI / 360),
                up = up.toDoubleArray(),
                markers = detector.detect(picture),
            ),
        )
    }
}
