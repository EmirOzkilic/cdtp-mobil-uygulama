package com.cdtp.mobil.robot

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WifiRobotLinkTest {

    private fun body(timeMs: Long, logVersion: Long = 3) =
        """{"armed":true,"busy":false,"pitch":0.5,"speed":0.0,"yawRate":0.0,""" +
            """"timeMs":$timeMs,"mode":"hold","fault":"none","logVersion":$logVersion}"""

    @Test
    fun `yarim saniyede bir sorgular`() = runTest {
        val link = WifiRobotLink("192.168.4.1", fetch = { body(timeMs = 1000) }, now = { testScheduler.currentTime })
        link.telemetry().take(3).toList()
        assertEquals(1_000L, testScheduler.currentTime)
    }

    @Test
    fun `yalniz durum adresini okur ve konsol metnini bir kez ister`() = runTest {
        val urls = mutableListOf<String>()
        val link = WifiRobotLink("192.168.4.1", fetch = { urls += it; body(timeMs = 1000, logVersion = 9) }, now = { testScheduler.currentTime })
        link.telemetry().take(3).toList()
        assertTrue(urls.all { it.startsWith("http://192.168.4.1/api/state?") })
        assertEquals(
            listOf("log=-1", "log=9", "log=9"),
            urls.map { it.substringAfter('?') },
        )
    }

    @Test
    fun `yavas yanit tempoyu bozmaz`() = runTest {
        val starts = mutableListOf<Long>()
        val link = WifiRobotLink(
            "192.168.4.1",
            fetch = { starts += testScheduler.currentTime; delay(300); body(timeMs = 1000) },
            now = { testScheduler.currentTime },
        )
        link.telemetry().take(4).toList()
        assertEquals(listOf(0L, 500L, 1000L, 1500L), starts)
    }

    @Test
    fun `takilan sorgu sonraki sorgulari bekletmez ve eski yanit atilir`() = runTest {
        // Robotun ara sıra yaptığı gibi: ilk sorgu 1,2 s takılıyor.
        var call = 0
        val link = WifiRobotLink(
            "192.168.4.1",
            fetch = { if (++call == 1) delay(1_200); body(timeMs = 1000) },
            now = { testScheduler.currentTime },
        )
        val arrivals = link.telemetry().map { testScheduler.currentTime to it.seq }.take(3).toList()
        // Sonraki sorgular zamanında gelir; 1200 ms'de gelen eski 0 numaralı yanıt gösterilmez.
        assertEquals(listOf(500L to 1L, 1_000L to 2L, 1_500L to 3L), arrivals)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `ayni anda en fazla iki sorgu acik kalir`() = runTest {
        val starts = mutableListOf<Long>()
        val link = WifiRobotLink(
            "192.168.4.1",
            fetch = { starts += testScheduler.currentTime; delay(10_000); body(timeMs = 1000) },
            now = { testScheduler.currentTime },
        )
        backgroundScope.launch { link.telemetry().collect {} }
        testScheduler.advanceTimeBy(2_100)
        testScheduler.runCurrent()
        assertEquals(listOf(0L, 500L), starts)
    }

    @Test
    fun `yanit gelmeyen sorgu kayip paket olarak seq atlatir`() = runTest {
        var call = 0
        val link = WifiRobotLink("192.168.4.1", fetch = {
            call++
            if (call == 2 || call == 3) throw IOException("zaman aşımı")
            body(timeMs = call * 500L)
        }, now = { testScheduler.currentTime })
        val seqs = link.telemetry().take(3).toList().map { it.seq }
        assertEquals(listOf(0L, 3L, 4L), seqs)
    }

    @Test
    fun `bozuk yanit da kayip sayilir`() = runTest {
        var call = 0
        val link = WifiRobotLink("192.168.4.1", fetch = {
            call++
            if (call == 1) "<html>hata</html>" else body(timeMs = 1000)
        }, now = { testScheduler.currentTime })
        assertEquals(1L, link.telemetry().take(1).toList().single().seq)
    }
}
