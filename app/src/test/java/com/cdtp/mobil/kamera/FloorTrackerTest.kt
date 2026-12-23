package com.cdtp.mobil.kamera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sanal kamera: bilinen konumdaki marker'ların köşelerini görüntüye düşürür, ölçüm geri bulmalı.
 * Dünya: sıfır noktası park yeri, +x istasyonun arkası, +z yukarı (simülatörle aynı).
 */
class FloorTrackerTest {
    private class Camera(val eye: DoubleArray, target: DoubleArray, val w: Int = 1440, val h: Int = 1920, val f: Double = 1400.0) {
        val z = unit(DoubleArray(3) { target[it] - eye[it] })
        val x = unit(cross(z, doubleArrayOf(0.0, 0.0, 1.0)))
        val y = cross(z, x)
        val up = doubleArrayOf(x[2], y[2], z[2])

        fun px(p: DoubleArray): Px {
            val d = DoubleArray(3) { p[it] - eye[it] }
            val c = dot(d, z)
            return Px(w / 2.0 + f * dot(d, x) / c, h / 2.0 + f * dot(d, y) / c)
        }
    }

    private val tripod = Camera(doubleArrayOf(-0.9, -1.6, 1.5), doubleArrayOf(-0.5, 0.0, 0.0))

    /** Robot (x, y, yön) ve [tilt] derece öne eğik. Yön 0: önü -x'e bakar. */
    private fun robot(cam: Camera, x: Double, y: Double, heading: Double, tilt: Double = 0.0): Marker {
        val a = heading * PI / 180
        val t = tilt * PI / 180
        val front = doubleArrayOf(-cos(a), -sin(a))
        val left = doubleArrayOf(sin(a), -cos(a))
        val s = Markers.ROBOT
        // Marker'ın alt kenarı robotun önünde; önden bakınca değil, yukarıdan okununca sağı robotun sağı değil soludur.
        fun corner(side: Double, ahead: Double): Px {
            val fwd = s.forward + ahead * s.size / 2
            val upper = s.height - Markers.AXLE_HEIGHT
            val f = fwd * cos(t) + upper * sin(t)
            val z = Markers.AXLE_HEIGHT + upper * cos(t) - fwd * sin(t)
            val l = side * s.size / 2
            return cam.px(doubleArrayOf(x + front[0] * f + left[0] * l, y + front[1] * f + left[1] * l, z))
        }
        // Alt kenar öne bakarken yazının sağı robotun solundadır.
        return Marker(s.id, listOf(corner(-1.0, -1.0), corner(1.0, -1.0), corner(1.0, 1.0), corner(-1.0, 1.0)))
    }

    private fun station(cam: Camera): Marker {
        val s = Markers.STATION
        val h = s.size / 2
        fun c(dx: Double, dy: Double) = cam.px(doubleArrayOf(s.forward + dx * h, dy * h, s.height))
        // Alt kenar +x'e bakar; yazının sağı +y'dir.
        return Marker(s.id, listOf(c(-1.0, -1.0), c(-1.0, 1.0), c(1.0, 1.0), c(1.0, -1.0)))
    }

    private fun frame(cam: Camera, vararg m: Marker, up: DoubleArray = cam.up, moving: Boolean = false, t: Long = 0) =
        Frame(t, cam.w, cam.h, cam.f, up, m.toList(), moving)

    @Test
    fun `istasyona gore konum ve yon`() {
        for ((x, y, a) in listOf(Triple(-0.5, 0.0, 0.0), Triple(-0.8, 0.3, 40.0), Triple(-0.3, -0.2, -135.0), Triple(0.0, 0.0, 0.0))) {
            val fix = FloorTracker().locate(frame(tripod, robot(tripod, x, y, a), station(tripod)))
            val p = fix.pose!!
            assertTrue(p.toStation)
            assertEquals(x, p.x, 1e-6)
            assertEquals(y, p.y, 1e-6)
            assertEquals(0.0, MotionTracker.wrap(p.heading - a), 1e-4)
        }
    }

