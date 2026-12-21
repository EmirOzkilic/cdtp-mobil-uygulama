package com.cdtp.mobil.robot

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Sahte robotun oynayacağı senaryolar. Final testlerini ve olası hataları taklit eder. */
enum class Scenario(val label: String) {
    BALANCE_PASS("Statik denge · geçer"),
    BALANCE_FALL("Statik denge · 12. s'de düşer"),
    GUIDANCE("Yönlendirme · ileri, dur, geri"),
    CHARGE_PASS("Şarj · yerleşince 3 s'de başlar"),
    CHARGE_LATE("Şarj · yerleşince 8 s'de başlar"),
    LINK_DROP("Bağlantı · 10. s'de 3 s kopar"),
    PACKET_LOSS("Paket kaybı · her 7. paket"),
}

/**
 * Robot olmadan uygulamayı geliştirmek için sahte robot.
 * Gerçek robot gibi saniyede bir paket üretir; [scenario] neyin olacağını belirler.
 *
 * Kopma ve kayıp senaryolarında robot paket üretmeye (ve seq artırmaya) devam eder
 * ama paket telefona ulaşmaz. Gerçek BLE kopmasında da olan budur.
 */
class MockRobotLink(
    private val scenario: Scenario,
    private val random: Random = Random.Default,
) : RobotLink {

    override fun telemetry(): Flow<Telemetry> = flow {
        var battery = START_BATTERY
        var seq = 0L
        var ms = 0L
        while (true) {
            val frame = frameAt(seconds = ms / 1000.0)
            // Gösterim için hızlandırılmış: gerçek şarj bundan çok yavaştır.
            battery = (battery + if (frame.charging) 0.5 else -0.05).coerceIn(0.0, 100.0)
            if (!frame.dropped) {
                emit(Telemetry(seq, ms, battery.roundToInt(), frame.charging, frame.tilt, frame.state))
            }
            seq++
            ms += PERIOD_MS
            delay(PERIOD_MS)
        }
    }

    private class Frame(
        val tilt: Double,
        val state: RobotState,
        val charging: Boolean = false,
        val dropped: Boolean = false,
    )

    private fun frameAt(seconds: Double): Frame {
        // Dengede duran robot hiç tam dik durmaz: küçük bir salınım ve sensör gürültüsü.
        val wobble = 1.5 * sin(seconds * 0.8) + random.nextDouble(-0.2, 0.2)
        return when (scenario) {
            Scenario.BALANCE_PASS -> Frame(wobble, RobotState.BALANCE)

            Scenario.BALANCE_FALL ->
                if (seconds < 12) Frame(wobble, RobotState.BALANCE)
                else Frame(FALLEN_TILT + random.nextDouble(-1.0, 1.0), RobotState.RECOVERING)

            // Öne gitmek için gövde öne eğilir, geri gitmek için arkaya.
            Scenario.GUIDANCE -> when {
                seconds < 3 -> Frame(wobble, RobotState.BALANCE)
                seconds < 6 -> Frame(3.0 + wobble / 3, RobotState.MOVING)
                seconds < 9 -> Frame(wobble, RobotState.BALANCE)
                seconds < 12 -> Frame(-3.0 + wobble / 3, RobotState.MOVING)
                else -> Frame(wobble, RobotState.BALANCE)
            }

            Scenario.CHARGE_PASS -> docking(seconds, wobble, chargeAfter = 3)
            Scenario.CHARGE_LATE -> docking(seconds, wobble, chargeAfter = 8)

            Scenario.LINK_DROP -> Frame(wobble, RobotState.BALANCE, dropped = seconds >= 10 && seconds < 13)

            Scenario.PACKET_LOSS -> Frame(wobble, RobotState.BALANCE, dropped = seconds.toLong() % 7 == 6L)
        }
    }

    /** 5 s istasyona yaklaşır, sonra yaslanır; şarj [chargeAfter] saniye sonra başlar. */
    private fun docking(seconds: Double, wobble: Double, chargeAfter: Int): Frame =
        if (seconds < DOCK_AT_S) Frame(wobble, RobotState.MOVING)
        else Frame(DOCKED_TILT, RobotState.DOCKED, charging = seconds >= DOCK_AT_S + chargeAfter)

    companion object {
        const val PERIOD_MS = 1_000L
        const val DOCK_AT_S = 5
        const val DOCKED_TILT = 8.0
        private const val START_BATTERY = 78.0
        private const val FALLEN_TILT = 75.0
    }
}
