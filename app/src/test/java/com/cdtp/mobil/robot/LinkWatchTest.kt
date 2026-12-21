package com.cdtp.mobil.robot

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LinkWatchTest {

    private fun watched(s: Scenario) = MockRobotLink(s, Random(42)).telemetry().watchLink()

    /** Her durumu, telefona ulaştığı (sanal) zamanla birlikte kaydeder. */
    private fun TestScope.timeline(s: Scenario, count: Int) =
        watched(s).map { testScheduler.currentTime to it }.take(count)

    @Test
    fun `once bekler sonra baglanir`() = runTest {
        val states = watched(Scenario.BALANCE_PASS).take(2).toList()
        assertEquals(LinkState.Waiting, states[0])
        assertTrue(states[1] is LinkState.Live)
    }

    @Test
    fun `kopma son paketten 2_1 s sonra bildirilir ve baglanti geri gelir`() = runTest {
        // 0..9 arası 10 paket, sonra kopma, sonra 13. paket.
        val events = timeline(Scenario.LINK_DROP, count = 1 + 10 + 1 + 1).toList()
        val (lostAt, lost) = events[11]
        assertTrue(lost is LinkState.Lost)
        assertEquals(9L, (lost as LinkState.Lost).last.seq)
        assertEquals(9_000L + LINK_TIMEOUT_MS, lostAt)

        val (backAt, back) = events[12]
        assertEquals(13L, (back as LinkState.Live).last.seq)
        assertEquals(13_000L, backAt)
    }

    @Test
    fun `tek kayip paket kopma sayilmaz`() = runTest {
        val states = watched(Scenario.PACKET_LOSS)
            .takeWhile { !(it is LinkState.Live && it.last.seq >= 30) }
            .toList()
        assertTrue(states.none { it is LinkState.Lost })
    }
}
