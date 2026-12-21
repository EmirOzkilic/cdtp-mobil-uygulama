package com.cdtp.mobil.robot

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
        val link = WifiRobotLink("192.168.4.1", fetch = { body(timeMs = 1000) })
        link.telemetry().take(3).toList()
        assertEquals(1_000L, testScheduler.currentTime)
    }

    @Test
    fun `yalniz durum adresini okur ve konsol metnini bir kez ister`() = runTest {
        val urls = mutableListOf<String>()
        val link = WifiRobotLink("192.168.4.1", fetch = { urls += it; body(timeMs = 1000, logVersion = 9) })
        link.telemetry().take(3).toList()
        assertTrue(urls.all { it.startsWith("http://192.168.4.1/api/state?") })
        assertEquals(
            listOf("log=-1", "log=9", "log=9"),
            urls.map { it.substringAfter('?') },
        )
    }

    @Test
    fun `yanit gelmeyen sorgu kayip paket olarak seq atlatir`() = runTest {
        var call = 0
        val link = WifiRobotLink("192.168.4.1", fetch = {
            call++
            if (call == 2 || call == 3) throw IOException("zaman aşımı")
            body(timeMs = call * 500L)
        })
        val seqs = link.telemetry().take(3).toList().map { it.seq }
        assertEquals(listOf(0L, 3L, 4L), seqs)
    }

    @Test
    fun `bozuk yanit da kayip sayilir`() = runTest {
        var call = 0
        val link = WifiRobotLink("192.168.4.1", fetch = {
            call++
            if (call == 1) "<html>hata</html>" else body(timeMs = 1000)
        })
        assertEquals(1L, link.telemetry().take(1).toList().single().seq)
    }
}
