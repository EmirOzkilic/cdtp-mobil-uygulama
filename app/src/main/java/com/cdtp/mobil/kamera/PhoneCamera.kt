package com.cdtp.mobil.kamera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** Arka kamera: önizlemeyi gösterir, her kareyi [onFrame] ile verir. Görüntü telefondan çıkmaz. */
class PhoneCamera(
    private val context: Context,
    private val onFrame: (Frame) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val sensors = PhoneSensors(context)
    private var provider: ProcessCameraProvider? = null
    private var detector: MarkerDetector? = null // yalnız worker'da
    @Volatile private var closed = false

    fun start(owner: LifecycleOwner, view: PreviewView) {
        if (!sensors.available) {
            onError("Bu telefonda yerçekimi sensörü yok, konum ölçülemez")
            return
        }
        sensors.start()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (closed) return@addListener
            try {
                bind(future.get(), owner, view)
            } catch (e: Exception) {
                Log.w(TAG, "kamera açılamadı", e)
                onError("Kamera açılamadı")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bind(provider: ProcessCameraProvider, owner: LifecycleOwner, view: PreviewView) {
        this.provider = provider
        val rotation = view.display?.rotation ?: Surface.ROTATION_0
        // Önizleme ve ölçüm aynı oranda olmalı; yoksa çizimler görüntüye oturmaz.
        val preview = Preview.Builder()
            .setTargetRotation(rotation)
            .setResolutionSelector(
                ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build(),
            ).build()
        val analysis = ImageAnalysis.Builder()
            .setTargetRotation(rotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1920, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                    ).build(),
            ).build()
        provider.unbindAll()
        val camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        preview.surfaceProvider = view.surfaceProvider
        analysis.setAnalyzer(worker) { image -> image.use { read(it, camera.cameraInfo, rotation) } }
    }

    private fun read(image: ImageProxy, info: CameraInfo, rotation: Int) {
        if (closed) return
        try {
            val up = sensors.up(rotation) ?: return
            val found = (detector ?: MarkerDetector().also { detector = it }).detect(
                image.planes[0].buffer, image.width, image.height, image.planes[0].rowStride,
                image.imageInfo.rotationDegrees,
            )
            val sideways = image.imageInfo.rotationDegrees % 180 != 0
            onFrame(
                Frame(
                    timeMs = image.imageInfo.timestamp / 1_000_000,
                    width = if (sideways) image.height else image.width,
                    height = if (sideways) image.width else image.height,
                    focalPx = focal(info, image.width, image.height),
                    up = up,
                    markers = found,
                    phoneMoving = sensors.moving,
                ),
            )
        } catch (e: Throwable) { // OpenCV kitaplığı yüklenemezse Error fırlatır.
            Log.w(TAG, "kare işlenemedi", e)
            onError("Görüntü işlenemedi")
        }
    }

    fun close() {
        closed = true
        sensors.stop()
        provider?.unbindAll()
        worker.shutdown()
    }

    /** Lensin odak uzaklığı, ölçüm görüntüsünün pikseli cinsinden. Üreticinin bildirdiği değerler. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun focal(info: CameraInfo, width: Int, height: Int): Double {
        val c = Camera2CameraInfo.from(info)
        val mm = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val sensor = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val pixels = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val active = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        if (mm == null || sensor == null || pixels == null || active == null || sensor.width <= 0f) {
            return max(width, height) * TYPICAL_FOCAL
        }
        return focalPx(mm.toDouble(), sensor.width.toDouble() / pixels.width, active.width(), active.height(), width, height)
    }

    companion object {
        private const val TAG = "PhoneCamera"

        /** Lens bilgisi yoksa: telefon ana kameralarının tipik değeri, uzun kenarın katı. */
        const val TYPICAL_FOCAL = 0.75

        /** Görüntü sensörden ortalanıp kırpılır ve küçültülür; ölçek, sığan kenardan bulunur. */
        fun focalPx(mm: Double, pixelMm: Double, activeW: Int, activeH: Int, width: Int, height: Int): Double {
            val scale = max(
                max(width, height).toDouble() / max(activeW, activeH),
                min(width, height).toDouble() / min(activeW, activeH),
            )
            return mm / pixelMm * scale
        }
    }
}
