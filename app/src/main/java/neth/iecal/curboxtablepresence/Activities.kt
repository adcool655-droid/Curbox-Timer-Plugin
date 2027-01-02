package neth.iecal.curboxtablepresence

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import neth.iecal.curboxtablepresence.curbox.Curbox
import neth.iecal.curboxtablepresence.curbox.CurboxClient
import neth.iecal.curboxtablepresence.curbox.CurboxState

private val sage = Color(0xFF84A98C)
private val teal = Color(0xFF52796F)
private val slate = Color(0xFF354F52)
private val charcoal = Color(0xFF2F3E46)
/** Near-white with a green tint, so text stays readable on the dark colours. */
private val mist = Color(0xFFE8F0EA)

private val palette = darkColorScheme(
    primary = sage, onPrimary = charcoal, primaryContainer = teal, onPrimaryContainer = mist,
    secondary = sage, onSecondary = charcoal, secondaryContainer = teal, onSecondaryContainer = mist,
    tertiary = sage, onTertiary = charcoal,
    background = charcoal, onBackground = mist, surface = charcoal, onSurface = mist,
    surfaceVariant = slate, onSurfaceVariant = mist, surfaceTint = sage,
    surfaceContainerLowest = charcoal, surfaceContainerLow = slate, surfaceContainer = slate,
    surfaceContainerHigh = slate, surfaceContainerHighest = slate,
    outline = sage, outlineVariant = teal,
)

@Composable
private fun isWide() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** [floating] is drawn over the page and doesn't scroll with it. */
private fun ComponentActivity.page(floating: @Composable BoxScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    // Follows the phone, unless auto-rotate is off.
    val autoRotate = android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    requestedOrientation = if (autoRotate) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    setContent { MaterialTheme(palette) { Surface(Modifier.fillMaxSize()) {
        val base = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)
        Box(Modifier.fillMaxSize()) {
            Column(if (isWide()) base else base.verticalScroll(rememberScrollState()), content = content)
            floating()
        }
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
        var onboarded by mutableStateOf(store.onboarded)
        var timersOpen by mutableStateOf(false)
        var settingsOpen by mutableStateOf(false)
        page(floating = {
            if (onboarded) FloatingActionButton({ timersOpen = true },
                Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(16.dp),
                containerColor = teal, contentColor = mist) { Icon(clockIcon, "Timer setup") }
            if (onboarded) FloatingActionButton({ settingsOpen = true },
                Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(16.dp),
                containerColor = teal, contentColor = mist) { Icon(Icons.Filled.Settings, "Settings") }
            if (onboarded && timersOpen) BigPopup("Timer setup", { timersOpen = false }) {
                var reset by remember { mutableStateOf(store.dailyReset) }
                Row { Switch(reset, { reset = it; store.dailyReset = it }); Text(" Reset at midnight") }
                var present by remember { mutableStateOf(store.requirePresent) }
                Row { Switch(present, { present = it; store.requirePresent = it }); Text(" Must be studying to unlock") }

                val state by client.state.collectAsState()
                val approve = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    lifecycleScope.launch { client.refresh() }
                }
                TimerSetup(store) { group, minutes ->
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
                                status = client.register(if (group == 0) "tp1.m$minutes" else "tp1.g$group.m$minutes",
                                    if (group == 0) "FocusCam: $minutes min" else "FocusCam ${groupName(group)}: $minutes min", CheckPresenceActivity::class.java.name)
                            }
                        }) { Text("Add ${groupName(group)} ($minutes min) to Curbox") }
                }
                }
                Text(status)
            }
        }) {
            if (!onboarded) Onboarding(this@MainActivity, store) { onboarded = true }
            else PresenceScreen(this@MainActivity, wide = isWide(),
                settingsOpen = settingsOpen, onCloseSettings = { settingsOpen = false })
        }
    }
    override fun onStart() { super.onStart(); client.start() }
    override fun onDestroy() { client.disconnect(); super.onDestroy() }
}

/** A nearly full-screen dialog with a title, a close button and scrolling content. */
@Composable
fun BigPopup(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.9f), shape = MaterialTheme.shapes.extraLarge, color = charcoal) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClose) { Text("Close") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = content)
            }
        }
    }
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
        val match = id?.let { Regex("tp1(?:\\.g(\\d{1,4}))?\\.m(\\d{1,3})").matchEntire(it) }
        // No group part means Group 1, including requirements added before groups.
        val group = match?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minutes = match?.groupValues?.get(2)?.toInt()
        val expected = store.curboxPackage
        if (intent.action != Curbox.ACTION_CHECK || expected == null || callingPackage != expected ||
            minutes == null || minutes !in 5..480 || request.isNullOrEmpty() || request.length > 100) {
            finish(); return
        }
        page {
            if (store.timers(group).isNotEmpty() && store.isUnlocked(minutes, group)) LaunchedEffect(Unit) {
                setResult(RESULT_OK, Intent().putExtra(Curbox.EXTRA_REQUEST_ID, request)); finish()
            }
            val header: @Composable () -> Unit = {
                Text("${groupName(group)}: need $minutes min of study. You have ${hms(store.totalMs)}.")
                Text("Curbox allows 10 minutes here. If you need more, build up time in the app first.")
                TextButton({ finish() }) { Text("Give up") }
            }
            PresenceScreen(this@CheckPresenceActivity, allowSetup = false, wide = isWide(), header = header) { seated ->
                if (!answered && store.isUnlocked(minutes, group) && (seated || store.timers(group).isNotEmpty() || !store.requirePresent)) {
                    answered = true
                    setResult(RESULT_OK, Intent().putExtra(Curbox.EXTRA_REQUEST_ID, request))
                    finish()
                }
            }
        }
    }
}
