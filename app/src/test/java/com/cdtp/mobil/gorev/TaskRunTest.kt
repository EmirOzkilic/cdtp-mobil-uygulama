package com.cdtp.mobil.gorev

import com.cdtp.mobil.kamera.Motion
import com.cdtp.mobil.kamera.MotionReport
import com.cdtp.mobil.kamera.Pose
import com.cdtp.mobil.robot.RobotState
import com.cdtp.mobil.robot.Telemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import kotlin.math.abs

class TaskRunTest {
    /** Bir andaki dünya. [x]: park yerine göre, istasyona doğru artı; robotun önü -x. */
    private data class World(
        val x: Double = -1.3, val y: Double = 0.0, val turned: Double = 0.0, val tilt: Double = 1.0,
        val charging: Boolean? = false, val box: Boolean? = true, val seen: Boolean = true, val link: Boolean = true,
        val state: RobotState = RobotState.BALANCE, val station: Boolean = true, val measured: Boolean = true,
    )

    /** 10 kare/s, 2 paket/s. [end] saniyede kullanıcı bitirir. */
    private fun play(task: Task, direction: Direction? = null, end: Double = 400.0, world: (Double) -> World): Pair<Result, TaskRun> {
        val run = TaskRun(task, direction, 1_000)
        val from = world(0.0)
        for (i in 0..4000) {
            val now = 1_000L + i * 100
            val w = world(i / 10.0)
            if (w.link && i % 5 == 0) {
                run.onPacket(now, Telemetry(i / 5L, now, null, w.charging, w.tilt, w.state))
            }
            val d = abs(w.x)
            // MotionTracker gibi: yazı 0,3 s geriden gelir.
            val docked = world(maxOf(0.0, i / 10.0 - 0.3)).let { it.station && abs(it.x) < 0.03 }
            val report = MotionReport(
                motion = if (!w.measured) Motion.UNKNOWN else if (docked) Motion.DOCKED else Motion.STILL,
                forward = from.x - w.x, left = from.y - w.y, turned = w.turned,
                toStation = d.takeIf { w.station }, pose = Pose(w.x, w.y, w.turned, w.station),
            )
            run.onFrame(now, w.seen, report, w.box)
            val e = run.check(now) ?: End.USER.takeIf { i / 10.0 >= end } ?: continue
            return run.finish(now, e) to run
        }
        error("test bitmedi")
    }

    private fun Result.failed() = checks.filter { !it.passed }.map { it.name }

    /** [from]-[to] arası [a]'dan [b]'ye düzgün geçiş. */
    private fun ramp(t: Double, from: Double, to: Double, a: Double, b: Double) =
        a + (b - a) * ((t - from) / (to - from)).coerceIn(0.0, 1.0)

    @Test
    fun `statik denge 30 saniyede kendiliginden gecer`() {
        val (r, run) = play(Task.BALANCE) { World() }
        assertEquals(emptyList<String>(), r.failed())
        assertEquals(End.COMPLETE, r.end)
        assertEquals(5, r.points)
        assertTrue(run.samples.size in 145..155)
    }

    @Test
    fun `erken biten denge kalir`() {
        assertEquals(listOf("Süre"), play(Task.BALANCE, end = 6.3) { World() }.first.failed())
        assertTrue(play(Task.BALANCE, end = 28.5) { World() }.first.passed)
    }

    @Test
    fun `denge olcutleri tek tek kaldirir`() {
        fun one(w: (Double) -> World) = play(Task.BALANCE, world = w).first.failed()
        assertEquals(listOf("İlaç kutusu"), one { World(box = if (it > 20) false else true) })
        assertEquals(listOf("İlaç kutusu"), one { World(box = null) })
        assertEquals(listOf("İlaç kutusu"), one { World(box = if (it > 25) null else true) })
        assertEquals(listOf("Denge"), one { World(tilt = if (it > 5 && it < 7) -50.0 else 0.0) })
        assertEquals(listOf("Denge"), one { World(state = RobotState.DISARMED) })
        assertEquals(listOf("Yerinde kalma"), one { World(x = ramp(it, 5.0, 10.0, -1.3, -1.45)) })
        assertEquals(listOf("Robot bağlantısı"), one { World(link = it < 5 || it > 8) })
        assertEquals(listOf("Kamera takibi"), one { World(seen = it < 5 || it > 7.5) })
        assertEquals(listOf("Kamera takibi"), one { World(station = it > 10) })
    }

