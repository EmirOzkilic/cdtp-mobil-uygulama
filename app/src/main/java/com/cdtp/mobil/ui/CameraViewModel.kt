package com.cdtp.mobil.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.cdtp.mobil.kamera.FloorTracker
import com.cdtp.mobil.kamera.Frame
import com.cdtp.mobil.kamera.Marker
import com.cdtp.mobil.kamera.Miss
import com.cdtp.mobil.kamera.MotionReport
import com.cdtp.mobil.kamera.MotionTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CameraState(
    /** İlk kare geldi mi. */
    val started: Boolean = false,
    /** Karenin zamanı; yeni kareyi ayırt etmek için. */
    val frameMs: Long = 0,
    val report: MotionReport = MotionReport(),
    /** Robotun yeri bu karede ölçüldü mü. */
    val tracked: Boolean = false,
    /** İlaç kutusu robotun üstünde mi; null, görünmüyor. */
    val box: Boolean? = null,
    val miss: Miss? = null,
    val markers: List<Marker> = emptyList(),
    val width: Int = 3,
    val height: Int = 4,
    /** Yalnız simülatörde: gösterilecek kare. Telefonda önizlemeyi kamera çizer. */
    val picture: Bitmap? = null,
    val error: String? = null,
)

/** Kareleri konuma ve harekete çevirir. Kare nereden gelirse gelsin aynı yol kullanılır. */
class CameraViewModel : ViewModel() {
    private val floor = FloorTracker()
    private val motion = MotionTracker()
    private val _state = MutableStateFlow(CameraState())
    val state: StateFlow<CameraState> = _state.asStateFlow()

    /** Görüntü telefonun kamerasından değil, simülatörden mi geliyor. */
    var simulator by mutableStateOf(false)
        private set

    fun useSimulator(on: Boolean) {
        simulator = on
        restart()
    }

    /** Robottan gelen güncel eğim; bağlantı yoksa 0. */
    @Volatile var tiltDeg = 0.0

    @Synchronized
    fun onFrame(frame: Frame, picture: Bitmap? = null) {
        val fix = floor.locate(frame, tiltDeg)
        val report = motion.update(frame.timeMs, fix.pose)
        // Gerçek konumla karşılaştırmak için: adb shell setprop log.tag.KameraOlcum DEBUG
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "ham ${frame.width}x${frame.height} f=${frame.focalPx} yukari=${frame.up.joinToString()} ${frame.markers}")
            Log.d(TAG, "${frame.timeMs} ${fix.pose} ${fix.miss} ${report.motion} ${report.path} ${report.forward} ${report.turned}")
        }
        _state.update {
            it.copy(
                started = true,
                frameMs = frame.timeMs,
                report = report,
                tracked = fix.pose != null,
                box = fix.box,
                // Tek tük kaçan karede uyarı yanıp sönmesin; konum gerçekten kaybolunca yazılır.
                miss = if (report.pose == null) fix.miss else null,
                markers = frame.markers,
                width = frame.width, height = frame.height, picture = picture, error = null,
            )
        }
    }

    fun onError(text: String) {
        _state.update { it.copy(error = text, markers = emptyList()) }
    }

    /** Yol ve dönüş sıfırdan başlar; zemin ölçüsü korunur. */
    @Synchronized
    fun resetMeasurement() {
        motion.reset()
        _state.update { it.copy(report = motion.report) }
    }

    /** Kamera değişti: önceki görüntüden kalan her şey geçersiz. */
    @Synchronized
    fun restart() {
        floor.reset()
        motion.reset()
        _state.value = CameraState()
    }

    private companion object {
        const val TAG = "KameraOlcum"
    }
}
