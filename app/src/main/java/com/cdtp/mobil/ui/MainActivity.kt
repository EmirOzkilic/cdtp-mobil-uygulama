package com.cdtp.mobil.ui

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cdtp.mobil.robot.AndroidTransport
import com.cdtp.mobil.robot.LinkState
import com.cdtp.mobil.robot.MockRobotLink
import com.cdtp.mobil.robot.ReplayRobotLink
import com.cdtp.mobil.robot.Scenario
import com.cdtp.mobil.robot.Telemetry
import com.cdtp.mobil.robot.WifiRobotLink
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

/** Kaynakları Android'e bağlar: Wi-Fi için ağ erişimi, kayıt için uygulamaya gömülü CSV. */
@Composable
private fun dashboardViewModel(): DashboardViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel(
        factory = viewModelFactory {
            initializer {
                val http = AndroidTransport.httpGet(context)
                val recording by lazy { AndroidTransport.readRecording(context) }
                DashboardViewModel { choice, onError ->
                    when (choice.source) {
                        Source.MOCK -> MockRobotLink(choice.scenario)
                        Source.RECORDING -> ReplayRobotLink(recording)
                        Source.WIFI -> WifiRobotLink(choice.address, http, onError = { e ->
                            Log.w("WifiRobotLink", "durum okunamadı: $e")
                            onError(e)
                        })
                    }
                }
            }
        },
    )
}

/**
 * Yeni Android sürümleri, yerel ağdaki cihazlara (robot) erişimi çalışırken verilen
 * bir izne bağlıyor. İzin yoksa istekler robota hiç ulaşmaz; emülatörde robot yerel
 * ağda görünmediği için bu fark edilmemişti (telefonla görüldü, 21.12.2026).
 */
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

private fun needsLocalNetworkPermission(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT >= 36 &&
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

@Composable
fun DashboardScreen(vm: DashboardViewModel = dashboardViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    val askForPanel = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        panelOpen = true
    }
    if (panelOpen) {
        RobotPanelScreen(state.address) { panelOpen = false }
        return
    }
    // İzin verilse de verilmese de bağlanmayı dene; izin yoksa hata ekranda görünür.
    val askLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.start()
    }
    val connect = {
        val needsPermission = state.source == Source.WIFI && needsLocalNetworkPermission(context)
        if (needsPermission) askLocalNetwork.launch(LOCAL_NETWORK) else vm.start()
    }
    val openPanel = {
        if (needsLocalNetworkPermission(context)) askForPanel.launch(LOCAL_NETWORK) else panelOpen = true
    }

    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ÇDTP · Robot Paneli", style = MaterialTheme.typography.headlineSmall)
        Text("Kaynak: ${state.source.label}", style = MaterialTheme.typography.bodySmall)

        LinkBadge(state.link, state.running, state.source.rate)
        val error = state.lastError
        if (state.running && error != null && state.link !is LinkState.Live) {
            Text("Son hata: $error", color = Color(0xFFD64545), style = MaterialTheme.typography.bodySmall)
        }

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
            Button(onClick = connect, Modifier.fillMaxWidth()) { Text("Bağlan") }
        }

        Text("Kaynak", style = MaterialTheme.typography.titleMedium)
        Source.entries.forEach { s ->
            Choice(s.label, selected = s == state.source) { vm.selectSource(s) }
        }

        when (state.source) {
            Source.MOCK -> {
                Text("Senaryo", style = MaterialTheme.typography.titleMedium)
                Scenario.entries.forEach { s ->
                    Choice(s.label, selected = s == state.scenario) { vm.selectScenario(s) }
                }
            }
            Source.RECORDING -> Text(
                "Robotun olcumler/balance-08.csv kaydı: kalıcı gainlerle 6 s denge denemesi. " +
                    "Kayıt bitince başa döner.",
                style = MaterialTheme.typography.bodySmall,
            )
            Source.WIFI -> {
                OutlinedTextField(
                    value = state.address,
                    onValueChange = vm::setAddress,
                    label = { Text("Robot adresi") },
                    singleLine = true,
                    enabled = !state.running,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Telefonu DENGE-ROBOT Wi-Fi ağına bağla. Bu ekran yalnız okur: " +
                        "komut göndermez, motorları çalıştıramaz.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = openPanel, Modifier.fillMaxWidth()) {
                    Text("Robot panelini aç (kumanda: ARM, Drive, kalibrasyon)")
                }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp))
    }
}

@Composable
private fun LinkBadge(link: LinkState, running: Boolean, rate: String) {
    val (text, color) = when {
        !running -> "Bağlı değil" to Color(0xFF9AA4B2)
        link is LinkState.Live -> "● Bağlı · $rate" to Color(0xFF2E9E5B)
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
                when {
                    t == null -> "—"
                    t.battery == null -> "ölçülmüyor"
                    else -> "%${t.battery}" + if (t.charging == true) " ⚡" else ""
                },
                Modifier.weight(1f),
            )
            Metric(
                "Eğim",
                t?.let { String.format(Locale.US, "%.1f°", it.tilt) } ?: "—",
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric(
                if (t?.mode != null) "Durum · ${t.mode}" else "Durum",
                when {
                    t == null -> "—"
                    t.fault != null -> "Hata: ${t.fault}"
                    else -> t.state.label
                },
                Modifier.weight(1f),
            )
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
