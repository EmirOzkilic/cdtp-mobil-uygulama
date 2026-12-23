package com.cdtp.mobil.gorev

import com.cdtp.mobil.kamera.Markers
import com.cdtp.mobil.kamera.Motion
import com.cdtp.mobil.kamera.MotionReport
import com.cdtp.mobil.kamera.MotionTracker
import com.cdtp.mobil.robot.LINK_TIMEOUT_MS
import com.cdtp.mobil.robot.RobotState
import com.cdtp.mobil.robot.Telemetry
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Şartname 5.2'deki görevler. [code]: 8. bölümdeki puan tablosunun karşılığı. */
enum class Task(val label: String, val code: String, val about: String, val limitMs: Long) {
    BALANCE(
        "Statik denge", "C1.1",
        "Robot, kutuyla birlikte 30 s dengede kalır. 30. saniyede kendiliğinden biter.", 30_000,
    ),
    GUIDANCE(
        "Yönlendirme", "C1.2, C1.3, C2",
        "Robot seçilen yönde 0,8–1,2 m gider ya da 90° döner, sonra 3 s durur. Durunca kendiliğinden biter.", 60_000,
    ),
    CHARGING(
        "Şarja yanaşma", "C3.1–C3.3",
        "Robot istasyonun önünden kendi başına yanaşır; yanaşınca şarj 5 s içinde başlar.", 120_000,
    ),
    INDICATOR(
        "Şarj bilgisi", "C3.4",
        "Robot şarj olurken başlat. Elle çek: şarj 2 s içinde kesilmeli. Geri koy: 5 s içinde başlamalı.", 60_000,
    ),
    INTEGRATED(
        "Bütünleşik görev", "C5",
        "Robot kutuyla hedefe gider, 5 s bekler, istasyona kendi yanaşır ve şarj başlar.", 300_000,
    ),
}

enum class Direction(val label: String) { FORWARD("İleri"), BACKWARD("Geri"), LEFT("Sola"), RIGHT("Sağa") }

enum class End(val label: String) {
    COMPLETE("kendiliğinden bitti"), TIMEOUT("süre doldu"), USER("elle bitirildi"),
}

/** [fromSpec] false ise sınır şartnamede yazmaz, uygulamanın kendi eşiğidir. */
data class Check(val name: String, val passed: Boolean, val detail: String, val fromSpec: Boolean)

/** Kayda giren tek ölçüm. Zaman testin başından beri geçen süredir. */
data class Sample(
    val ms: Long,
    val tracked: Boolean,
    val motion: Motion,
    val forward: Double,
    val left: Double,
    val turned: Double,
    val toStation: Double?,
    val box: Boolean?,
    val tilt: Double?,
    val charging: Boolean?,
    val battery: Int?,
    val robot: RobotState?,
    val mode: String?,
)

data class Result(
    val task: Task,
    val direction: Direction?,
    val durationMs: Long,
    val end: End,
    val frames: Int,
    val packets: Int,
    val checks: List<Check>,
) {
    val passed: Boolean get() = checks.all { it.passed }

    /** Şartname 7: alt test ya 5 ya 0 puandır. */
    val points: Int get() = if (passed) 5 else 0
}

/**
 * Tek bir test. Kamera ölçümlerini ve robot paketlerini toplar, bitişte ölçütleri değerlendirir.
 * Bütün zamanlar aynı saatten (ms) gelmelidir. Saf mantık; Android'e bağlı değil.
 */
class TaskRun(val task: Task, direction: Direction?, private val startMs: Long) {
    val direction: Direction? = direction.takeIf { task == Task.GUIDANCE }

    private var frames = 0
    private var trackedFrames = 0
    private var lastTracked = startMs
    private var longestLoss = 0L
    private var toStationFrame: Boolean? = null
    private var referenceChanged = false

    private var packets = 0
    private var lastPacket = startMs
    private var longestSilence = 0L
    private var telemetry: Telemetry? = null
    private var maxTilt = 0.0
    private var fall: String? = null

