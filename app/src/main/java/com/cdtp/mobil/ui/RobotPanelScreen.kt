package com.cdtp.mobil.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cdtp.mobil.robot.AndroidTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Robotun kendi web panelini (http://ROBOT/) uygulamanın içinde açar: ARM,
 * mod, kalibrasyon, Hold/Glove adımları, Drive, konsol. Panelin kodu robotta
 * (DENGE_ROBOTU/yazilim/robot_esp32/RobotWebPage.h); uygulama onu yalnız gösterir.
 *
 * Panelin güvenlik davranışı, sayfa odağı kaybedince kumandayı bırakmak ve
 * Drive'ı durdurmaktır (`blur` / `visibilitychange`). Uygulama arka plana
 * geçince ya da panel kapanınca bu olay sayfaya ayrıca gönderilir; WebView
 * bunu her cihazda kendiliğinden yapmayabilir.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RobotPanelScreen(address: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    val url = "http://" + address.trim().removePrefix("http://").trimEnd('/') + "/"

    fun leavePage() {
        webView?.evaluateJavascript("window.dispatchEvent(new Event('blur'))", null)
    }

    fun close() {
        leavePage()
        // Panelin "kumandayı bırak" isteği gitsin, sonra sayfa kapansın.
        scope.launch { delay(300); onClose() }
    }

    DisposableEffect(Unit) {
        val bound = AndroidTransport.bindProcessToWifi(context)
        onDispose {
            webView?.destroy()
            if (bound) AndroidTransport.unbindProcess(context)
        }
    }
    DisposableEffect(lifecycle, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> { leavePage(); webView?.onPause() }
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    BackHandler { close() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = ::close) { Text("← Uygulamaya dön") }
            Text("Robot paneli · $address", style = MaterialTheme.typography.titleSmall)
        }
        Text(
            "Robotun kendi paneli: komutlar robota gider, motorlar çalışabilir. " +
                "Elin güç kesicide olsun. Tuning sekmesine dokunma.",
            color = Color(0xFFD64545),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true // Panel kazançları tarayıcıya kaydedebiliyor.
                    webViewClient = WebViewClient() // Bağlantılar uygulamanın içinde açılsın.
                    loadUrl(url)
                    webView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
