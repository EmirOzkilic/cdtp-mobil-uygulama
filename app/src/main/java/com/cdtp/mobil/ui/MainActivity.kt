package com.cdtp.mobil.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cdtp.mobil.robot.LinkState
import com.cdtp.mobil.robot.Scenario
import com.cdtp.mobil.robot.Telemetry
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    DashboardScreen()
                }
            }
        }
    }
}

@Composable
fun DashboardScreen(vm: DashboardViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()

    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ÇDTP · Robot Paneli", style = MaterialTheme.typography.headlineSmall)
        Text("Kaynak: sahte robot", style = MaterialTheme.typography.bodySmall)

        LinkBadge(state.link, state.running)

        val last = when (val l = state.link) {
            is LinkState.Live -> l.last
            is LinkState.Lost -> l.last
            LinkState.Waiting -> null
        }
        // Bağlantı koptuysa son değerler soluk gösterilir: güncel değiller.
        TelemetryPanel(last, stale = state.link is LinkState.Lost)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("Kayıp paket", state.lostPackets.toString(), Modifier.weight(1f))
            Metric("2 s'yi aşan kopma", state.dropouts.toString(), Modifier.weight(1f))
        }

        if (state.running) {
            OutlinedButton(onClick = vm::stop, Modifier.fillMaxWidth()) { Text("Bağlantıyı kes") }
        } else {
            Button(onClick = vm::start, Modifier.fillMaxWidth()) { Text("Bağlan") }
        }

        Text("Senaryo", style = MaterialTheme.typography.titleMedium)
        Scenario.entries.forEach { s ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = s == state.scenario, onClick = { vm.selectScenario(s) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = s == state.scenario, onClick = null)
                Text(s.label, Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp))
            }
        }
    }
}

@Composable
private fun LinkBadge(link: LinkState, running: Boolean) {
    val (text, color) = when {
        !running -> "Bağlı değil" to Color(0xFF9AA4B2)
        link is LinkState.Live -> "● Bağlı · 1 Hz" to Color(0xFF2E9E5B)
        link is LinkState.Lost -> "● Bağlantı koptu" to Color(0xFFD64545)
        else -> "Bağlanıyor…" to Color(0xFFE0A030)
    }
    Text(
        text,
        color = Color.White,
        modifier = Modifier
            .background(color, RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

@Composable
private fun TelemetryPanel(t: Telemetry?, stale: Boolean) {
    val alpha = if (stale) 0.4f else 1f
    Column(Modifier.alpha(alpha), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric(
                "Şarj",
                t?.let { "%${it.battery}" + if (it.charging) " ⚡" else "" } ?: "—",
                Modifier.weight(1f),
            )
            Metric(
                "Eğim",
                t?.let { String.format(Locale.US, "%.1f°", it.tilt) } ?: "—",
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("Durum", t?.state?.label ?: "—", Modifier.weight(1f))
            Metric("Paket", t?.let { "#${it.seq} · ${it.ms / 1000} s" } ?: "—", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}