    private var report = MotionReport()
    private var boxSeenAt: Long? = null
    private var boxOffFrames = 0
    private var boxFell = false
    private var maxAway = 0.0

    private var anchor: MotionReport? = null
    private var anchorAt = startMs
    private var waitedAtTarget = 0L

    private var firstPose: MotionReport? = null
    private var chargingAtStart: Boolean? = null
    private var insideSince: Long? = null
    private var dockedAt: Long? = null
    private var leftDockAt: Long? = null
    private var returnedAt: Long? = null
    private var chargeOffAt: Long? = null

    /** Şarjın yokken başladığı an; testten önce başlamış şarj sayılmaz. */
    private var chargeOnAt: Long? = null

    private val _samples = mutableListOf<Sample>()
    val samples: List<Sample> get() = _samples
    private var lastSample = startMs - SAMPLE_MS

    /** Başlangıç noktasına uzaklık (m). */
    val away: Double get() = hypot(report.forward, report.left)

    fun elapsed(now: Long) = now - startMs

    /** Robotun aynı yerde durduğu süre. Denge salınımı ve kamera hatası kadar oynama hareket sayılmaz. */
    fun stillFor(now: Long): Long = if (anchor == null) 0 else now - anchorAt

    /** [tracked]: robotun yeri bu karede bulundu mu. [box]: kutu robotun üstünde mi; null, görünmüyor. */
    fun onFrame(now: Long, tracked: Boolean, r: MotionReport, box: Boolean?) {
        frames++
        // Çok az kare gelirse yer görülür ama yol ve yön hesaplanamaz; bu da ölçüm değildir.
        if (tracked && r.motion != Motion.UNKNOWN) {
            trackedFrames++
            longestLoss = maxOf(longestLoss, now - lastTracked)
            lastTracked = now
            onPose(now, r)
        }
        when (box) {
            true -> {
                boxSeenAt = now
                boxOffFrames = 0
            }
            false -> if (++boxOffFrames >= BOX_OFF_FRAMES) boxFell = true
            null -> Unit
        }
        if (now - lastSample >= SAMPLE_MS) {
            lastSample = now
            val t = telemetry
            _samples += Sample(
                elapsed(now), tracked, r.motion, r.forward, r.left, r.turned, r.toStation, box,
                t?.tilt, t?.charging, t?.battery, t?.state, t?.mode,
            )
        }
    }

    private fun onPose(now: Long, r: MotionReport) {
        report = r
        if (firstPose == null) firstPose = r
        // Sıfır noktası test sırasında değişirse yol ve yön sıfırlanır; sonuç güvenilmez.
        r.pose?.let { p ->
            if (toStationFrame != null && toStationFrame != p.toStation) referenceChanged = true
            toStationFrame = p.toStation
        }
        maxAway = maxOf(maxAway, away)
        val a = anchor
        if (a == null || hypot(r.forward - a.forward, r.left - a.left) > STILL_DISTANCE || abs(r.turned - a.turned) > STILL_ANGLE) {
            anchor = r
            anchorAt = now
        }
        if (maxAway >= MIN_DISTANCE && dockedAt == null) waitedAtTarget = maxOf(waitedAtTarget, stillFor(now))

        val d = r.toStation ?: return
        if (d <= MotionTracker.DOCK_DISTANCE) insideSince = insideSince ?: now
        if (d > LEFT_DOCK) {
            // Hiç yanaşmamış robot istasyondan ayrılmış sayılmaz.
            if (leftDockAt == null && insideSince != null) leftDockAt = now
            insideSince = null
        }
        // Hareket yazısı biraz geriden gelir: yeni çekilen robot için de kısa süre "İstasyonda" yazar.
        val since = insideSince
        if (r.motion == Motion.DOCKED && since != null) {
            if (dockedAt == null) dockedAt = since
            if (leftDockAt != null && returnedAt == null) returnedAt = since
        }
    }