    @Test
    fun `hareket olculemiyorsa denge gecmis sayilmaz`() {
        // Kare hızı çok düşükken robot görülür ama MotionTracker ölçüme başlayamaz.
        assertEquals(listOf("Kamera takibi", "Yerinde kalma"), play(Task.BALANCE) { World(measured = false) }.first.failed())
    }

    @Test
    fun `bir kopuk kare ve tek kacan paket kaldirmaz`() {
        assertTrue(play(Task.BALANCE) { World(seen = it < 5 || it > 6.5, box = if (it in 5.0..6.5) null else true) }.first.passed)
        // Kutu marker'ının tek karede yanlış okunması düşme değildir.
        assertTrue(play(Task.BALANCE) { World(box = it != 9.0) }.first.passed)
    }

    @Test
    fun `ileri gidip duran robot gecer`() {
        val (r, _) = play(Task.GUIDANCE, Direction.FORWARD) { World(x = ramp(it, 2.0, 5.0, -0.5, -1.5)) }
        assertEquals(emptyList<String>(), r.failed())
        assertEquals(End.COMPLETE, r.end)
    }

    @Test
    fun `yonlendirmede ters yon mesafe ve sapma`() {
        val back = { t: Double -> World(x = ramp(t, 2.0, 5.0, -1.5, -0.5)) }
        assertEquals(listOf("Yön"), play(Task.GUIDANCE, Direction.FORWARD, world = back).first.failed())
        assertTrue(play(Task.GUIDANCE, Direction.BACKWARD, world = back).first.passed)
        assertEquals(
            listOf("Gidilen mesafe"),
            play(Task.GUIDANCE, Direction.FORWARD) { World(x = ramp(it, 2.0, 5.0, -0.5, -1.8)) }.first.failed(),
        )
        assertEquals(
            listOf("Gidilen mesafe", "Durma"),
            play(Task.GUIDANCE, Direction.FORWARD, end = 4.0) { World(x = ramp(it, 1.0, 8.0, -0.5, -1.7)) }.first.failed(),
        )
        assertEquals(
            listOf("Yön"),
            play(Task.GUIDANCE, Direction.FORWARD) {
                World(x = ramp(it, 2.0, 5.0, -0.5, -1.2), y = ramp(it, 2.0, 5.0, 0.0, 0.5))
            }.first.failed(),
        )
    }

    @Test
    fun `iki parcali ilerleme arada bitmez`() {
        // Robotun "forward" komutu 0,5 m'liktir; ikisinin arasında 4 s duruyor.
        val (r, _) = play(Task.GUIDANCE, Direction.FORWARD) {
            World(x = if (it < 7) ramp(it, 1.0, 3.0, -0.5, -1.0) else ramp(it, 7.0, 9.0, -1.0, -1.5))
        }
        assertTrue(r.passed)
        assertTrue(r.durationMs > 11_000)
    }

    @Test
    fun `donus yonu ve acisi`() {
        fun turn(d: Direction, deg: Double) = play(Task.GUIDANCE, d) { World(turned = ramp(it, 1.0, 3.0, 0.0, deg)) }.first
        assertTrue(turn(Direction.LEFT, 88.0).passed)
        assertTrue(turn(Direction.RIGHT, -95.0).passed)
        assertEquals(listOf("Dönüş"), turn(Direction.LEFT, -90.0).failed())
        assertEquals(listOf("Dönüş"), turn(Direction.LEFT, 130.0).failed())
    }

    private fun docking(t: Double, charge: Double) = World(
        x = ramp(t, 1.0, 5.0, -0.35, 0.0), charging = t >= charge,
        state = if (t > 5.5) RobotState.DISARMED else RobotState.BALANCE, tilt = if (t > 5) -5.0 else 0.0,
    )

