package app.mello.diagnostics

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liskovsoft.smartyoutubetv2.tv.ui.signin.TubioQrCode
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig
import kotlin.concurrent.thread

/**
 * Phase 0 diagnostics screen. Present only in builds made with -PmelloDiagnostics=true; it is
 * reached from Settings › About. Exports the redacted report over the LAN while open.
 */
class DiagnosticsActivity : ComponentActivity() {
    private var server: ReportServer? = null
    private var exportUrl by mutableStateOf<String?>(null)
    private var status by mutableStateOf("Ready")
    private var busy by mutableStateOf(false)
    private var benchText by mutableStateOf("")
    private var audit: Thread? = null
    private var legacyScript: BenchScript? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.MELLO_DIAGNOSTICS) {
            finish()
            return
        }
        benchText = DiagnosticsStore.benchSet(this)
        setContentView(ComposeView(this).apply { setContent { Screen() } })
    }

    override fun onResume() {
        super.onResume()
        if (exportUrl != null) startExport()
    }

    override fun onPause() {
        super.onPause()
        // The report is served only while this screen is visible.
        server?.stop()
        server = null
        audit?.interrupt()
    }

    override fun onDestroy() {
        super.onDestroy()
        legacyScript?.stop()
    }

    private fun startExport() {
        server?.stop()
        val s = ReportServer { DiagnosticsReport.build(this) }
        val url = runCatching { s.start() }.getOrNull()
        server = if (url != null) s else null
        exportUrl = url
        status = if (url == null) "No LAN address: connect the TV to Wi-Fi or Ethernet" else "Serving while this screen is open"
    }

    private fun runHistoryAudit() {
        busy = true
        status = "History audit: starting"
        audit = thread(name = "MelloHistoryAudit") {
            val result = runCatching { HistoryAuditRunner.run(applicationContext) { p -> runOnUiThread { status = "History audit: $p" } } }
            runOnUiThread {
                audit = null
                if (isDestroyed || isFinishing) return@runOnUiThread
                busy = false
                status = result.fold(
                    { DiagnosticsStore.setHistoryAudit(this, it); "History audit done: stop=${it.optString("stopReason")}" },
                    { "History audit failed: ${it.javaClass.simpleName}" },
                )
            }
        }
    }

    private fun runLegacyBench() {
        DiagnosticsStore.setBenchSet(this, benchText)
        val entries = BenchSet.forRun(benchText)
        legacyScript?.stop()
        legacyScript = BenchScript(entries, LegacyBench(this), { status = "Legacy · $it" }, {
            // Bring this screen back over the player when the run ends.
            startActivity(Intent(this, DiagnosticsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }).also { it.start() }
    }

    private fun runMedia3Bench() {
        DiagnosticsStore.setBenchSet(this, benchText)
        startActivity(Intent(this, PlayerSpikeActivity::class.java))
    }

    @Composable
    private fun Screen() {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Row(
            Modifier.fillMaxSize().background(Color(0xFF101114)).padding(48.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Column(Modifier.width(420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Mello diagnostics", color = Color.White, fontSize = 28.sp)
                Text(status, color = Color(0xFFB8C0CC), fontSize = 16.sp)
                Action("Export report (QR)", Modifier.focusRequester(first)) { startExport() }
                Action("Run History audit", enabled = !busy) { runHistoryAudit() }
                Action("Bench: legacy engine") { runLegacyBench() }
                Action("Bench: Media3 engine") { runMedia3Bench() }
                Action("Clear stored results") { DiagnosticsStore.clear(this@DiagnosticsActivity); status = "Cleared" }
                Text("Bench set (label videoId mode), public videos only:", color = Color(0xFFB8C0CC), fontSize = 14.sp)
                BasicTextField(
                    value = benchText,
                    onValueChange = { benchText = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.border(1.dp, Color(0xFF4A5060), RoundedCornerShape(8.dp)).padding(12.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val url = exportUrl
                if (url != null) {
                    remember(url) { TubioQrCode.encode(url)?.asImageBitmap() }?.let {
                        Image(it, contentDescription = "Report address", modifier = Modifier.size(280.dp).background(Color.White).padding(12.dp))
                    }
                    Text(url, color = Color.White, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                    Text("Open on a phone or computer on the same network. The report holds no tokens, cookies, account names or your own videos.",
                        color = Color(0xFFB8C0CC), fontSize = 14.sp)
                }
            }
        }
    }

    @Composable
    private fun Action(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Text(
            label,
            color = if (enabled) (if (focused) Color.Black else Color.White) else Color.Gray,
            fontSize = 18.sp,
            modifier = modifier
                .onFocusChanged { focused = it.isFocused }
                .background(if (focused) Color.White else Color(0xFF22252C), RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .focusable()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}