    fun onPacket(now: Long, t: Telemetry) {
        packets++
        longestSilence = maxOf(longestSilence, now - lastPacket)
        lastPacket = now
        telemetry = t
        maxTilt = maxOf(maxTilt, abs(t.tilt))
        val atDock = report.toStation.let { it != null && it <= LEFT_DOCK }
        if (fall == null && task != Task.INDICATOR) {
            fall = when {
                t.state == RobotState.FAULT -> "Robot hata verdi: ${t.fault ?: "bilinmiyor"}"
                // İstasyona yaslanan robotun motoru kapanır, bu normaldir.
                t.state == RobotState.DISARMED && !atDock && dockedAt == null -> "Motorlar kapalı"
                else -> null
            }
        }
        val charging = t.charging ?: return
        if (chargingAtStart == null) chargingAtStart = charging
        if (charging) {
            if (chargeOffAt != null && chargeOnAt == null) chargeOnAt = now
        } else if (chargeOffAt == null) {
            chargeOffAt = now
        }
    }

    /** Test bitmeli mi. Bittiyse nedeni, sürüyorsa null. */
    fun check(now: Long): End? {
        val done = when (task) {
            Task.BALANCE -> elapsed(now) >= task.limitMs
            Task.GUIDANCE -> stillFor(now) >= STOP_MS && now - lastTracked < STOP_MS &&
                if (isTurn) abs(report.turned) >= TURN_DEG - TURN_TOLERANCE else away >= MIN_DISTANCE
            Task.CHARGING, Task.INTEGRATED -> settled(now, dockedAt, chargeOnAt)
            Task.INDICATOR -> settled(now, returnedAt, chargeOnAt)
        }
        return when {
            done -> End.COMPLETE
            elapsed(now) >= task.limitMs -> End.TIMEOUT
            else -> null
        }
    }

    /** Yanaştı ve şarj başladı; ya da yanaştı ama şarj süresi çoktan doldu. */
    private fun settled(now: Long, docked: Long?, charged: Long?): Boolean =
        docked != null && (now - maxOf(docked, charged ?: Long.MAX_VALUE) >= 1000 || now - docked > CHARGE_ON_MS + 2000)

    private val isTurn get() = direction == Direction.LEFT || direction == Direction.RIGHT

    fun finish(now: Long, end: End): Result {
        val duration = elapsed(now)
        val checks = buildList {
            add(cameraCheck(now))
            add(linkCheck(now, duration))
            add(
                Check(
                    "Denge", fall == null && packets > 0 && maxTilt < FALL_DEG,
                    fall ?: "En büyük eğim ${n(maxTilt, 1)}°; ${n(FALL_DEG, 0)}° ve üstü düşme sayılır.", fromSpec = false,
                ),
            )
            add(boxCheck(now))
            when (task) {
                Task.BALANCE -> balance(duration)
                Task.GUIDANCE -> guidance(now)
                Task.CHARGING -> {
                    add(startCheck())
                    add(dockCheck())
                    add(chargeCheck())
                }
                Task.INDICATOR -> indicator()
                Task.INTEGRATED -> {
                    add(
                        Check(
                            "Hedefe gidiş", maxAway >= MIN_DISTANCE,
                            "Başlangıçtan en çok ${n(maxAway)} m uzaklaştı; en az ${n(MIN_DISTANCE, 1)} m olmalı.", fromSpec = true,
                        ),
                    )
                    add(
                        Check(
                            "Hedefte bekleme", waitedAtTarget >= WAIT_MS,
                            "En uzun duruş ${s(waitedAtTarget)}; 5 s olmalı.", fromSpec = true,
                        ),
                    )
                    add(dockCheck())
                    add(chargeCheck())
                }
            }
        }
        return Result(task, direction, duration, end, frames, packets, checks)
    }

