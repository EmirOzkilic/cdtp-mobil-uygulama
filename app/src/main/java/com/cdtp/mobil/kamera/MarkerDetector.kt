package com.cdtp.mobil.kamera

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect
import org.opencv.objdetect.RefineParameters
import java.nio.ByteBuffer

/** Gri görüntüde DICT_4X4_50 marker'larını bulur. Tek iş parçacığından kullanılmalı. */
class MarkerDetector {
    private val detector: ArucoDetector

    init {
        check(OpenCVLoader.initLocal()) { "OpenCV yüklenemedi" }
        val params = DetectorParameters()
        params.set_cornerRefinementMethod(Objdetect.CORNER_REFINE_SUBPIX)
        detector = ArucoDetector(
            Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_50), params, RefineParameters(),
        )
    }

    /** Kameranın parlaklık düzlemi. [rotation]: görüntüyü dik yapmak için saat yönünde derece. */
    fun detect(luma: ByteBuffer, width: Int, height: Int, stride: Int, rotation: Int): List<Marker> {
        val gray = Mat(height, width, CvType.CV_8UC1, luma, stride.toLong())
        return try {
            find(gray).map { m -> m.copy(corners = m.corners.map { upright(it, width, height, rotation) }) }
        } finally {
            gray.release()
        }
    }

    fun detect(bitmap: Bitmap): List<Marker> {
        val color = Mat()
        val gray = Mat()
        return try {
            Utils.bitmapToMat(bitmap, color)
            Imgproc.cvtColor(color, gray, Imgproc.COLOR_RGBA2GRAY)
            find(gray)
        } finally {
            color.release()
            gray.release()
        }
    }

    private fun find(gray: Mat): List<Marker> {
        val corners = mutableListOf<Mat>()
        val ids = Mat()
        try {
            detector.detectMarkers(gray, corners, ids)
            return corners.indices.map { i ->
                val c = corners[i]
                Marker(ids.get(i, 0)[0].toInt(), List(4) { k -> c.get(0, k).let { Px(it[0], it[1]) } })
            }
        } finally {
            ids.release()
            corners.forEach { it.release() }
        }
    }

    companion object {
        /** Ham görüntüdeki noktayı dik görüntüye taşır. */
        fun upright(p: Px, width: Int, height: Int, rotation: Int): Px = when (rotation) {
            90 -> Px(height - p.y, p.x)
            180 -> Px(width - p.x, height - p.y)
            270 -> Px(p.y, width - p.x)
            else -> p
        }
    }
}