    @Test
    fun `yanasma ve sarj`() {
        val (r, _) = play(Task.CHARGING) { docking(it, charge = 7.0) }
        assertEquals(emptyList<String>(), r.failed())
        assertEquals(listOf("Şarjın başlaması"), play(Task.CHARGING) { docking(it, charge = 11.0) }.first.failed())
        assertEquals(listOf("Şarjın başlaması"), play(Task.CHARGING) { docking(it, 7.0).copy(charging = null) }.first.failed())
        // Uzaktan ve zaten şarjdayken başlatma sayılmaz.
        assertEquals(listOf("Başlangıç yeri"), play(Task.CHARGING) { t -> docking(t, 7.0).let { it.copy(x = it.x * 3) } }.first.failed())
        assertEquals(
            listOf("Başlangıç yeri", "Şarjın başlaması"), play(Task.CHARGING) { docking(it, charge = 0.0) }.first.failed(),
        )
    }

    @Test
    fun `yanasamayan robot sure dolunca kalir`() {
        val (r, _) = play(Task.CHARGING) { World(x = -0.35) }
        assertEquals(End.TIMEOUT, r.end)
        assertEquals(listOf("Yanaşma", "Şarjın başlaması"), r.failed())
    }

    private fun pulled(t: Double, off: Double, on: Double) = World(
        x = if (t < 5) 0.0 else if (t < 10) -0.35 else 0.0, charging = t < off || t >= on, state = RobotState.DISARMED,
    )

    @Test
    fun `cekilince sarj kesilir geri konunca baslar`() {
        assertEquals(emptyList<String>(), play(Task.INDICATOR) { pulled(it, 6.0, 12.0) }.first.failed())
        assertEquals(listOf("Şarjın kesilmesi"), play(Task.INDICATOR) { pulled(it, 8.0, 12.0) }.first.failed())
        assertEquals(listOf("Yeniden şarj"), play(Task.INDICATOR) { pulled(it, 6.0, 16.0) }.first.failed())
        assertEquals(
            listOf("Başlangıçta şarj", "Şarjın kesilmesi", "Yeniden şarj"),
            play(Task.INDICATOR) { World(x = -0.4) }.first.failed(),
        )
    }

    private fun mission(t: Double, wait: Double): World {
        val back = 6.0 + wait
        return World(
            x = if (t < back) ramp(t, 2.0, 6.0, -0.4, -1.4) else ramp(t, back, back + 5, -1.4, 0.0),
            charging = t >= back + 7, state = if (t > back + 6) RobotState.DISARMED else RobotState.BALANCE,
        )
    }

    @Test
    fun `butunlesik gorev`() {
        assertEquals(emptyList<String>(), play(Task.INTEGRATED) { mission(it, wait = 6.0) }.first.failed())
        assertEquals(listOf("Hedefte bekleme"), play(Task.INTEGRATED) { mission(it, wait = 3.0) }.first.failed())
        assertEquals(
            listOf("İlaç kutusu"),
            play(Task.INTEGRATED) { mission(it, wait = 6.0).copy(box = if (it > 8) false else true) }.first.failed(),
        )
    }

    private class TestSigner : Signer {
        private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        override val publicKey: ByteArray = pair.public.encoded
        override fun sign(data: ByteArray): ByteArray =
            Signature.getInstance(Record.ALGORITHM).run { initSign(pair.private); update(data); sign() }
    }

    @Test
    fun `kayit sonradan degistirilemez`() {
        val mine = TestSigner()
        val (r, run) = play(Task.BALANCE, end = 6.0) { World() }
        fun write(s: Signer) = Record.write(r, run.samples, "2026-12-24T12:00:00+03:00", "192.168.4.1", false, s)
        val text = write(mine)
        assertEquals(Verdict.ORIGINAL, Record.verify(text, mine.publicKey))
        val forged = text.replace("\\\"gecti\\\":false", "\\\"gecti\\\":true")
        assertTrue(forged != text)
        assertEquals(Verdict.CHANGED, Record.verify(forged, mine.publicKey))
        // Özet yeniden hesaplansa da imza tutmaz.
        val body = org.json.JSONObject(forged)
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(body.getString("kayit").toByteArray())
        body.put("sha256", sha.joinToString("") { "%02x".format(it) })
        assertEquals(Verdict.CHANGED, Record.verify(body.toString(), mine.publicKey))
        assertEquals(Verdict.OTHER_PHONE, Record.verify(write(TestSigner()), mine.publicKey))
        assertEquals(Verdict.NOT_A_RECORD, Record.verify("merhaba", mine.publicKey))

        val saved = Record.read(text)!!
        assertFalse(saved.passed)
        assertEquals(r.checks, saved.checks)
        assertNull(Record.read("{}"))
    }
}
