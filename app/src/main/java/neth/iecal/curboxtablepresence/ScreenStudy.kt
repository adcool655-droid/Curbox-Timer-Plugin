package neth.iecal.curboxtablepresence

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlin.math.abs

/** The app on screen, from Usage Access. Null until access is granted. */
class ForegroundApp(context: Context) {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var since = System.currentTimeMillis() - 3_600_000
    private var current: String? = null

    @Suppress("DEPRECATION")
    fun read(): String? {
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(since, now)
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) current = e.packageName
        since = now - 2000
        return current
    }
}

/** Saved: [1, yaw, pitch, roll, eyes, gaze x min, x max, y min, y max], from looking around the screen. */
fun screenRange(samples: List<FloatArray>): FloatArray {
    fun sorted(i: Int) = samples.map { it[i] }.sorted()
    fun low(i: Int) = sorted(i)[samples.size / 20]
    fun high(i: Int) = sorted(i)[samples.size - 1 - samples.size / 20]
    return FloatArray(5) { sorted(it)[samples.size / 2] } + floatArrayOf(low(5), high(5), low(6), high(6))
}

/** Head near the saved pose, eyes open and pointing inside the screen's range. */
fun lookingAtScreen(face: FloatArray, saved: FloatArray) =
    face[0] == 1f && face[4] > 0.25f && (1..3).all { abs(face[it] - saved[it]) < 0.4f } &&
        face[5] in saved[5] - 0.12f..saved[6] + 0.12f && face[6] in saved[7] - 0.15f..saved[8] + 0.15f

/** A lifecycle that stays resumed, so the camera outlives the activity going to the background. */
class AlwaysOn : LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registry
    fun end() { registry.currentState = Lifecycle.State.DESTROYED }
}

/** Only keeps camera access alive; the screen still does the work. */
class CameraService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("study", "Study timer", NotificationManager.IMPORTANCE_LOW))
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "study") else Notification.Builder(this)
        val note = builder.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("Study timer is using the camera").build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        else startForeground(1, note)
        return START_NOT_STICKY
    }
}

@Composable
fun ScreenStudyControls(context: Context, store: Store, onSetGaze: (() -> Unit)?) {
    var picking by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(store.focusApps) }
    TextButton({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Allow usage access") }
    TextButton({ picking = !picking }) { Text("Focus apps (${chosen.size})") }
    if (picking) {
        val apps = remember {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            context.packageManager.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
                .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        }
        apps.forEach { (id, label) ->
            Row {
                Checkbox(id in chosen, { chosen = if (it) chosen + id else chosen - id; store.focusApps = chosen })
                Text(label)
            }
        }
    }
    if (onSetGaze != null) Button(onSetGaze) { Text("Calibrate eyes: look around all edges of the screen") }
}
