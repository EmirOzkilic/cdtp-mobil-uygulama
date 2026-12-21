package com.cdtp.mobil.robot

import kotlinx.coroutines.flow.Flow

/**
 * Uygulamanın robota açılan tek kapısı.
 *
 * Sahte robot ([MockRobotLink]) ve ileride gerçek robot (BleRobotLink) bu arayüzü uygular.
 * Ekranlar hangisinin bağlı olduğunu bilmez; sahteden gerçeğe geçince ekran kodu değişmez.
 */
interface RobotLink {
    /**
     * Robottan gelen paketler. Toplamaya başlamak bağlanmak,
     * toplamayı bırakmak (coroutine iptali) bağlantıyı kesmek demektir.
     */
    fun telemetry(): Flow<Telemetry>
}
