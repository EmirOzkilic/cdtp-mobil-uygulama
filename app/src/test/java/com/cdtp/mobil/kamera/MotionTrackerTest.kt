package com.cdtp.mobil.kamera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class MotionTrackerTest {
    private val rng = Random(1)
    private val tracker = MotionTracker()
    private var t = 0L

    /** 15 kare/s; konumda 2 mm, yönde 0,5 derece gürültü. */
    private fun run(seconds: Double, pose: (Double) -> Pose?): MotionReport {
        val end = t + (seconds * 1000).toLong()
        val begin = t
        while (t < end) {
            t += 66
            val p = pose((t - begin) / 1000.0)
            tracker.update(t, p?.copy(
                x = p.x + rng.nextGaussian() * 0.002,
                y = p.y + rng.nextGaussian() * 0.002,
                heading = MotionTracker.wrap(p.heading + rng.nextGaussian() * 0.5),
            ))
        }
        return tracker.report
    }

    @Test
    fun `duran robotun yolu artmaz`() {
        // Denge salınımı: 5 mm, 1 Hz.
        val r = run(30.0) { Pose(-0.6 + 0.005 * sin(2 * PI * it), 0.0, 10.0, true) }
        assertEquals(Motion.STILL, r.motion)
        assertTrue("yol ${r.path}", r.path < 0.05)
    }

    @Test
    fun `bir metre ileri`() {
        run(1.0) { Pose(-0.3, 0.0, 30.0, true) }
        // Yön 0 iken ön -x; 30 derecede ileri = (-cos, -sin).
        val a = 30 * PI / 180
        val going = run(3.0) { Pose(-0.3 - 0.2 * it * cos(a), -0.2 * it * sin(a), 30.0, true) }
        assertEquals(Motion.FORWARD, going.motion)
        assertEquals(0.2, going.speed, 0.02)
        run(2.0) { Pose(-0.3 - 0.2 * (3 + it) * cos(a), -0.2 * (3 + it) * sin(a), 30.0, true) }
        val r = run(1.5) { Pose(-0.3 - cos(a), -sin(a), 30.0, true) }
        assertEquals(Motion.STILL, r.motion)
        assertEquals(1.0, r.path, 0.03)
        assertEquals(1.0, r.forward, 0.02)
        assertEquals(0.0, r.left, 0.02)
    }

    @Test
    fun `istasyon yokken ileri isareti`() {
        run(1.0) { Pose(0.0, 0.0, 90.0, false) }
        val r = run(2.0) { Pose(0.0, 0.15 * it, 90.0, false) }
        assertEquals(Motion.FORWARD, r.motion)
        assertTrue(r.forward > 0.25)
        assertNull(r.toStation)
    }

    @Test
    fun `geri gidis`() {
        run(1.0) { Pose(-1.0, 0.0, 0.0, true) }
        val r = run(2.0) { Pose(-1.0 + 0.12 * it, 0.0, 0.0, true) }
        assertEquals(Motion.BACKWARD, r.motion)
        assertTrue(r.speed < -0.1)
    }

    @Test
    fun `donus 180 dereceyi asinca surer`() {
        run(1.0) { Pose(-0.8, 0.0, 170.0, true) }
        assertEquals(Motion.TURN_LEFT, run(4.0) { Pose(-0.8, 0.0, MotionTracker.wrap(170 + 60 * it), true) }.motion)
        val r = run(1.0) { Pose(-0.8, 0.0, MotionTracker.wrap(170.0 + 240), true) }
        assertEquals(240.0, r.turned, 2.0)
        assertEquals(Motion.TURN_RIGHT, run(2.0) { Pose(-0.8, 0.0, MotionTracker.wrap(50 - 60 * it), true) }.motion)
    }

    @Test
    fun `istasyonda duran robot`() {
        val r = run(2.0) { Pose(-0.002, 0.003, 1.0, true) }
        assertEquals(Motion.DOCKED, r.motion)
        assertEquals(0.0, r.toStation!!, 0.02)
    }

    @Test
    fun `kisa kayip olcumu bozmaz uzun kayip bildirilir`() {
        run(1.0) { Pose(-0.8, 0.0, 0.0, true) }
        assertEquals(Motion.STILL, run(0.4) { null }.motion)
        assertEquals(Motion.UNKNOWN, run(1.0) { null }.motion)
        val r = run(1.5) { Pose(-1.1, 0.0, 0.0, true) }
        assertEquals(Motion.STILL, r.motion)
        assertEquals(0.3, r.path, 0.02) // kayıpta gidilen yol düz çizgi sayılır
    }

    @Test
    fun `istasyon sonradan gorununce olcum yeniden baslar`() {
        run(1.0) { Pose(2.0, 1.0, 0.0, false) }
        val r = run(1.5) { Pose(-0.5, 0.0, 0.0, true) }
        assertTrue(r.path < 0.02)
        assertEquals(0.5, r.toStation!!, 0.02)
    }

    @Test
    fun `telefonun oynamasi robotun hareketi sayilmaz`() {
        run(1.0) { Pose(0.0, 0.0, 0.0, false, origin = 1) }
        run(2.0) { Pose(0.2 * it, 0.0, 0.0, false, origin = 1) }
        run(1.0) { Pose(0.4, 0.0, 0.0, false, origin = 1) }
        // Telefon 90 derece çevrildi; robot yerinde.
        val still = run(1.0) { Pose(1.0, 1.0, 90.0, false, origin = 2) }
        assertEquals(Motion.STILL, still.motion)
        assertEquals(0.4, still.path, 0.03)
        assertEquals(0.0, still.turned, 1.5)
        val r = run(2.0) { Pose(1.0, 1.0 + 0.2 * it, 90.0, false, origin = 2) }
        assertEquals(0.8, r.path, 0.04)
        assertEquals(0.8, r.forward, 0.04)
        assertEquals(0.0, r.left, 0.04)
    }

    @Test
    fun `sifirlama`() {
        run(1.0) { Pose(-0.3, 0.0, 0.0, true) }
        run(2.0) { Pose(-0.3 - 0.2 * it, 0.0, 0.0, true) }
        tracker.reset()
        assertEquals(0.0, tracker.report.path, 0.0)
        assertTrue(run(1.0) { Pose(-0.7, 0.0, 0.0, true) }.path < 0.02)
    }
}
