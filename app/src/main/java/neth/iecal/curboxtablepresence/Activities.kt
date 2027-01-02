package neth.iecal.curboxtablepresence

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import neth.iecal.curboxtablepresence.curbox.Curbox
import neth.iecal.curboxtablepresence.curbox.CurboxClient
import neth.iecal.curboxtablepresence.curbox.CurboxState

@Composable
private fun isWide() = LocalConfiguration.current.let {
    it.smallestScreenWidthDp >= 600 && it.orientation == Configuration.ORIENTATION_LANDSCAPE
}

private fun ComponentActivity.page(content: @Composable ColumnScope.() -> Unit) {
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    // Tablets may rotate; phones stay portrait.
    val tablet = resources.configuration.smallestScreenWidthDp >= 600
    requestedOrientation = if (tablet) ActivityInfo.SCREEN_ORIENTATION_FULL_USER else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    setContent { MaterialTheme(darkColorScheme()) { Surface(Modifier.fillMaxSize()) {
        val base = Modifier.safeDrawingPadding().padding(16.dp)
        Column(if (isWide()) base else base.verticalScroll(rememberScrollState()), content = content)
    } } }
}

class MainActivity : ComponentActivity() {
    private lateinit var client: CurboxClient
    private var status by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val store = Store(this)
        client = CurboxClient(applicationContext, lifecycleScope, { store.curboxPackage }, { store.curboxPackage = it })
        page {
            var onboarded by remember { mutableStateOf(store.onboarded) }
            var tab by remember { mutableStateOf("Stream") }
            if (!onboarded) Onboarding(this@MainActivity, store) { onboarded = true } else {
            val tabs = listOf("Stream", "Setup", "Settings")
            val header: @Composable () -> Unit = { TabRow(tabs.indexOf(tab)) { tabs.forEach { Tab(tab == it, { tab = it }, text = { Text(it) }) } } }
            // Always composed, so the camera and timer keep running on every tab.
            PresenceScreen(this@MainActivity, tab = tab, onRecord = { tab = "Stream" }, wide = isWide(), header = header, extra = {
            if (tab == "Setup") {
                var rule by remember { mutableIntStateOf(store.rule) }
                ruleNames.forEachIndexed { i, name ->
                    Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(rule == i, { rule = i; store.rule = i }); Text(name) }
                }
                if (rule == 1) {
                    Stepper("Block starts (hour)", store.blockStart, 1, 0..23) { store.blockStart = it }
                    Stepper("Block ends (hour)", store.blockEnd, 1, 0..23) { store.blockEnd = it }
                }
                if (rule == 2) Stepper("Unlock for (min)", store.unlockMinutes, 15, 15..720) { store.unlockMinutes = it }
                Text("${if (store.dailyReset) "Today" else "All time"}: ${hms(store.totalMs)}", style = MaterialTheme.typography.headlineMedium)
                var minutes by remember { mutableIntStateOf(store.targetMinutes) }
                Row {
                    TextButton({ minutes = (minutes - 5).coerceAtLeast(5); store.targetMinutes = minutes }) { Text("−5") }
                    Text(if (rule == 0) "Target $minutes min" else "Study (X) $minutes min")
                    TextButton({ minutes = (minutes + 5).coerceAtMost(480); store.targetMinutes = minutes }) { Text("+5") }
                }
                var reset by remember { mutableStateOf(store.dailyReset) }
                Row { Switch(reset, { reset = it; store.dailyReset = it }); Text(" Reset at midnight") }
                var present by remember { mutableStateOf(store.requirePresent) }
                Row { Switch(present, { present = it; store.requirePresent = it }); Text(" Must be studying to unlock") }

                val state by client.state.collectAsState()
                val approve = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    lifecycleScope.launch { client.refresh() }
                }
                when (val s = state) {
                    is CurboxState.NotInstalled -> Text("Curbox not found.")
                    is CurboxState.ChooseInstall -> s.installs.forEach { i -> Button({ client.choose(i) }) { Text("Use ${i.label} (${i.packageName})") } }
                    is CurboxState.Connecting -> Text("Connecting to Curbox…")
                    is CurboxState.Unavailable -> Text(s.reason)
                    is CurboxState.Connected ->
                        if (!s.supported) Text("Update Curbox (API 3+ needed).")
                        else if (!s.granted) Button({ approve.launch(Intent(Curbox.ACTION_REQUEST_PERMISSION).setPackage(s.install.packageName)) }) { Text("Allow access") }
                        else Button({
                            lifecycleScope.launch {
                                // The ID carries the target: Curbox won't let a registered label change.
                                status = client.register("tp1.m$minutes", "Sit at your table: $minutes min", CheckPresenceActivity::class.java.name)
                            }
                        }) { Text("Add $minutes min requirement to Curbox") }
                }
                Text(status)
            }
            })
            }
        }
    }
    override fun onStart() { super.onStart(); client.start() }
    override fun onDestroy() { client.disconnect(); super.onDestroy() }
}

/** Launched by Curbox. RESULT_OK only once the target is met. */
class CheckPresenceActivity : ComponentActivity() {
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val store = Store(this)
        val id = intent.getStringExtra(Curbox.EXTRA_CONDITION_ID)
        val request = intent.getStringExtra(Curbox.EXTRA_REQUEST_ID)
        val minutes = id?.let { Regex("tp1\\.m(\\d{1,3})").matchEntire(it) }?.groupValues?.get(1)?.toInt()
        val expected = store.curboxPackage
        if (intent.action != Curbox.ACTION_CHECK || expected == null || callingPackage != expected ||
            minutes == null || minutes !in 5..480 || request.isNullOrEmpty() || request.length > 100) {
            finish(); return
        }
        page {
            if (store.rule != 0 && store.isUnlocked(minutes)) LaunchedEffect(Unit) {
                setResult(RESULT_OK, Intent().putExtra(Curbox.EXTRA_REQUEST_ID, request)); finish()
            }
            Text("Need $minutes min of study. You have ${hms(store.totalMs)}.")
            Text("Curbox allows 10 minutes here. If you need more, build up time in the app first.")
            PresenceScreen(this@CheckPresenceActivity, allowSetup = false, wide = isWide()) { seated ->
                if (!answered && store.isUnlocked(minutes) && (seated || store.rule != 0 || !store.requirePresent)) {
                    answered = true
                    setResult(RESULT_OK, Intent().putExtra(Curbox.EXTRA_REQUEST_ID, request))
                    finish()
                }
            }
            TextButton({ finish() }) { Text("Give up") }
        }
    }
}

@Composable
private fun Stepper(label: String, start: Int, step: Int, range: IntRange, save: (Int) -> Unit) {
    var v by remember { mutableIntStateOf(start) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ v = (v - step).coerceIn(range); save(v) }) { Text("−") }
        Text("$label: $v")
        TextButton({ v = (v + step).coerceIn(range); save(v) }) { Text("+") }
    }
}
