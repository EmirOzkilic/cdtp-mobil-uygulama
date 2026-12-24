package com.cdtp.mobil.robot

import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * DENGE robotunun (ESP32) durum verisini uygulamanın [Telemetry] paketine çevirir.
 * Kaynak: DENGE_ROBOTU/yazilim/robot_esp32/RobotWeb.cpp, makeState().
 *
 * Robot bugün batarya ve şarj yollamıyor. `batteryPercent` ve `charging` alanları gelirse
 * okunur, gelmezse boş kalır. Alan adları öneridir; simülatör aynı adları kullanır.
 */
object DengeState {

    /** Bu hızın (m/s) üstünde robot hareket ediyor sayılır. */
    const val MOVING_SPEED = 0.08

    /** Bu dönüş hızının (rad/s) üstünde robot dönüyor sayılır. */
    const val TURNING_RATE = 0.3

    fun classify(armed: Boolean, fault: String?, busy: Boolean, speed: Double, yawRate: Double): RobotState =
        when {
            fault != null -> RobotState.FAULT
            !armed -> RobotState.DISARMED
            abs(yawRate) > TURNING_RATE -> RobotState.TURNING
            busy || abs(speed) > MOVING_SPEED -> RobotState.MOVING
            else -> RobotState.BALANCE
        }

    /** Robot hata yokken "none" yazar; uygulama bunu null olarak taşır. */
    fun faultOrNull(text: String?): String? = text?.takeIf { it.isNotBlank() && it != "none" }

    /**
     * `GET /api/state` yanıtını okur. Uzun konsol metni (`log`) yanıtı yarıda
     * kesebiliyor (OKU_BENI, 18.12.2026); o durumda log'dan önceki kısım kullanılır.
     */
    fun parseJson(text: String): JSONObject =
        try {
            JSONObject(text)
        } catch (e: JSONException) {
            val cut = text.indexOf(",\"log\":")
            if (cut < 0) throw e
            JSONObject(text.substring(0, cut) + "}")
        }

    fun toTelemetry(json: JSONObject, seq: Long): Telemetry {
        // Eksik veya bozuk paket gerçek veri gibi gösterilmesin.
        if (!json.has("armed") || !json.has("pitch") || !json.has("fault")) {
            throw JSONException("eksik durum verisi")
        }
        val fault = faultOrNull(json.optString("fault"))
        return Telemetry(
            seq = seq,
            ms = json.optLong("timeMs"),
            battery = json.optDouble("batteryPercent").takeUnless { it.isNaN() }?.roundToInt()?.coerceIn(0, 100),
            charging = if (json.has("charging") && !json.isNull("charging")) json.optBoolean("charging") else null,
            tilt = json.getDouble("pitch"),
            state = classify(
                armed = json.getBoolean("armed"),
                fault = fault,
                busy = json.optBoolean("busy"),
                speed = json.optDouble("speed", 0.0),
                yawRate = json.optDouble("yawRate", 0.0),
            ),
            mode = json.optString("mode").ifBlank { null },
            fault = fault,
        )
    }
}
