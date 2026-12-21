package com.cdtp.mobil.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cdtp.mobil.robot.LinkState
import com.cdtp.mobil.robot.MockRobotLink
import com.cdtp.mobil.robot.RobotLink
import com.cdtp.mobil.robot.Scenario
import com.cdtp.mobil.robot.WifiRobotLink
import com.cdtp.mobil.robot.watchLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Verinin nereden geldiği. */
enum class Source(val label: String, val rate: String) {
    MOCK("Sahte robot", "1 Hz"),
    RECORDING("Gerçek kayıt · balance-08", "10 Hz"),
    WIFI("Gerçek robot · Wi-Fi", "2 Hz"),
}

/** Bağlanırken seçilenler: kaynak, sahte robotun senaryosu, gerçek robotun adresi. */
data class LinkChoice(val source: Source, val scenario: Scenario, val address: String)

data class DashboardState(
    val source: Source = Source.MOCK,
    val scenario: Scenario = Scenario.BALANCE_PASS,
    val address: String = WifiRobotLink.DEFAULT_ADDRESS,
    val running: Boolean = false,
    val link: LinkState = LinkState.Waiting,
    /** seq atlamalarından sayılan kayıp paket sayısı. */
    val lostPackets: Long = 0,
    /** 2 s'yi aşan kopma sayısı. */
    val dropouts: Int = 0,
    /** Bağlanamıyorsa son hatanın kısa metni; paket gelince silinir. Telefonda tanı için. */
    val lastError: String? = null,
)

/**
 * Robot kaynağı dışarıdan verilir; ekran hangi kaynağın bağlı olduğunu bilmez.
 * [linkFor]'un ikinci parametresi, kaynağın hatalarını ekrana iletmek içindir.
 */
class DashboardViewModel(
    private val linkFor: (LinkChoice, onError: (Exception) -> Unit) -> RobotLink =
        { choice, _ -> MockRobotLink(choice.scenario) },
) : ViewModel() {

    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state.asStateFlow()

    private var job: Job? = null

    fun selectSource(source: Source) {
        _state.update { it.copy(source = source) }
        if (_state.value.running) start()
    }

    fun selectScenario(scenario: Scenario) {
        _state.update { it.copy(scenario = scenario) }
        if (_state.value.running) start()
    }

    /** Adres yalnız bir sonraki bağlanmada kullanılır; yazarken bağlantı bozulmaz. */
    fun setAddress(address: String) {
        _state.update { it.copy(address = address) }
    }

    fun start() {
        job?.cancel()
        _state.update {
            it.copy(running = true, link = LinkState.Waiting, lostPackets = 0, dropouts = 0, lastError = null)
        }
        val choice = _state.value.let { LinkChoice(it.source, it.scenario, it.address) }
        var lastSeq: Long? = null
        job = viewModelScope.launch {
            val onError: (Exception) -> Unit = { e ->
                _state.update { it.copy(lastError = "${e.javaClass.simpleName}: ${e.message}") }
            }
            linkFor(choice, onError).telemetry().watchLink().collect { link ->
                var gap = 0L
                if (link is LinkState.Live) {
                    lastSeq?.let { gap = (link.last.seq - it - 1).coerceAtLeast(0) }
                    lastSeq = link.last.seq
                }
                _state.update {
                    it.copy(
                        link = link,
                        lostPackets = it.lostPackets + gap,
                        dropouts = it.dropouts + if (link is LinkState.Lost) 1 else 0,
                        lastError = if (link is LinkState.Live) null else it.lastError,
                    )
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, link = LinkState.Waiting, lastError = null) }
    }
}
