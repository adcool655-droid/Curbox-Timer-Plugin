package neth.iecal.curboxtablepresence

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

/** One notification: green tick while studying, red cross while not, grey while waiting (null). Also the camera service's. */
/**
 * Silent to start with, but at default importance so phones can show it on the lock and sleep screens.
 * Sound, vibration and the rest can be changed in the phone's settings. Android 8+.
 */
fun studyChannel(context: Context): String {
    val id = "study_status"
    if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java).apply {
        deleteNotificationChannel("study") // the old low-importance one
        createNotificationChannel(NotificationChannel(id, "Study status", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
    }
    return id
}

fun studyNote(context: Context, studying: Boolean?): Notification {
    val channel = studyChannel(context)
    val color = when (studying) { true -> Color.rgb(46, 160, 67); false -> Color.rgb(218, 54, 51); null -> Color.GRAY }
    val dot = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    Canvas(dot).drawCircle(48f, 48f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    @Suppress("DEPRECATION")
    val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, channel) else Notification.Builder(context)
    return builder.setSmallIcon(when (studying) { true -> android.R.drawable.checkbox_on_background; false -> android.R.drawable.ic_delete; null -> android.R.drawable.ic_menu_camera })
        .setLargeIcon(dot).setColor(color).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_STATUS)
        .setContentTitle(when (studying) { true -> "Studying"; false -> "Not studying"; null -> "Waiting for your gesture" }).build()
}

/** Only keeps camera access and the processor alive; the screen still does the work. */
class CameraService : Service() {
    private var awake: PowerManager.WakeLock? = null

    override fun onDestroy() {
        awake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = studyNote(this, if (Store(this).gesture != 0) null else false)
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        else startForeground(1, note)
        if (awake == null) awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "focuscam:camera")
            .apply { setReferenceCounted(false); acquire() }
        return START_NOT_STICKY
    }
}

@Composable
fun ScreenStudyControls(context: Context, store: Store, onSetGaze: (() -> Unit)?) {
    var picking by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(store.focusApps) }
    TextButton({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Allow usage access") }
    TextButton({ picking = true }) { Text("Focus apps (${chosen.size})") }
    if (picking) {
        var query by remember { mutableStateOf("") }
        val apps = remember {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            context.packageManager.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
                .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        }
        AlertDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton({ picking = false }) { Text("Done") } },
            title = { Text("Focus apps") },
            text = {
                Column {
                    OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true)
                    val shown = remember(query) { apps.filter { it.second.contains(query, ignoreCase = true) } }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(shown, key = { it.first }) { (id, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(id in chosen, { chosen = if (it) chosen + id else chosen - id; store.focusApps = chosen })
                                Text(label)
                            }
                        }
                    }
                }
            })
    }
    if (onSetGaze != null) Button(onSetGaze) { Text("Calibrate eyes: look around all edges of the screen") }
}
