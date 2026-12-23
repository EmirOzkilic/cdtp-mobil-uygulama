package com.cdtp.mobil.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cdtp.mobil.gorev.Direction
import com.cdtp.mobil.gorev.Task
import com.cdtp.mobil.gorev.Verdict
import com.cdtp.mobil.robot.LinkState

/** Şartname 5.2: görev seçilir, test başlatılır, sonuç kendiliğinden değerlendirilip imzalı kaydedilir. */
@Composable
fun TestScreen(robot: DashboardState, dashboard: DashboardViewModel, camera: CameraViewModel = viewModel(), vm: TestViewModel = viewModel()) {
    val seen by camera.state.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    // Yanlışlıkla geri basınca süren test kaybolmasın.
    BackHandler(state.live != null) {}
    CameraLayout(robot, camera, seen, share = 0.4f) {
        val live = state.live
        if (live != null) {
            Running(live, seen, robot) { vm.finish() }
        } else {
            Setup(state, seen, robot, vm) { vm.start(camera, dashboard.state) }
            CameraChoice(camera)
            Records(state, vm)
        }
    }
}

@Composable
private fun Running(live: LiveTest, seen: CameraState, robot: DashboardState, onFinish: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val t = (robot.link as? LinkState.Live)?.last
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(live.task.label + (live.direction?.let { " · ${it.label}" } ?: ""), style = MaterialTheme.typography.titleMedium)
            Text(
                seen.miss?.text ?: if (t == null) "Robottan veri gelmiyor" else seen.report.motion.label,
                color = if (seen.miss != null || t == null) colors.error else colors.primary,
            )
        }
        Text("${number(live.elapsedMs / 1000.0)} s", style = MaterialTheme.typography.headlineMedium)
    }
    Cells(
        "Başlangıçtan" to "${number(live.away, 2)} m",
        "Duruyor" to "${number(live.stillMs / 1000.0)} s",
        "İstasyona" to (seen.report.toStation?.let { "${number(it, 2)} m" } ?: "–"),
    )
    Cells(
        "Eğim" to (t?.let { "${number(it.tilt)}°" } ?: "–"),
        "Şarj" to when (t?.charging) { true -> "Oluyor"; false -> "Yok"; null -> "–" },
        "Kutu" to when (seen.box) { true -> "Robotta"; false -> "Robotta değil"; null -> "–" },
    )
    Button(
        onFinish, Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(colors.error, colors.onError),
    ) { Text("Testi bitir") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Setup(state: TestState, seen: CameraState, robot: DashboardState, vm: TestViewModel, onStart: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Task.entries.forEach { FilterChip(it == state.task, { vm.select(it) }, { Text(it.label) }) }
    }
    if (state.task == Task.GUIDANCE) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Direction.entries.forEach { FilterChip(it == state.direction, { vm.select(it) }, { Text(it.label) }) }
        }
    }
    Text(
        "${state.task.about} (${state.task.code})",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    val t = (robot.link as? LinkState.Live)?.last
    val connected = robot.source == Source.WIFI && t != null
    val found = seen.report.pose != null
    val dock = state.task in listOf(Task.CHARGING, Task.INDICATOR, Task.INTEGRATED)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Ready(connected, "Robota bağlı", "Robota bağlı değil (Bağlantı sekmesinden bağlan)")
        Ready(found, "Kamera robotu görüyor", seen.error ?: "Kamera robotu görmüyor")
        // Bunlar olmadan da başlatılabilir, ama test kalır.
        Ready(seen.box == true, "Kutu robotun üstünde", "Kutunun marker'ı robotun üstünde görünmüyor")
        if (dock) {
            Ready(seen.report.toStation != null, "İstasyon görünüyor", "İstasyon görünmüyor")
            Ready(t?.charging != null, "Robot şarj bilgisi gönderiyor", "Robot şarj bilgisi göndermiyor")
        }
    }
    Button(onStart, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = connected && found) { Text("Testi başlat") }
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun Ready(ok: Boolean, yes: String, no: String) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (ok) "✓" else "✗", Modifier.width(16.dp), color = if (ok) colors.good else colors.error)
        Text(if (ok) yes else no, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Records(state: TestState, vm: TestViewModel) {
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val file = exporting
        if (uri != null && file != null) vm.export(file, uri)
        exporting = null
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::verify) }

    Text("Kayıtlar", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    if (state.records.isEmpty()) {
        Text("Henüz test yapılmadı.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    state.records.forEach { e ->
        RecordCard(e, e.file == state.open, { vm.toggle(e.file) }) {
            exporting = e.file
            save.launch("test-${e.file}")
        }
    }
    OutlinedButton({ open.launch(arrayOf("*/*")) }) { Text("Kayıt dosyası doğrula") }
    state.checked?.let { Text(it.text, color = MaterialTheme.colorScheme.run { if (it.ok) good else error }) }
}

@Composable
private fun RecordCard(entry: Entry, open: Boolean, onToggle: () -> Unit, onExport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val test = entry.test
    val original = entry.verdict == Verdict.ORIGINAL
    val color = if (test.passed && original) colors.good else colors.error
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(colors.surfaceContainerLow)) {
        Column(Modifier.clickable(onClick = onToggle).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(test.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        test.startedAt.take(19).replace('T', ' ') + if (test.simulated) " · simülatör" else "",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    if (!original) "GEÇERSİZ" else if (test.passed) "GEÇTİ · ${test.points}/5" else "KALDI · ${test.points}/5",
                    color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                )
            }
            if (!open) return@Column
            Text(test.summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            test.checks.forEach { c ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (c.passed) "✓" else "✗", Modifier.width(16.dp), color = if (c.passed) colors.good else colors.error)
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(c.name) }
                            if (!c.fromSpec) withStyle(SpanStyle(color = colors.onSurfaceVariant)) { append(" (uygulama eşiği)") }
                            append(": ${c.detail}")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Text(
                entry.verdict.text, style = MaterialTheme.typography.bodySmall,
                color = if (original) colors.onSurfaceVariant else colors.error,
            )
            Text(
                "SHA-256 ${test.sha256}", style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant,
            )
            OutlinedButton(onExport) { Text("Dosya olarak kaydet") }
        }
    }
}
