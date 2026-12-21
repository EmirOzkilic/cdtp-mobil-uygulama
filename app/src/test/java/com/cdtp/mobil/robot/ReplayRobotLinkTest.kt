package com.cdtp.mobil.robot

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReplayRobotLinkTest {

    private val header = "time_us,sequence,armed,imu_ready,calibrated,fault,countL,countR,pitch_deg," +
        "pitch_ref_deg,pitch_rate_deg_s,gyro_deg_s,speed_mps,yaw_rate_deg_s,left_duty,right_duty"

    /** 200 Hz'lik 1 s'lik sahte kayıt: pitch her satırda 0.01° artar. */
    private fun recording(rows: Int = 200, armed: Int = 1, fault: Int = 0): List<ReplayRobotLink.Sample> {
        val lines = listOf(header) + (0 until rows).map { i ->
            "${1_000_000 + i * 5_000L},$i,$armed,1,1,$fault,0,0,${i / 100.0},0,0,0,0.001,0.4,0.01,0.01"
        }
        return ReplayRobotLink.parseCsv(lines.asSequence())
    }

    @Test
    fun `kayit sutun adlariyla okunur`() {
        val samples = recording()
        assertEquals(200, samples.size)
        assertEquals(1.99, samples.last().pitchDeg, 1e-9)
        assertTrue(samples.all { it.armed && it.fault == 0 })
    }

    @Test
    fun `kayit 10 Hz oynatilir ve sure kayittaki zamandan gelir`() = runTest {
        val packets = ReplayRobotLink(recording()).telemetry().take(4).toList()
        assertEquals(listOf(0L, 100L, 200L, 300L), packets.map { it.ms })
        assertEquals(listOf(0.0, 0.2, 0.4, 0.6), packets.map { it.tilt })
        assertTrue(packets.all { it.state == RobotState.BALANCE && it.battery == null })
    }

    @Test
    fun `kayit bitince basa doner ve sure ilerlemeye devam eder`() = runTest {
        val packets = ReplayRobotLink(recording()).telemetry().take(12).toList()
        assertEquals(0.0, packets[10].tilt, 1e-9)
        assertTrue(packets.zipWithNext().all { (a, b) -> b.ms > a.ms })
        assertEquals((0L..11L).toList(), packets.map { it.seq })
    }

    @Test
    fun `hata kodlu kayit hata olarak gosterilir`() = runTest {
        val packet = ReplayRobotLink(recording(fault = 2)).telemetry().take(1).toList().single()
        assertEquals(RobotState.FAULT, packet.state)
    }

    @Test
    fun `uygulamadaki balance-08 kaydi okunur ve robot hep dengede`() {
        val file = File("src/main/assets/${ReplayRobotLink.DEFAULT_ASSET}")
        val samples = file.bufferedReader().useLines { ReplayRobotLink.parseCsv(it) }
        assertEquals(1200, samples.size)
        assertTrue(samples.all { it.armed && it.fault == 0 && kotlin.math.abs(it.pitchDeg) < 3 })
    }
}
