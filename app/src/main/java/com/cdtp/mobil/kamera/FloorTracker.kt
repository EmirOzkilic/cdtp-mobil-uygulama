package com.cdtp.mobil.kamera

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Görüntüdeki nokta (piksel). */
data class Px(val x: Double, val y: Double)

/** Bulunan marker. Köşeler: sol üst, sağ üst, sağ alt, sol alt (marker'ın kendi yönüne göre). */
data class Marker(val id: Int, val corners: List<Px>) {
    /** En kısa kenar (piksel): uzaktan okunabilirliğin ölçüsü. */
    val edgePx: Double
        get() = corners.indices.minOf { i ->
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            hypot(a.x - b.x, a.y - b.y)
        }
}

/**
 * Tek kamera karesi. Eksenler görüntüye göre: x sağa, y aşağı, z ileri.
 * [up] yerçekimi sensöründen gelen "yukarı" yönüdür, birim vektör.
 */
class Frame(
    val timeMs: Long,
    val width: Int,
    val height: Int,
    val focalPx: Double,
    val up: DoubleArray,
    val markers: List<Marker>,
    /** Telefon şu an elde hareket ediyor mu (jiroskop). */
    val phoneMoving: Boolean = false,
)

/** Marker'ın boyu ve yeri, metre. [forward]: teker ekseninden marker ortasına, robotun önüne doğru. */
data class MarkerSpec(val id: Int, val size: Double, val height: Double, val forward: Double)

object Markers {
    /** L3 kapağın üstü, arka kenarda (önde acil stop var). Yükseklik: 15 mm ara parçalarla. */
    val ROBOT = MarkerSpec(id = 1, size = 0.057, height = 0.1846, forward = -0.024)

    /** Kulenin üstü. [MarkerSpec.forward]: park etmiş robotun ekseninden kule marker'ının ortasına. */
    val STATION = MarkerSpec(id = 2, size = 0.050, height = 0.142, forward = 0.1165)

    /**
     * Robotun üstünde taşınan ilaç kutusu. Yükseklik yaklaşıktır, kutuya göre birkaç santimetre
     * değişebilir; yalnız kutunun robotun üstünde olup olmadığına bakılır.
     */
    val BOX = MarkerSpec(id = 3, size = 0.036, height = 0.207, forward = 0.0)

    /** Teker ekseninin yerden yüksekliği; eğim düzeltmesinde kullanılır. */
    const val AXLE_HEIGHT = 0.0325
}

/**
 * Robotun yerdeki konumu (metre, derece). İstasyon görüldüyse sıfır noktası park yeridir:
 * [x] istasyona doğru artar, [heading] 0 iken robotun arkası istasyona bakar.
 * İstasyon yoksa sıfır noktası telefonun altıdır; telefon her oynadığında [origin] değişir ve
 * önceki konumlarla karşılaştırılamaz.
 */
data class Pose(val x: Double, val y: Double, val heading: Double, val toStation: Boolean, val origin: Int = 0)

/** Konum neden ölçülemedi. */
enum class Miss(val text: String) {
    NO_ROBOT("Robotun üstündeki marker görünmüyor"),
    TOO_SMALL("Marker çok küçük, telefonu yaklaştır"),
    PHONE_MOVING("Telefon hareket ediyor, sabit tut"),
    BAD_VIEW("Marker ölçüsü tutmuyor, daha yukarıdan bak"),
}

/** [box]: ilaç kutusu robotun üstünde mi; null, kutu ya da robot bu karede görünmüyor. */
data class Fix(val pose: Pose?, val miss: Miss?, val stationVisible: Boolean, val box: Boolean? = null)

/**
 * Marker köşelerinden robotun yerdeki konumunu bulur. OpenCV'ye ve Android'e bağlı değildir.
 *
 * Küçük bir marker'ın eğimini görüntüden ölçmek güvenilmezdir. Bunun yerine zeminin yönü telefonun
 * yerçekimi sensöründen alınır; telefonun yüksekliği marker'ların bilinen boyundan çıkar.
 * Köşeler, yerden yüksekliği bilinen yatay düzleme indirilir.
 */