    @Test
    fun `egim bilgisi marker kaymasini duzeltir`() {
        val shot = frame(tripod, robot(tripod, -0.5, 0.1, 20.0, tilt = 6.0), station(tripod))
        val raw = FloorTracker().locate(shot).pose!!
        val fixed = FloorTracker().locate(shot, tiltDeg = 6.0).pose!!
        val without = hypot(raw.x + 0.5, raw.y - 0.1)
        assertTrue("düzeltmesiz hata $without m", without > 0.005)
        assertTrue(hypot(fixed.x + 0.5, fixed.y - 0.1) < 0.001)
    }

    @Test
    fun `gurultulu koseler ve kayik sensorle hata birkac santimetre`() {
        val rng = Random(3)
        var worst = 0.0
        repeat(20) { run ->
            // Yerçekimi sensörü 1 derece şaşık.
            val a = run * PI / 10
            val off = unit(DoubleArray(3) { tripod.up[it] + doubleArrayOf(cos(a), 0.0, sin(a))[it] * 0.0175 })
            val tracker = FloorTracker()
            var p: Pose? = null
            repeat(30) {
                val noisy = listOf(robot(tripod, -0.8, 0.2, 15.0), station(tripod)).map { m ->
                    m.copy(corners = m.corners.map { Px(it.x + rng.nextGaussian() * 0.3, it.y + rng.nextGaussian() * 0.3) })
                }
                p = tracker.locate(frame(tripod, *noisy.toTypedArray(), up = off)).pose
            }
            worst = maxOf(worst, hypot(p!!.x + 0.8, p!!.y - 0.2))
        }
        println("en kötü konum hatası: ${"%.1f".format(worst * 1000)} mm")
        assertTrue("hata $worst m", worst < 0.05)
    }

    @Test
    fun `istasyon gorunmeden de yol dogru olculur`() {
        val tracker = FloorTracker()
        val a = tracker.locate(frame(tripod, robot(tripod, -0.3, 0.0, 0.0))).pose!!
        val b = tracker.locate(frame(tripod, robot(tripod, -1.0, 0.0, 0.0))).pose!!
        assertFalse(a.toStation)
        assertEquals(0.7, hypot(a.x - b.x, a.y - b.y), 1e-6)
    }

    @Test
    fun `istasyon ortulunce yeri hatirlanir telefon oynayinca unutulur`() {
        val tracker = FloorTracker()
        tracker.locate(frame(tripod, robot(tripod, -0.5, 0.0, 0.0), station(tripod)))
        val hidden = tracker.locate(frame(tripod, robot(tripod, -0.1, 0.0, 0.0)))
        assertFalse(hidden.stationVisible)
        assertEquals(-0.1, hidden.pose!!.x, 1e-6)
        assertEquals(Miss.PHONE_MOVING, tracker.locate(frame(tripod, robot(tripod, -0.1, 0.0, 0.0), moving = true)).miss)
        val after = tracker.locate(frame(tripod, robot(tripod, -0.1, 0.0, 0.0))).pose!!
        assertFalse(after.toStation)
        assertTrue(after.origin > 0)
    }

    @Test
    fun `elde gezen telefonda istasyona gore konum sabit kalir`() {
        val tracker = FloorTracker()
        for (i in 0..20) {
            val cam = Camera(doubleArrayOf(-1.2 + i * 0.04, -1.5, 1.4 + i * 0.01), doubleArrayOf(-0.4, 0.0, 0.0))
            val p = tracker.locate(frame(cam, robot(cam, -0.6, 0.1, 30.0), station(cam), moving = true)).pose!!
            assertEquals(-0.6, p.x, 1e-6)
            assertEquals(0.1, p.y, 1e-6)
        }
    }

    @Test
    fun `olculemeyen karede neden soylenir`() {
        val tracker = FloorTracker()
        assertEquals(Miss.NO_ROBOT, tracker.locate(frame(tripod, station(tripod))).miss)
        val far = Camera(doubleArrayOf(-6.0, -9.0, 6.0), doubleArrayOf(-0.5, 0.0, 0.0))
        assertEquals(Miss.TOO_SMALL, tracker.locate(frame(far, robot(far, -0.5, 0.0, 0.0))).miss)
        // Sensör 30 derece yanlış yönü gösteriyorsa kare bozuk çıkar, yanlış konum verilmez.
        val wrong = unit(DoubleArray(3) { tripod.up[it] + doubleArrayOf(0.6, 0.0, 0.0)[it] })
        val bad = tracker.locate(frame(tripod, robot(tripod, -0.5, 0.0, 30.0), up = wrong))
        assertNull(bad.pose)
        assertNotNull(bad.miss)
    }

