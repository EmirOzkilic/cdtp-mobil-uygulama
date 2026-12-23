package com.cdtp.mobil.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cdtp.mobil.robot.Scenario

/** Verinin nereden geleceği ve robotun kendi paneli. */
@Composable
fun LinkScreen(state: DashboardState, vm: DashboardViewModel, onConnect: () -> Unit, onOpenPanel: () -> Unit) {
    Column(
        Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bağlantı", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            LinkStatus(state)
        }
        Column {
            Source.entries.forEach { s -> Choice(s.label, s == state.source) { vm.selectSource(s) } }
        }

        when (state.source) {
            Source.MOCK -> {
                Text("Senaryo", style = MaterialTheme.typography.titleMedium)
                Column {
                    Scenario.entries.forEach { s -> Choice(s.label, s == state.scenario) { vm.selectScenario(s) } }
                }
            }
            Source.RECORDING -> Note("Robotun 6 saniyelik gerçek denge kaydı. Bitince başa döner.")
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
                Note("Telefonu DENGE-ROBOT Wi-Fi ağına bağla. Robot ve Kamera ekranları robota komut göndermez.")
            }
        }

        if (state.running) {
            OutlinedButton(onClick = vm::stop, Modifier.fillMaxWidth()) { Text("Bağlantıyı kes") }
        } else {
            Button(onClick = onConnect, Modifier.fillMaxWidth()) { Text("Bağlan") }
        }

        if (state.source == Source.WIFI) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Kumanda paneli", style = MaterialTheme.typography.titleMedium)
            Text(
                "Robotun kendi paneli açılır ve motorları çalıştırabilir. Elin güç kesicide olsun.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = onOpenPanel, Modifier.fillMaxWidth()) { Text("Robot panelini aç") }
        }
    }
}

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