    private fun cameraCheck(now: Long): Check {
        val loss = maxOf(longestLoss, now - lastTracked)
        // Robotu tutan el marker'ı kısa süre kapatabilir.
        val limit = if (task == Task.INDICATOR) 5_000L else MAX_LOSS_MS
        val share = if (frames == 0) 0 else trackedFrames * 100 / frames
        return Check(
            "Kamera takibi", share >= MIN_TRACKED && loss <= limit && !referenceChanged,
            if (referenceChanged) {
                "İstasyon test sırasında görüş alanına girdi, ölçüm sıfırlandı. Baştan ikisi de görünmeli."
            } else {
                "Robotun ölçüldüğü kare: %$share (en az %$MIN_TRACKED). En uzun kayıp ${s(loss)}; sınır ${s(limit)}."
            },
            fromSpec = false,
        )
    }

    private fun linkCheck(now: Long, duration: Long): Check {
        val silence = maxOf(longestSilence, now - lastPacket)
        val rate = if (duration > 0) packets * 1000.0 / duration else 0.0
        return Check(
            "Robot bağlantısı", packets > 0 && silence <= LINK_TIMEOUT_MS,
            "$packets paket (${n(rate, 1)} Hz), en uzun sessizlik ${s(silence)}; sınır 2 s.", fromSpec = true,
        )
    }

    private fun boxCheck(now: Long): Check {
        val seen = boxSeenAt
        return Check(
            "İlaç kutusu", !boxFell && seen != null && now - seen <= BOX_MEMORY_MS,
            when {
                boxFell -> "Kutu robotun üstünde değil."
                seen == null -> "Kutunun marker'ı hiç görünmedi."
                else -> "Kutu en son ${s(elapsed(seen))} anında robotun üstünde görüldü."
            },
            fromSpec = true,
        )
    }

    private fun MutableList<Check>.balance(duration: Long) {
        add(Check("Süre", abs(duration - 30_000) <= 2_000, "${s(duration)} sürdü; 30 ± 2 s olmalı.", fromSpec = true))
        add(
            Check(
                "Yerinde kalma", firstPose != null && maxAway <= MAX_DRIFT,
                "En çok ${n(maxAway * 100, 0)} cm kaydı; sınır ${n(MAX_DRIFT * 100, 0)} cm.", fromSpec = false,
            ),
        )
    }

    private fun MutableList<Check>.guidance(now: Long) {
        if (isTurn) {
            val sign = if (direction == Direction.LEFT) 1 else -1
            val side = if (report.turned > 0) "sola" else "sağa"
            add(
                Check(
                    "Dönüş", abs(report.turned * sign - TURN_DEG) <= TURN_TOLERANCE,
                    "${n(abs(report.turned), 0)}° $side döndü; ${if (sign > 0) "sola" else "sağa"} " +
                        "${n(TURN_DEG, 0)} ± ${n(TURN_TOLERANCE, 0)}° olmalı.",
                    fromSpec = false,
                ),
            )
        } else {
            add(
                Check(
                    "Gidilen mesafe", away in MIN_DISTANCE..MAX_DISTANCE,
                    "Başlangıçtan bitişe ${n(away)} m; 0,8–1,2 m olmalı.", fromSpec = true,
                ),
            )
            val sign = if (direction == Direction.FORWARD) 1 else -1
            val off = abs(atan2(report.left, report.forward * sign)) * 180 / PI
            val moved = away >= MIN_MOVE
            add(
                Check(
                    "Yön", moved && off <= MAX_OFF_AXIS,
                    if (moved) {
                        "${direction!!.label} yönünden ${n(off, 0)}° saptı; sınır ${n(MAX_OFF_AXIS, 0)}°."
                    } else {
                        "Robot yön belirlenecek kadar gitmedi."
                    },
                    fromSpec = false,
                ),
            )
        }
        val still = stillFor(now)
        add(Check("Durma", still >= STOP_MS, "Sonunda ${s(still)} durdu; 3 s olmalı.", fromSpec = true))
    }

