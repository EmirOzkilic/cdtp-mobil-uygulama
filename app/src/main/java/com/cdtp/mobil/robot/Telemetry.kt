package com.cdtp.mobil.robot

/**
 * Robotun saniyede bir (1 Hz) telefona gönderdiği paket.
 * Alanlar ekipte anlaşılan mesaj formatıyla (CDTP-3) birebir aynıdır:
 * {"seq":42,"ms":125300,"bat":78,"chg":1,"tilt":1.4,"st":"BAL"}
 */
data class Telemetry(
    /** Sıra numarası. Arada atlama varsa paket kaybolmuştur. */
    val seq: Long,
    /** Robot açıldığından beri geçen süre (ms). */
    val ms: Long,
    /** Batarya yüzdesi. */
    val battery: Int,
    /** Şarj kartının CHG/STAT sinyali: şarj gerçekten oluyor mu. */
    val charging: Boolean,
    /** Gövde eğim açısı (derece). İstasyona yaslanınca sabit bir açıya oturur. */
    val tilt: Double,
    val state: RobotState,
)

/** [code] mesajdaki "st" alanının değeridir. */
enum class RobotState(val code: String, val label: String) {
    BALANCE("BAL", "Dengede"),
    MOVING("MOV", "Hareket ediyor"),
    TURNING("TURN", "Dönüyor"),
    RECOVERING("REC", "Toparlanıyor"),
    DOCKED("DOCK", "İstasyonda"),
}
