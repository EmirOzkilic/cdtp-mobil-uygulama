package com.cdtp.mobil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.cdtp.mobil.robot.LinkState
import java.util.Locale

private val TR: Locale = Locale.forLanguageTag("tr")

fun number(value: Double, digits: Int = 1): String {
    val text = String.format(TR, "%.${digits}f", value)
    // "-0,0" yazılmasın.
    return if (text.startsWith("-") && text.none { it in '1'..'9' }) text.drop(1) else text
}

@Composable
fun Metric(label: String, value: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, compact: Boolean = false) {
    Card(modifier, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(if (compact) 10.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.run { if (compact) titleMedium else titleLarge }, color = color)
        }
    }
}

@Composable
fun LinkStatus(state: DashboardState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (text, color) = when {
        !state.running -> "Bağlı değil" to colors.outline
        state.link is LinkState.Live -> "Bağlı" to colors.good
        state.link is LinkState.Lost -> "Bağlantı koptu" to colors.error
        else -> "Bağlanıyor…" to colors.warn
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
