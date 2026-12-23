package com.cdtp.mobil.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.cdtp.mobil.robot.LinkState
import com.cdtp.mobil.robot.RobotState
import com.cdtp.mobil.robot.Telemetry
import kotlin.math.abs

/** Robottan gelen canlı durum. Yalnız okur. */
@Composable
fun RobotScreen(state: DashboardState, onConnect: () -> Unit, onStop: () -> Unit, onChangeSource: () -> Unit) {
    val link = state.link
    val last = when (link) {
        is LinkState.Live -> link.last
        is LinkState.Lost -> link.last
        LinkState.Waiting -> null
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("DENGE", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            LinkStatus(state)
        }
        if (state.running && link !is LinkState.Live) {
            state.lastError?.let {
                Text("Son hata: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        // Bağlantı koptuysa son değerler soluk gösterilir: güncel değiller.
        Column(
            Modifier.alpha(if (link is LinkState.Lost) 0.4f else 1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StateCard(last)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric("Batarya", last?.let { t -> t.battery?.let { "%$it" } ?: "Ölçülmüyor" } ?: "–", Modifier.weight(1f))
                Metric(
                    "Şarj",
                    when {
                        last == null -> "–"
                        last.charging == null -> "Ölçülmüyor"
                        last.charging -> "Şarj oluyor"
                        else -> "Yok"
                    },
                    Modifier.weight(1f),
                    color = if (last?.charging == true) MaterialTheme.colorScheme.good else Color.Unspecified,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Metric("Kayıp paket", state.lostPackets.toString(), Modifier.weight(1f))
            Metric("2 s'yi aşan kopma", state.dropouts.toString(), Modifier.weight(1f))
        }

        if (state.running) {
            OutlinedButton(onClick = onStop, Modifier.fillMaxWidth()) { Text("Bağlantıyı kes") }
        } else {
            Button(onClick = onConnect, Modifier.fillMaxWidth()) { Text("Bağlan") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Kaynak: ${state.source.label}", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onChangeSource) { Text("Değiştir") }
        }
    }
}

@Composable
private fun StateCard(t: Telemetry?) {
    val colors = MaterialTheme.colorScheme
    val color = when (t?.state) {
        null, RobotState.DISARMED -> colors.onSurfaceVariant
        RobotState.FAULT -> colors.error
        RobotState.RECOVERING -> colors.warn
        else -> colors.good
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(colors.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when {
                    t == null -> "Veri yok"
                    t.fault != null -> "Hata: ${t.fault}"
                    else -> t.state.label
                },
                style = MaterialTheme.typography.headlineSmall, color = color,
            )
            t?.mode?.let { Text("Mod: $it", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            TiltDrawing(t?.tilt, Modifier.fillMaxWidth().height(170.dp))
            Text(
                t?.let { "${number(abs(it.tilt))}°" + if (abs(it.tilt) < 0.05) "" else if (it.tilt > 0) " öne" else " arkaya" } ?: "Eğim –",
                Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.titleLarge,
            )
        }
    }
}

/** Robotun yandan görünüşü, gerçek açısıyla. Ön taraf sağda. Kesikli çizgi dik duruşu gösterir. */
@Composable
private fun TiltDrawing(tilt: Double?, modifier: Modifier) {
    val body = MaterialTheme.colorScheme.primary
    val soft = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val unit = size.height / 200f // 1 birim = 1 mm; robot 185 mm yüksek
        val ground = size.height - 3.dp.toPx()
        val axle = Offset(size.width / 2, ground - 32.5f * unit)
        drawLine(soft, Offset(size.width * 0.12f, ground), Offset(size.width * 0.88f, ground), 2.dp.toPx(), StrokeCap.Round)
        var y = axle.y
        while (y > 6.dp.toPx()) {
            drawLine(soft, Offset(axle.x, y), Offset(axle.x, y - 5.dp.toPx()), 1.5.dp.toPx())
            y -= 10.dp.toPx()
        }
        val alpha = if (tilt == null) 0.3f else 1f
        rotate((tilt ?: 0.0).toFloat().coerceIn(-90f, 90f), axle) {
            fun plate(height: Float, half: Float) = drawRect(
                body, Offset(axle.x - half * unit, axle.y - height * unit), Size(2 * half * unit, 4f * unit), alpha,
            )
            for (x in listOf(-34f, 34f)) {
                drawLine(ink, axle + Offset(x * unit, -22f * unit), axle + Offset(x * unit, -150f * unit), 3f * unit, alpha = alpha)
            }
            plate(24f, 40f)
            plate(85f, 60f)
            plate(152f, 60f)
        }
        drawCircle(ink, 30f * unit, axle, alpha, Stroke(5f * unit))
        drawCircle(ink, 5f * unit, axle, alpha)
    }
}
