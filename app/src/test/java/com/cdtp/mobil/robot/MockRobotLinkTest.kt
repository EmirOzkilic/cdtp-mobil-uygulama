package com.cdtp.mobil.robot

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class MockRobotLinkTest {

    private fun link(s: Scenario) = MockRobotLink(s, Random(42))

    @Test
    fun `paketler saniyede bir gelir`() = runTest {
        val packets = link(Scenario.BALANCE_PASS).telemetry().take(5).toList()
        assertEquals(listOf(0L, 1000L, 2000L, 3000L, 4000L), packets.map { it.ms })
        assertEquals(4000L, testScheduler.currentTime)
    }

    @Test
    fun `statik denge 30 s boyunca 2 derecenin altinda kalir`() = runTest {
        val packets = link(Scenario.BALANCE_PASS).telemetry().take(31).toList()
        assertTrue(packets.all { abs(it.tilt) < 2.0 && it.state == RobotState.BALANCE })
    }

    @Test
    fun `dusen robot 12 s sonra yatar`() = runTest {
        val packets = link(Scenario.BALANCE_FALL).telemetry().take(15).toList()
        assertTrue(packets.filter { it.ms < 12_000 }.all { abs(it.tilt) < 2.0 })
        assertTrue(packets.filter { it.ms >= 12_000 }.all { it.tilt > 70 })
    }

    @Test
    fun `sarj yerlesmeden 3 s sonra baslar ve batarya artar`() = runTest {
        val packets = link(Scenario.CHARGE_PASS).telemetry().take(15).toList()
        assertEquals(5_000L, packets.first { it.state == RobotState.DOCKED }.ms)
        val firstCharging = packets.first { it.charging == true }
        assertEquals(8_000L, firstCharging.ms)
        assertTrue(packets.last().battery!! > firstCharging.battery!!)
    }

    @Test
    fun `gec sarj yerlesmeden 8 s sonra baslar`() = runTest {
        val packets = link(Scenario.CHARGE_LATE).telemetry().take(15).toList()
        assertEquals(13_000L, packets.first { it.charging == true }.ms)
    }

    @Test
    fun `kopmada 10 11 12 numarali paketler gelmez ama seq ilerler`() = runTest {
        val seqs = link(Scenario.LINK_DROP).telemetry().take(12).toList().map { it.seq }
        assertEquals((0L..9L) + listOf(13L, 14L), seqs)
    }

    @Test
    fun `paket kaybinda her 7 paketten biri duser`() = runTest {
        val seqs = link(Scenario.PACKET_LOSS).telemetry().take(12).toList().map { it.seq }
        assertFalse(6L in seqs)
        assertFalse(13L in seqs)
        assertEquals(12, seqs.size)
    }
}
