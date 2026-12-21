package com.cdtp.mobil.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cdtp.mobil.robot.LinkState
import com.cdtp.mobil.robot.MockRobotLink
import com.cdtp.mobil.robot.RobotLink
import com.cdtp.mobil.robot.Scenario
import com.cdtp.mobil.robot.watchLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardState(
    val scenario: Scenario = Scenario.BALANCE_PASS,
    val running: Boolean = false,
    val link: LinkState = LinkState.Waiting,
    /** seq atlamalarından sayılan kayıp paket sayısı. */
    val lostPackets: Long = 0,
    /** 2 s'yi aşan kopma sayısı. */
    val dropouts: Int = 0,
)

/** Robot kaynağı dışarıdan verilir: bugün sahte robot, BLE gelince gerçek robot. */
class DashboardViewModel(
    private val linkFor: (Scenario) -> RobotLink = { MockRobotLink(it) },
) : ViewModel() {

    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state.asStateFlow()

    private var job: Job? = null

    fun selectScenario(scenario: Scenario) {
        _state.update { it.copy(scenario = scenario) }
        if (_state.value.running) start()
    }

    fun start() {
        job?.cancel()
        _state.update { it.copy(running = true, link = LinkState.Waiting, lostPackets = 0, dropouts = 0) }
        var lastSeq: Long? = null
        job = viewModelScope.launch {
            linkFor(_state.value.scenario).telemetry().watchLink().collect { link ->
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
                    )
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, link = LinkState.Waiting) }
    }
}
