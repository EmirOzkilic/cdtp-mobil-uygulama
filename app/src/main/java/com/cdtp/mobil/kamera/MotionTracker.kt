package com.cdtp.mobil.kamera

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Kameradan görülen hareket. */
enum class Motion(val label: String) {
    UNKNOWN("Aranıyor"),
    STILL("Duruyor"),
    FORWARD("İleri gidiyor"),
    BACKWARD("Geri gidiyor"),
    TURN_LEFT("Sola dönüyor"),
    TURN_RIGHT("Sağa dönüyor"),
    DOCKED("İstasyonda"),
}

/**
 * Ölçümün özeti. Yollar metre, açılar derece.
 * [forward], [left], [turned] ölçümün başladığı yere ve yöne göredir; sola dönüş artıdır.
 */
data class MotionReport(
    val motion: Motion = Motion.UNKNOWN,
    /** İleri artı, geri eksi (m/s). */
    val speed: Double = 0.0,
    val path: Double = 0.0,
    val forward: Double = 0.0,
    val left: Double = 0.0,
    val turned: Double = 0.0,
    /** Park yerine uzaklık; istasyon hiç görülmediyse null. */
    val toStation: Double? = null,
    val pose: Pose? = null,
)

/** Konum geçmişinden hareketi ve gidilen yolu çıkarır. Saf mantık; Android'e bağlı değil. */
class MotionTracker {
    private class Sample(val t: Long, val x: Double, val y: Double, val heading: Double)

    private val window = ArrayDeque<Sample>()
    private var start: Sample? = null
    private var pathPoint: Sample? = null
    private var path = 0.0
    private var toStationFrame = false
    private var origin = 0

    /** Telefon oynamadan önceki ölçüm; sonrakiler bunun üstüne eklenir. */
    private var base = MotionReport()
    private var candidate = Motion.UNKNOWN
    private var candidateSince = 0L

    var report = MotionReport()
        private set

    fun reset() {
        window.clear()
        start = null
        pathPoint = null
        path = 0.0
        base = MotionReport()
        candidate = Motion.UNKNOWN
        report = MotionReport()
    }

