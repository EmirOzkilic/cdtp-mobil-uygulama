package com.cdtp.mobil.ui

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cdtp.mobil.R
import com.cdtp.mobil.robot.AndroidTransport
import com.cdtp.mobil.robot.MockRobotLink
import com.cdtp.mobil.robot.ReplayRobotLink
import com.cdtp.mobil.robot.WifiRobotLink

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    App()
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

private fun needsLocalNetworkPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 36 &&
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

private enum class Tab(val label: String, val icon: Int) {
    ROBOT("Robot", R.drawable.ic_robot),
    CAMERA("Kamera", R.drawable.ic_camera),
    TEST("Test", R.drawable.ic_test),
    LINK("Bağlantı", R.drawable.ic_link),
}

@Composable
private fun App(vm: DashboardViewModel = dashboardViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.ROBOT) }
    val tests: TestViewModel = viewModel()
    // Test sürerken ekran değişirse kamera durur ve test boşa gider.
    val testing = tests.state.collectAsStateWithLifecycle().value.live != null
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    // İzin verilse de verilmese de dene; izin yoksa hata ekranda görünür.
    val askForPanel = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        panelOpen = true
    }
    val askLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.start()
    }
    val connect: () -> Unit = {
        val needsPermission = state.source == Source.WIFI && needsLocalNetworkPermission(context)
        if (needsPermission) askLocalNetwork.launch(LOCAL_NETWORK) else vm.start()
    }
    val openPanel: () -> Unit = {
        if (needsLocalNetworkPermission(context)) askForPanel.launch(LOCAL_NETWORK) else panelOpen = true
    }
    if (panelOpen) {
        RobotPanelScreen(state.address) { panelOpen = false }
        return
    }

    val content = @Composable { modifier: Modifier ->
        Box(modifier) {
            when (tab) {
                Tab.ROBOT -> RobotScreen(state, connect, vm::stop) { tab = Tab.LINK }
                Tab.CAMERA -> CameraScreen(state)
                Tab.TEST -> TestScreen(state, vm)
                Tab.LINK -> LinkScreen(state, vm, connect, openPanel)
            }
        }
    }
    // Telefon yan çevrilince menü yana geçer: kamera görüntüsüne yer kalsın.
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail {
                Tab.entries.forEach { t ->
                    NavigationRailItem(
                        selected = t == tab,
                        onClick = { tab = t },
                        enabled = t == tab || !testing,
                        icon = { Icon(painterResource(t.icon), contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
            content(Modifier.weight(1f).safeDrawingPadding())
        }
        return
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { tab = t },
                        enabled = t == tab || !testing,
                        icon = { Icon(painterResource(t.icon), contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { inner -> content(Modifier.padding(inner).consumeWindowInsets(inner)) }
}
