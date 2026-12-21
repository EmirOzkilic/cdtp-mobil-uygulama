package com.cdtp.mobil.robot

/**
 * Robottan telefona gelen tek paket. Ekranlar yalnız bunu görür; paketin
 * sahte robottan, kayıttan ya da Wi-Fi'deki gerçek robottan gelmesi fark etmez.
 *
 * Alanlar ekipte anlaşılan mesaj formatına (CDTP-3) dayanır:
 * {"seq":42,"ms":125300,"bat":78,"chg":1,"tilt":1.4,"st":"BAL"}
 * Gerçek robot bugün batarya ölçmüyor; o yüzden [battery] ve [charging] boş olabilir.
 */
data class Telemetry(
    /** Sıra numarası. Arada atlama varsa paket kaybolmuştur. */
    val seq: Long,
    /** Robot açıldığından beri geçen süre (ms). */
    val ms: Long,
    /** Batarya yüzdesi. null: robot ölçmüyor. */
    val battery: Int?,
    /** Şarj kartının CHG/STAT sinyali: şarj gerçekten oluyor mu. null: robot ölçmüyor. */
    val charging: Boolean?,
    /** Gövde eğim açısı (derece). İstasyona yaslanınca sabit bir açıya oturur. */
    val tilt: Double,
    val state: RobotState,
    /** Robotun kontrol modu: hold, balance, glove, drive. Sahte robotta yok. */
    val mode: String? = null,
    /** Robotun bildirdiği hata nedeni; hata yoksa null. */
    val fault: String? = null,
)

/** [code] mesajdaki "st" alanının değeridir. */
enum class RobotState(val code: String, val label: String) {
    BALANCE("BAL", "Dengede"),
    MOVING("MOV", "Hareket ediyor"),
    TURNING("TURN", "Dönüyor"),
    RECOVERING("REC", "Toparlanıyor"),
    DOCKED("DOCK", "İstasyonda"),
    DISARMED("OFF", "Motorlar kapalı"),
    FAULT("ERR", "Hata"),
}
