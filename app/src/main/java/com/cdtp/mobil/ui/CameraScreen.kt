package com.cdtp.mobil.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cdtp.mobil.kamera.Markers
import com.cdtp.mobil.kamera.Motion
import com.cdtp.mobil.kamera.PhoneCamera
import com.cdtp.mobil.kamera.SimCamera
import com.cdtp.mobil.robot.LinkState
import kotlin.math.abs

/** Robotun hareketini kameradan ölçüp canlı gösterir. */
@Composable
fun CameraScreen(robot: DashboardState, vm: CameraViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    CameraLayout(robot, vm, state) {
        Details(state, robot, (robot.link as? LinkState.Live)?.last?.tilt, vm::resetMeasurement)
        CameraChoice(vm)
    }
}

@Composable
fun CameraChoice(vm: CameraViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!vm.simulator, { vm.useSimulator(false) }, { Text("Telefon kamerası") })
        FilterChip(vm.simulator, { vm.useSimulator(true) }, { Text("Simülatör") })
    }
}

/** Kamera görüntüsü ve altında (telefon yatıksa yanında) [details]. [share]: dikeyde görüntüye ayrılan en büyük pay. */
@Composable
fun CameraLayout(
    robot: DashboardState,
    vm: CameraViewModel,
    state: CameraState,
    share: Float = 0.58f,
    details: @Composable ColumnScope.() -> Unit,
) {
    val live = (robot.link as? LinkState.Live)?.last
    // Robotun eğimi yalnız gerçek robot ya da simülatörden gelirken görüntüyle ilgilidir.
    SideEffect { vm.tiltDeg = if (robot.source == Source.WIFI) live?.tilt ?: 0.0 else 0.0 }
    KeepScreenOn()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val available = maxHeight
        val view = @Composable { modifier: Modifier ->
            Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
                val fit = Modifier.aspectRatio(state.width.toFloat() / state.height, matchHeightConstraintsFirst = wide)
                if (vm.simulator) SimulatorView(robot.address, state, vm, fit) else PhoneView(vm, fit)
                Overlay(state, fit)
            }
        }
        val scrolled = @Composable { modifier: Modifier ->
            Column(
                modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = details,
            )
        }
        if (wide) {
            Row { view(Modifier.weight(1.4f).fillMaxHeight()); scrolled(Modifier.weight(1f).fillMaxHeight()) }
        } else {
            Column { view(Modifier.fillMaxWidth().heightIn(max = available * share)); scrolled(Modifier.fillMaxWidth().weight(1f)) }
        }
    }
}

@Composable
private fun Details(state: CameraState, robot: DashboardState, tilt: Double?, onReset: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val r = state.report
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                if (state.started) r.motion.label else "Görüntü yok", style = MaterialTheme.typography.headlineSmall,
                color = when {
                    !state.started || r.motion == Motion.UNKNOWN -> colors.onSurfaceVariant
                    r.motion == Motion.DOCKED -> colors.good
                    else -> colors.primary
                },
            )
            Text(
                when {
                    state.error != null -> state.error
                    !state.started -> "Görüntü bekleniyor"
                    state.miss != null -> state.miss.text
                    r.toStation == null -> "İstasyon görünmüyor, telefonu sabit tut"
                    else -> "İstasyona göre ölçülüyor"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.error != null) colors.error else colors.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onReset, enabled = state.started) { Text("Sıfırla") }
    }
    val charging = (robot.link as? LinkState.Live)?.last?.charging
    val turned = "${number(abs(r.turned), 0)}°" + if (abs(r.turned) < 0.5) "" else if (r.turned > 0) " sola" else " sağa"
    Cells("Gidilen yol" to "${number(r.path, 2)} m", "Dönüş" to turned, "Hız" to "${number(abs(r.speed), 2)} m/s")
    Cells(
        "İstasyona" to (r.toStation?.let { "${number(it, 2)} m" } ?: "–"),
        "Eğim" to (tilt?.let { "${number(it)}°" } ?: "–"),
        "Şarj" to when (charging) { true -> "Oluyor"; false -> "Yok"; null -> "–" },
    )
}

@Composable
fun Cells(vararg cells: Pair<String, String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.forEach { (label, value) -> Metric(label, value, Modifier.weight(1f), compact = true) }
    }
}

/** Bulunan marker'ların çerçevesi. */
@Composable
private fun Overlay(state: CameraState, modifier: Modifier) {
    Canvas(modifier) {
        val k = size.width / state.width
        state.markers.forEach { m ->
            val color = when (m.id) {
                Markers.ROBOT.id -> Color(0xFF3DDC84)
                Markers.STATION.id -> Color(0xFFFFC247)
                Markers.BOX.id -> Color(0xFF64B5F6)
                else -> return@forEach
            }
            val path = Path().apply {
                m.corners.forEachIndexed { i, p ->
                    if (i == 0) moveTo((p.x * k).toFloat(), (p.y * k).toFloat()) else lineTo((p.x * k).toFloat(), (p.y * k).toFloat())
                }
                close()
            }
            drawPath(path, color, style = Stroke(3.dp.toPx()))
        }
    }
}

@Composable
private fun SimulatorView(address: String, state: CameraState, vm: CameraViewModel, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(address, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            SimCamera(address).shots(vm::onError).collect { vm.onFrame(it.frame, it.picture) }
        }
    }
    val picture = state.picture
    if (picture != null) {
        Image(remember(picture) { picture.asImageBitmap() }, "Simülatörün kamera görüntüsü", modifier)
    }
}

@Composable
private fun PhoneView(vm: CameraViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        refused = !it
    }
    // İzin sistem ayarlarından verilip dönülmüş olabilir.
    LifecycleResumeEffect(Unit) {
        allowed = granted()
        onPauseOrDispose { }
    }
    if (!allowed) {
        Column(
            modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Robotun hareketini ölçmek için kamera izni gerekiyor. Görüntü telefondan çıkmaz.",
                color = Color.White, textAlign = TextAlign.Center,
            )
            Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Kamera izni ver") }
            if (refused) {
                OutlinedButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }) { Text("Telefon ayarlarını aç", color = Color.White) }
            }
        }
        return
    }
    val view = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    AndroidView({ view }, modifier)
    DisposableEffect(owner) {
        val camera = PhoneCamera(context, { vm.onFrame(it) }, vm::onError)
        // Ekran dönüşü, görünüm pencereye bağlanınca belli olur.
        view.post { camera.start(owner, view) }
        onDispose { camera.close() }
    }
}

@Composable
private fun KeepScreenOn() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
