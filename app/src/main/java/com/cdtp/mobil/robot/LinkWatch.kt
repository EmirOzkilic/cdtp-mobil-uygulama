package com.cdtp.mobil.robot

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest

sealed interface LinkState {
    /** Bağlanıldı ama henüz ilk paket gelmedi. */
    data object Waiting : LinkState

    data class Live(val last: Telemetry) : LinkState

    /** [LINK_TIMEOUT_MS] boyunca paket gelmedi; [last] son bilinen değerlerdir. */
    data class Lost(val last: Telemetry) : LinkState
}

/**
 * Şartname: bağlantı 2 s'den uzun kopmamalı. 1 Hz'de tek kayıp paket tam 2 s'lik
 * boşluk yaratır; bunu kopma saymamak için radyo gecikmesine 100 ms pay bırakıldı.
 */
const val LINK_TIMEOUT_MS = 2_100L

/**
 * Bağlantı bekçisi. Her pakette [LinkState.Live] verir ve sayacı sıfırlar;
 * [timeoutMs] boyunca yeni paket gelmezse [LinkState.Lost] verir.
 * Kaynaktan bağımsızdır: sahte robotla da gerçek BLE ile de aynı çalışır.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<Telemetry>.watchLink(timeoutMs: Long = LINK_TIMEOUT_MS): Flow<LinkState> =
    transformLatest<Telemetry, LinkState> { packet ->
        emit(LinkState.Live(packet))
        delay(timeoutMs) // yeni paket gelirse transformLatest bu bekleyişi iptal eder
        emit(LinkState.Lost(packet))
    }.onStart { emit(LinkState.Waiting) }
