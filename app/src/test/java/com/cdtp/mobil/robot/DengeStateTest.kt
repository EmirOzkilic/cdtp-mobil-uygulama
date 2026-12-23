package com.cdtp.mobil.robot

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DengeStateTest {

    /** Robotun /api/state yanıtının kısaltılmış hali; alan adları RobotWeb.cpp makeState() ile aynı. */
    private fun state(
        armed: Boolean = true,
        fault: String = "none",
        busy: Boolean = false,
        pitch: Double = -0.91,
        speed: Double = 0.001,
        yawRate: Double = 0.01,
        mode: String = "hold",
    ) = """{"armed":$armed,"calibrated":true,"calibrating":false,"busy":$busy,""" +
        """"pitch":$pitch,"pitchRef":-1.43,"distance":0.0,"speed":$speed,"yaw":3.2,"yawRate":$yawRate,""" +
        """"timeMs":425978,"mode":"$mode","fault":"$fault","logVersion":7,"api":{"version":1}}"""

    private fun parse(text: String, seq: Long = 0) = DengeState.toTelemetry(DengeState.parseJson(text), seq)

    @Test
    fun `robotun durum paketi telemetriye cevrilir`() {
        val t = parse(state(), seq = 5)
        assertEquals(5L, t.seq)
        assertEquals(425_978L, t.ms)
        assertEquals(-0.91, t.tilt, 1e-9)
        assertEquals(RobotState.BALANCE, t.state)
        assertEquals("hold", t.mode)
        assertNull(t.fault)
    }

    @Test
    fun `robot batarya olcmedigi icin batarya ve sarj bos kalir`() {
        val t = parse(state())
        assertNull(t.battery)
        assertNull(t.charging)
    }

    @Test
    fun `motorlar kapaliysa durum motorlar kapali olur`() {
        assertEquals(RobotState.DISARMED, parse(state(armed = false)).state)
    }

    @Test
    fun `hata varsa durum hata olur ve nedeni tasinir`() {
        val t = parse(state(fault = "tilt_limit"))
        assertEquals(RobotState.FAULT, t.state)
        assertEquals("tilt_limit", t.fault)
    }

    @Test
    fun `gorevdeki veya hizli giden robot hareket ediyor sayilir`() {
        assertEquals(RobotState.MOVING, parse(state(busy = true)).state)
        assertEquals(RobotState.MOVING, parse(state(speed = 0.12)).state)
    }

    @Test
    fun `hizli donen robot donuyor sayilir`() {
        assertEquals(RobotState.TURNING, parse(state(busy = true, yawRate = 0.6)).state)
    }

    @Test
    fun `yarida kesilen konsol metni paketi bozmaz`() {
        val cut = state().dropLast(1) + ""","log":"IMU hazir\nGainler: kil"""
        assertEquals(-0.91, parse(cut).tilt, 1e-9)
    }

    @Test(expected = JSONException::class)
    fun `eksik paket gercek veri gibi gosterilmez`() {
        parse("""{"timeMs":12,"mode":"hold"}""")
    }

    @Test
    fun `adres http on eki ve bolu ile de yazilabilir`() {
        val expected = "http://192.168.4.1/api/state?log=-1"
        assertEquals(expected, WifiRobotLink.stateUrl("192.168.4.1", -1))
        assertEquals(expected, WifiRobotLink.stateUrl(" http://192.168.4.1/ ", -1))
    }

    @Test
    fun `batarya ve sarj alanlari gelirse okunur gelmezse bos kalir`() {
        assertEquals(null, parse(state()).battery)
        assertEquals(null, parse(state()).charging)
        val full = parse(state().dropLast(1) + ""","charging":true,"batteryPercent":78.4}""")
        assertEquals(78, full.battery)
        assertEquals(true, full.charging)
        val missing = parse(state().dropLast(1) + ""","charging":false,"batteryPercent":null}""")
        assertEquals(null, missing.battery)
        assertEquals(false, missing.charging)
    }
}