    private fun startCheck(): Check {
        val p = firstPose?.pose?.takeIf { it.toStation }
        val bearing = p?.let { abs(atan2(it.y, STATION_AHEAD - it.x)) * 180 / PI } ?: 0.0
        val distance = p?.let { hypot(it.x, it.y) } ?: 0.0
        return Check(
            "Başlangıç yeri",
            p != null && distance in MIN_START..MAX_START && bearing <= 45 && chargingAtStart != true,
            when {
                p == null -> "İstasyon görünmedi."
                chargingAtStart == true -> "Test başlarken robot zaten şarj oluyordu."
                else -> "Park yerine ${n(distance * 100, 0)} cm, eksenden ${n(bearing, 0)}°; " +
                    "${n(MIN_START * 100, 0)}–${n(MAX_START * 100, 0)} cm ve en çok 45° olmalı."
            },
            fromSpec = false,
        )
    }

    private fun dockCheck() = Check(
        "Yanaşma", dockedAt != null,
        dockedAt?.let { "Robot ${s(elapsed(it))} anında park yerine oturdu." } ?: "Robot park yerine oturmadı.",
        fromSpec = true,
    )

    private fun chargeCheck() = within("Şarjın başlaması", dockedAt, chargeOnAt, CHARGE_ON_MS, "Yanaştıktan", "başladı")

    private fun MutableList<Check>.indicator() {
        val started = chargingAtStart == true && firstPose?.toStation.let { it != null && it <= LEFT_DOCK }
        add(
            Check(
                "Başlangıçta şarj", started,
                if (started) "Robot istasyonda ve şarj oluyordu." else "Test, robot istasyonda şarj olurken başlatılmalı.",
                fromSpec = true,
            ),
        )
        add(within("Şarjın kesilmesi", leftDockAt, chargeOffAt, CHARGE_OFF_MS, "Ayrıldıktan", "kesildi"))
        add(within("Yeniden şarj", returnedAt, chargeOnAt, CHARGE_ON_MS, "Geri konduktan", "başladı"))
    }

    /** [from] olayından sonra şarj değişikliği [limit] içinde geldi mi. */
    private fun within(name: String, from: Long?, at: Long?, limit: Long, after: String, verb: String): Check {
        // Kamera yanaşmayı şarj bilgisinden biraz geç görebilir.
        val delay = if (from != null && at != null) maxOf(0, at - from) else null
        return Check(
            name, delay != null && delay <= limit,
            when {
                chargingAtStart == null -> "Robot şarj bilgisi göndermiyor."
                from == null -> "Kamera bu anı görmedi."
                delay == null -> "$after sonra şarj bilgisi değişmedi; sınır ${s(limit)}."
                else -> "$after ${s(delay)} sonra $verb; sınır ${s(limit)}."
            },
            fromSpec = true,
        )
    }

    companion object {
        // Şartname 5.2, 4.3, 7 ve 8
        const val MIN_DISTANCE = 0.8
        const val MAX_DISTANCE = 1.2
        const val STOP_MS = 3_000L
        const val WAIT_MS = 5_000L
        const val CHARGE_ON_MS = 5_000L
        const val CHARGE_OFF_MS = 2_000L

        // Uygulamanın kendi eşikleri
        const val MIN_TRACKED = 80
        const val MAX_LOSS_MS = 2_000L
        const val FALL_DEG = 45.0
        const val MAX_DRIFT = 0.10
        const val MAX_OFF_AXIS = 20.0
        const val MIN_MOVE = 0.1
        const val TURN_DEG = 90.0
        const val TURN_TOLERANCE = 20.0
        const val STILL_DISTANCE = 0.05
        const val STILL_ANGLE = 10.0
        const val LEFT_DOCK = 0.05
        const val MIN_START = 0.10
        const val MAX_START = 0.45
        const val BOX_MEMORY_MS = 3_000L
        const val BOX_OFF_FRAMES = 5
        const val SAMPLE_MS = 200L

        /** Park etmiş robotun ekseninden istasyon kulesinin ortasına. */
        private val STATION_AHEAD = Markers.STATION.forward
        private val TR = Locale.forLanguageTag("tr")

        private fun n(v: Double, digits: Int = 2) = String.format(TR, "%.${digits}f", v)
        private fun s(ms: Long) = n(ms / 1000.0, 1) + " s"
    }
}
