package com.cdtp.mobil.robot

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Robotun gerçek bir kaydını tekrar oynatır. Robot ve Wi-Fi olmadan gerçek veriyle
 * çalışmak içindir.
 *
 * Kayıtlar DENGE_ROBOTU/olcumler altındaki 200 Hz CSV dosyalarıdır. Varsayılan
 * kayıt balance-08: kalıcı gainlerle 6 s'lik denge denemesi. Oynatma
 * [periodMs] aralıkla örnekler (varsayılan 10 Hz, robotun Wi-Fi yayını gibi)
 * ve kayıt bitince başa döner.
 */
class ReplayRobotLink(
    private val samples: List<Sample>,
    private val periodMs: Long = PERIOD_MS,
) : RobotLink {

    /** CSV'nin bir satırı; yalnız uygulamanın kullandığı sütunlar. */
    data class Sample(
        val timeUs: Long,
        val armed: Boolean,
        /** 0: hata yok. */
        val fault: Int,
        val pitchDeg: Double,
        val speedMps: Double,
        val yawRateDegS: Double,
    )

    init {
        require(samples.size >= 2) { "kayıt boş" }
    }

    override fun telemetry(): Flow<Telemetry> = flow {
        val start = samples.first().timeUs
        val lengthUs = samples.last().timeUs - start
        var seq = 0L
        var loop = 0L
        var index = 0
        while (true) {
            val s = samples[index]
            val fault = if (s.fault != 0) "kod ${s.fault}" else null
            emit(
                Telemetry(
                    seq = seq,
                    ms = (loop * lengthUs + s.timeUs - start) / 1000,
                    battery = null,
                    charging = null,
                    tilt = s.pitchDeg,
                    state = DengeState.classify(
                        armed = s.armed,
                        fault = fault,
                        busy = false,
                        speed = s.speedMps,
                        yawRate = Math.toRadians(s.yawRateDegS),
                    ),
                    fault = fault,
                ),
            )
            seq++
            // Bir sonraki örnek: periodMs kadar sonraki ilk satır.
            val target = s.timeUs + periodMs * 1000
            while (index < samples.size && samples[index].timeUs < target) index++
            if (index >= samples.size) {
                index = 0
                loop++
            }
            delay(periodMs)
        }
    }

    companion object {
        const val PERIOD_MS = 100L
        const val DEFAULT_ASSET = "balance-08.csv"

        /** Robotun CSV kaydını okur; sütunları başlık satırındaki adlarla bulur. */
        fun parseCsv(lines: Sequence<String>): List<Sample> {
            val iterator = lines.iterator()
            require(iterator.hasNext()) { "kayıt boş" }
            val header = iterator.next().trim().split(',')
            fun col(name: String): Int = header.indexOf(name).also {
                require(it >= 0) { "kayıtta '$name' sütunu yok" }
            }
            val time = col("time_us")
            val armed = col("armed")
            val fault = col("fault")
            val pitch = col("pitch_deg")
            val speed = col("speed_mps")
            val yawRate = col("yaw_rate_deg_s")
            val result = ArrayList<Sample>()
            for (line in iterator) {
                if (line.isBlank()) continue
                val f = line.trim().split(',')
                result += Sample(
                    timeUs = f[time].toLong(),
                    armed = f[armed] == "1",
                    fault = f[fault].toInt(),
                    pitchDeg = f[pitch].toDouble(),
                    speedMps = f[speed].toDouble(),
                    yawRateDegS = f[yawRate].toDouble(),
                )
            }
            return result
        }
    }
}