    /** [pose] null: bu karede ölçüm yok. */
    fun update(timeMs: Long, pose: Pose?): MotionReport {
        if (pose == null) {
            val last = window.lastOrNull()
            if (last == null || timeMs - last.t > LOST_MS) {
                window.clear()
                candidate = Motion.UNKNOWN
                report = report.copy(motion = Motion.UNKNOWN, speed = 0.0, pose = null)
            }
            return report
        }
        // İstasyon ilk kez görülünce sıfır noktası değişir; eski konumlarla karıştırılamaz.
        if (start != null && pose.toStation != toStationFrame) reset()
        toStationFrame = pose.toStation
        if (pose.origin != origin) {
            origin = pose.origin
            // Telefonun hareketi robotun yoluna ve dönüşüne yazılmasın.
            window.clear()
            start = null
            base = report
        }

        val before = window.lastOrNull()
        val heading = before?.let { it.heading + wrap(pose.heading - it.heading) }
            // Kayıptan sonra tur sayısı ilk yöne göre sürer.
            ?: start?.let { s -> (s.heading + report.turned - base.turned).let { it + wrap(pose.heading - it) } }
            ?: pose.heading
        if (before != null && timeMs <= before.t) return report
        window.addLast(Sample(timeMs, pose.x, pose.y, heading))
        while (timeMs - window.first().t > WINDOW_MS) window.removeFirst()

        val smooth = Sample(
            timeMs,
            median(window.takeLast(SMOOTH_FRAMES).map { it.x }),
            median(window.takeLast(SMOOTH_FRAMES).map { it.y }),
            median(window.takeLast(SMOOTH_FRAMES).map { it.heading }),
        )
        val ready = window.size >= MIN_SAMPLES && timeMs - window.first().t >= MIN_SPAN_MS
        if (start == null) {
            if (!ready) return report.copy(pose = pose, toStation = distance(pose)).also { report = it }
            start = smooth
            pathPoint = smooth
        }
        val s = start!!
        pathPoint?.let { p ->
            val step = hypot(smooth.x - p.x, smooth.y - p.y)
            // Denge salınımı yola eklenmesin.
            if (step >= PATH_STEP) {
                path += step
                pathPoint = smooth
            }
        }

        // İstasyon düzeninde yön 0 iken robotun önü -x'e bakar.
        val front = if (pose.toStation) -1.0 else 1.0
        val h = s.heading * PI / 180
        val dx = smooth.x - s.x
        val dy = smooth.y - s.y
        val ahead = front * (dx * cos(h) + dy * sin(h))
        val side = front * (-dx * sin(h) + dy * cos(h))
        val b = base.turned * PI / 180
        val vx = slope { it.x }
        val vy = slope { it.y }
        val now = smooth.heading * PI / 180
        val speed = front * (vx * cos(now) + vy * sin(now))
        val turnRate = slope { it.heading }
        val raw = when {
            !ready -> report.motion
            pose.toStation && hypot(smooth.x, smooth.y) < DOCK_DISTANCE && abs(wrap(smooth.heading)) < DOCK_ANGLE &&
                abs(speed) < STOP_SPEED -> Motion.DOCKED
            abs(turnRate) > threshold(TURN_RATE, Motion.TURN_LEFT, Motion.TURN_RIGHT) ->
                if (turnRate > 0) Motion.TURN_LEFT else Motion.TURN_RIGHT
            abs(speed) > threshold(MOVE_SPEED, Motion.FORWARD, Motion.BACKWARD) ->
                if (speed > 0) Motion.FORWARD else Motion.BACKWARD
            else -> Motion.STILL
        }
        if (raw != candidate) {
            candidate = raw
            candidateSince = timeMs
        }
        val settled = report.motion == Motion.UNKNOWN || timeMs - candidateSince >= HOLD_MS
        report = MotionReport(
            motion = if (settled) raw else report.motion,
            speed = speed,
            path = path,
            forward = base.forward + ahead * cos(b) - side * sin(b),
            left = base.left + ahead * sin(b) + side * cos(b),
            turned = base.turned + smooth.heading - s.heading,
            toStation = distance(pose),
            pose = pose,
        )
        return report
    }

    private fun distance(p: Pose) = if (p.toStation) hypot(p.x, p.y) else null

    /** Hareket başladıktan sonra eşik düşer; sınırdaki hızda yazı gidip gelmesin. */
    private fun threshold(value: Double, vararg active: Motion) = if (report.motion in active) value * 0.6 else value

    /** En küçük kareler eğimi, birim/saniye. */
    private fun slope(value: (Sample) -> Double): Double {
        if (window.size < 2) return 0.0
        val t0 = window.first().t
        val t = window.map { (it.t - t0) / 1000.0 }
        val v = window.map(value)
        val mt = t.average()
        val mv = v.average()
        val d = t.sumOf { (it - mt) * (it - mt) }
        return if (d == 0.0) 0.0 else t.indices.sumOf { (t[it] - mt) * (v[it] - mv) } / d
    }

    private fun median(v: List<Double>): Double = v.sorted().let { s ->
        if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    companion object {
        const val WINDOW_MS = 800L
        const val MIN_SPAN_MS = 350L
        const val MIN_SAMPLES = 4
        const val SMOOTH_FRAMES = 5

        /** Bu süre konum gelmezse "Aranıyor". */
        const val LOST_MS = 700L

        /** Yeni hareket bu kadar sürmeden yazılmaz. */
        const val HOLD_MS = 200L
        const val MOVE_SPEED = 0.05
        const val STOP_SPEED = 0.03
        const val TURN_RATE = 15.0
        const val PATH_STEP = 0.015
        const val DOCK_DISTANCE = 0.03
        const val DOCK_ANGLE = 8.0

        /** Açıyı -180..180 aralığına getirir. */
        fun wrap(deg: Double): Double = ((deg + 180) % 360 + 360) % 360 - 180
    }
}
