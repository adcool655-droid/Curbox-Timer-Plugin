package neth.iecal.curboxtablepresence

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

/** First launch only: permissions, then how the options should start. */
@Composable
fun Onboarding(activity: ComponentActivity, store: Store, onDone: () -> Unit) {
    var options by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { camera = it }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (options) "How do you want these?" else "Permissions I need") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!options) {
                    Text("Camera: to see whether you are studying.")
                    Button({ ask.launch(Manifest.permission.CAMERA) }) { Text(if (camera) "Camera allowed ✓" else "Allow camera") }
                    Text("Usage access (only for Screen study): to see which app is on screen.")
                    TextButton({ activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Allow usage access") }
                } else {
                    var minutes by remember { mutableIntStateOf(store.targetMinutes) }
                    Row {
                        TextButton({ minutes = (minutes - 5).coerceAtLeast(5); store.targetMinutes = minutes }) { Text("−5") }
                        Text("Target $minutes min")
                        TextButton({ minutes = (minutes + 5).coerceAtMost(480); store.targetMinutes = minutes }) { Text("+5") }
                    }
                    var screen by remember { mutableStateOf(store.screenMode) }
                    Row { Switch(screen, { screen = it; store.screenMode = it }); Text(" Screen study (focus apps only)") }
                    if (screen) ScreenStudyControls(activity, store, null)
                    var leniency by remember { mutableFloatStateOf(store.leniency) }
                    Text("Leniency (higher forgives more): ${"%.1f".format(leniency)}")
                    Slider(leniency, { leniency = it; store.leniency = it }, valueRange = 0.7f..1.6f)
                    var stream by remember { mutableStateOf(store.streaming) }
                    Row { Switch(stream, { stream = it; store.streaming = it }); Text(" Stream to OBS") }
                    var wifi by remember { mutableStateOf(store.wifiStream) }
                    if (stream) Row { Switch(wifi, { wifi = it; store.wifiStream = it }); Text(" Also allow Wi-Fi") }
                }
            }
        },
        confirmButton = {
            TextButton({ if (!options) options = true else { store.onboarded = true; onDone() } }) {
                Text(if (options) "Done" else "Next")
            }
        }
    )
}