    @Test
    fun `donmus sensor goruntusunun koseleri dik goruntuye tasinir`() {
        assertEquals(Px(480.0 - 20, 10.0), MarkerDetector.upright(Px(10.0, 20.0), 640, 480, 90))
        assertEquals(Px(630.0, 460.0), MarkerDetector.upright(Px(10.0, 20.0), 640, 480, 180))
        assertEquals(Px(20.0, 630.0), MarkerDetector.upright(Px(10.0, 20.0), 640, 480, 270))
    }

    @Test
    fun `yercekimi ekseni ekran donusune uyar`() {
        // Dik tutulan telefon: yukarı, görüntüde -y.
        val upright = PhoneSensors.toCamera(floatArrayOf(0f, 9.8f, 0f), 0)
        assertEquals(-1.0, upright[1], 1e-6)
        // Sola yatırılınca (ROTATION_90) telefonun +x kenarı yukarı bakar.
        val left = PhoneSensors.toCamera(floatArrayOf(9.8f, 0f, 0f), 1)
        assertEquals(-1.0, left[1], 1e-6)
        // Masaya yüzü yukarı konunca kamera aşağı bakar: yukarı, -z.
        assertEquals(-1.0, PhoneSensors.toCamera(floatArrayOf(0f, 0f, 9.8f), 0)[2], 1e-6)
    }

    /** Robotun önüne [ahead], soluna [side] uzaklıkta, [z] yükseklikte duran kutu. */
    private fun box(cam: Camera, x: Double, y: Double, heading: Double, ahead: Double, side: Double, z: Double): Marker {
        val a = heading * PI / 180
        val h = Markers.BOX.size / 2
        fun c(dx: Double, dy: Double) = cam.px(
            doubleArrayOf(
                x - cos(a) * (ahead + dx * h) + sin(a) * (side + dy * h),
                y - sin(a) * (ahead + dx * h) - cos(a) * (side + dy * h), z,
            ),
        )
        return Marker(Markers.BOX.id, listOf(c(-1.0, -1.0), c(-1.0, 1.0), c(1.0, 1.0), c(1.0, -1.0)))
    }

    @Test
    fun `kutunun robotun ustunde olup olmadigi anlasilir`() {
        val overhead = Camera(doubleArrayOf(-0.75, -0.02, 2.0), doubleArrayOf(-0.75, 0.0, 0.0))
        for (cam in listOf(tripod, overhead)) for (heading in listOf(0.0, 70.0, 180.0)) {
            fun seen(vararg m: Marker) =
                FloorTracker().locate(frame(cam, robot(cam, -0.7, 0.1, heading), station(cam), *m)).box
            assertEquals(null, seen())
            // Kutunun boyu bilinenden 2 cm farklı olsa da.
            for (z in listOf(0.187, 0.207, 0.227)) {
                assertEquals(true, seen(box(cam, -0.7, 0.1, heading, -0.024, -0.061, z)))
                assertEquals(true, seen(box(cam, -0.7, 0.1, heading, 0.03, 0.05, z)))
            }
            // Yere, robotun önüne düşmüş.
            assertEquals(false, seen(box(cam, -0.7, 0.1, heading, 0.2, 0.08, 0.022)))
        }
    }

    @Test
    fun `odak uzakligi piksele cevrilir`() {
        // 6 mm lens, 1,2 µm piksel, 8000 x 6000 sensör: 5000 px; 1920 px'te 1200.
        assertEquals(1200.0, PhoneCamera.focalPx(6.0, 0.0012, 8000, 6000, 1920, 1440), 1e-6)
        // 16:9 görüntü sensörün enini tam kullanır.
        assertEquals(1200.0, PhoneCamera.focalPx(6.0, 0.0012, 8000, 6000, 1920, 1080), 1e-6)
    }

    companion object {
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0],
        )
        fun unit(a: DoubleArray) = sqrt(dot(a, a)).let { n -> DoubleArray(3) { a[it] / n } }
    }
}