class FloorTracker(
    private val robot: MarkerSpec = Markers.ROBOT,
    private val station: MarkerSpec = Markers.STATION,
) {
    private class Seen(val x: Double, val y: Double, val dirX: Double, val dirY: Double)

    private val heights = ArrayDeque<Pair<Double, Double>>() // telefon yüksekliği, ağırlık
    private var lastUp: DoubleArray? = null
    private var stationMemory: Seen? = null
    private var origin = 0

    fun reset() {
        heights.clear()
        lastUp = null
        stationMemory = null
    }

    /** [tiltDeg]: robottan gelen eğim, öne +. Marker eksenin üstünde olduğundan eğilince kayar. */
    fun locate(frame: Frame, tiltDeg: Double = 0.0): Fix {
        val up = frame.up
        val previous = lastUp
        val turned = previous != null && dot(previous, up) < cos(PHONE_TURN_DEG * PI / 180)
        if (frame.phoneMoving || turned) {
            // Telefon yer değiştirdi: eski yükseklik ve istasyonun hatırlanan yeri artık yanlış.
            heights.clear()
            stationMemory = null
            origin++
        }
        if (previous == null || turned || frame.phoneMoving) lastUp = up

        val robotSeen = frame.markers.singleOrNull { it.id == robot.id }
        val stationSeen = frame.markers.singleOrNull { it.id == station.id }?.takeIf { it.edgePx >= MIN_EDGE_PX }
        val stationVisible = stationSeen != null
        if (robotSeen == null) return Fix(null, Miss.NO_ROBOT, stationVisible)
        if (robotSeen.edgePx < MIN_EDGE_PX) return Fix(null, Miss.TOO_SMALL, stationVisible)
        if (frame.phoneMoving && !stationVisible) return Fix(null, Miss.PHONE_MOVING, false)

        val basis = basis(up) ?: return Fix(null, Miss.BAD_VIEW, stationVisible)
        val robotUnit = project(frame, robotSeen, basis) ?: return Fix(null, Miss.BAD_VIEW, stationVisible)
        val stationUnit = stationSeen?.let { project(frame, it, basis) }
        if (!isSquare(robotUnit, robotSeen.edgePx) || (stationUnit != null && !isSquare(stationUnit, stationSeen.edgePx))) {
            return Fix(null, Miss.BAD_VIEW, stationVisible)
        }

        // Eğilen robotun marker'ı da eğilir: ön kenarı alçalır, arka kenarı yükselir.
        val tilt = tiltDeg.coerceIn(-MAX_TILT_DEG, MAX_TILT_DEG) * PI / 180
        val corners = DoubleArray(4) { i ->
            val ahead = robot.forward + (if (i < 2) -0.5 else 0.5) * robot.size
            Markers.AXLE_HEIGHT + (robot.height - Markers.AXLE_HEIGHT) * cos(tilt) - ahead * sin(tilt)
        }
        val phoneHeight = phoneHeight(robotSeen, robotUnit, corners, robot.size * (1 + cos(tilt)) / 2, stationSeen, stationUnit)
        val r = place(drop(robotUnit, corners, phoneHeight))
        stationUnit?.let { unit ->
            val now = place(drop(unit, DoubleArray(4) { station.height }, phoneHeight))
            val old = stationMemory
            // Sabit telefonda istasyonun yeri ortalanır; belirgin kaymada yenisi alınır.
            stationMemory = if (old == null || hypot(now.x - old.x, now.y - old.y) > STATION_JUMP) {
                now
            } else {
                blend(old, now, STATION_BLEND)
            }
        }

        val box = frame.markers.singleOrNull { it.id == Markers.BOX.id }?.let { project(frame, it, basis) }?.let { unit ->
            val b = place(drop(unit, DoubleArray(4) { Markers.BOX.height }, phoneHeight))
            val front = (b.x - r.x) * r.dirX + (b.y - r.y) * r.dirY + robot.forward
            val side = -(b.x - r.x) * r.dirY + (b.y - r.y) * r.dirX
            abs(front) < BOX_FRONT && abs(side) < BOX_SIDE
        }

        // Eğim düzeltmesi: marker eksenin (yükseklik farkı) kadar üstünde, öne eğilince öne kayar.
        val ahead = robot.forward * cos(tilt) + (robot.height - Markers.AXLE_HEIGHT) * sin(tilt)
        val axleX = r.x - r.dirX * ahead
        val axleY = r.y - r.dirY * ahead

        val s = stationMemory ?: return Fix(
            Pose(axleX, axleY, degrees(atan2(r.dirY, r.dirX)), toStation = false, origin), null, stationVisible, box,
        )
        // İstasyonun alt kenarı arkasına bakar; robot park edince önü tam ters yöndedir.
        val dx = axleX - s.x
        val dy = axleY - s.y
        val x = dx * s.dirX + dy * s.dirY + station.forward
        val y = -dx * s.dirY + dy * s.dirX
        val c = -(r.dirX * s.dirX + r.dirY * s.dirY)
        val d = -(-r.dirX * s.dirY + r.dirY * s.dirX)
        return Fix(Pose(x, y, degrees(atan2(d, c)), toStation = true), null, stationVisible, box)
    }

    /** Yatay düzlemin eksenleri ve yukarı yönü. Yukarıdan bakınca sağ el sistemi. */
    private fun basis(up: DoubleArray): Array<DoubleArray>? {
        val right = doubleArrayOf(1 - up[0] * up[0], -up[0] * up[1], -up[0] * up[2])
        val n = sqrt(dot(right, right))
        if (n < 0.2) return null
        for (i in 0..2) right[i] /= n
        val away = doubleArrayOf(
            up[1] * right[2] - up[2] * right[1],
            up[2] * right[0] - up[0] * right[2],
            up[0] * right[1] - up[1] * right[0],
        )
        return arrayOf(right, away, up)
    }

    /** Köşelerin, kameranın 1 m altındaki yatay düzleme düşen yerleri. Ufka yakın bakışta null. */
    private fun project(frame: Frame, marker: Marker, basis: Array<DoubleArray>): List<Px>? =
        marker.corners.map { p ->
            val ray = doubleArrayOf(
                (p.x - frame.width / 2.0) / frame.focalPx, (p.y - frame.height / 2.0) / frame.focalPx, 1.0,
            )
            val down = -dot(ray, basis[2])
            if (down < MIN_DOWN * sqrt(dot(ray, ray))) return null
            Px(dot(ray, basis[0]) / down, dot(ray, basis[1]) / down)
        }

    private fun isSquare(p: List<Px>, edgePx: Double): Boolean {
        // Küçük marker'da 1-2 piksellik köşe hatası bile oranı bozar.
        val tolerance = maxOf(SHAPE_TOLERANCE, 3.5 / edgePx)
        val edges = List(4) { hypot(p[it].x - p[(it + 1) % 4].x, p[it].y - p[(it + 1) % 4].y) }
        val mean = edges.average()
        val d1 = hypot(p[0].x - p[2].x, p[0].y - p[2].y)
        val d2 = hypot(p[1].x - p[3].x, p[1].y - p[3].y)
        return edges.all { abs(it / mean - 1) < tolerance } && abs(d1 / d2 - 1) < tolerance
    }

    private fun edge(p: List<Px>) =
        (0..3).sumOf { hypot(p[it].x - p[(it + 1) % 4].x, p[it].y - p[(it + 1) % 4].y) } / 4

    /** Birim düzlemdeki köşeleri, yerden [heights] yükseklikteki gerçek yerlerine taşır (metre). */
    private fun drop(unit: List<Px>, heights: DoubleArray, phone: Double) =
        unit.mapIndexed { i, p -> Px(p.x * (phone - heights[i]), p.y * (phone - heights[i])) }

    /** Marker'ın ortalama kenarını [size] yapan telefon yüksekliği. */
    private fun solveHeight(unit: List<Px>, heights: DoubleArray, size: Double): Double {
        val slope = edge(unit)
        var phone = size / slope + heights.average()
        repeat(4) { phone += (size - edge(drop(unit, heights, phone))) / slope }
        return phone
    }

    /** Telefonun yerden yüksekliği; son karelerin ağırlıklı ortalaması. */
    private fun phoneHeight(
        rm: Marker, ru: List<Px>, corners: DoubleArray, size: Double, sm: Marker?, su: List<Px>?,
    ): Double {
        var weight = rm.edgePx * rm.edgePx
        var sum = solveHeight(ru, corners, size) * weight
        if (sm != null && su != null) {
            val w = sm.edgePx * sm.edgePx
            sum += (station.size / edge(su) + station.height) * w
            weight += w
        }
        heights.addLast(sum to weight)
        while (heights.size > HEIGHT_FRAMES) heights.removeFirst()
        return heights.sumOf { it.first } / heights.sumOf { it.second }
    }

    private fun place(unit: List<Px>): Seen {
        // Alt kenar ortası - üst kenar ortası, sağ-sol kenarlarla birlikte: dört köşeden yön.
        val dx = unit[2].x + unit[3].x - unit[0].x - unit[1].x
        val dy = unit[2].y + unit[3].y - unit[0].y - unit[1].y
        val rx = unit[1].x + unit[2].x - unit[0].x - unit[3].x
        val ry = unit[1].y + unit[2].y - unit[0].y - unit[3].y
        // Yukarıdan bakınca "aşağı", "sağ"ın 90 derece sağında kalır: (rx, ry) -> (ry, -rx).
        val ax = dx + ry
        val ay = dy - rx
        val n = hypot(ax, ay)
        return Seen(unit.sumOf { it.x } / 4, unit.sumOf { it.y } / 4, ax / n, ay / n)
    }

    private fun blend(a: Seen, b: Seen, k: Double): Seen {
        val dx = a.dirX + (b.dirX - a.dirX) * k
        val dy = a.dirY + (b.dirY - a.dirY) * k
        val n = hypot(dx, dy)
        return Seen(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k, dx / n, dy / n)
    }

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun degrees(rad: Double) = rad * 180 / PI

    companion object {
        /** Bundan küçük marker'ın köşeleri güvenilmez. */
        const val MIN_EDGE_PX = 12.0

        /** Kare, düzleme indirilince bu orandan fazla bozuk çıkarsa ölçüm atılır. */
        const val SHAPE_TOLERANCE = 0.18

        /** Işın yatayla en az ~10 derece aşağı bakmalı. */
        const val MIN_DOWN = 0.17
        const val MAX_TILT_DEG = 30.0
        const val PHONE_TURN_DEG = 2.0
        const val HEIGHT_FRAMES = 40
        const val STATION_JUMP = 0.04
        const val STATION_BLEND = 0.1

        /** Kapağın yarı boyu ve yarı eni, ölçüm payıyla. */
        const val BOX_FRONT = 0.09
        const val BOX_SIDE = 0.11
    }
}
