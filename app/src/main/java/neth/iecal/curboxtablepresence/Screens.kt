package neth.iecal.curboxtablepresence

import android.Manifest
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import android.os.PowerManager
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import android.app.NotificationManager
import android.content.res.Configuration
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

fun cameraId(c: Context, back: Boolean): String {
    val facing = if (back) CameraCharacteristics.LENS_FACING_BACK else CameraCharacteristics.LENS_FACING_FRONT
    val m = c.getSystemService(CameraManager::class.java)
    return m.cameraIdList.firstOrNull {
        m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
    } ?: "none"
}

fun hms(ms: Long) = "%02d:%02d:%02d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60)

private enum class Mode(val target: Int, val minimum: Int) { WATCH(0, 0), STUDY(2400, 720), OTHER(480, 120) }

private fun grayCells(frame: Bitmap): FloatArray {
    val px = IntArray(64 * 48)
    Bitmap.createScaledBitmap(frame, 64, 48, true).getPixels(px, 0, 64, 0, 0, 64, 48)
    val cells = FloatArray(16 * 12)
    px.forEachIndexed { i, c -> cells[i / 64 / 4 * 16 + i % 64 / 4] += ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 48f }
    return cells
}

/** Calibration and live status. onTick reports (counting now) after every frame. */
@Composable
fun PresenceScreen(activity: ComponentActivity, allowSetup: Boolean = true,
                   wide: Boolean = false, header: @Composable () -> Unit = {},
                   settingsOpen: Boolean = false, onCloseSettings: () -> Unit = {}, onTick: (Boolean) -> Unit = {}) {
    val store = remember { Store(activity) }
    // Restore the saved stream toggle before the camera starts.
    LaunchedEffect(Unit) {
        if (Stream.available) { Stream.token = store.streamToken; Stream.wifi = store.wifiStream; Stream.enabled = store.streaming }
    }
    var back by remember { mutableStateOf(store.backCamera) }
    var rotation by remember { mutableIntStateOf(store.rotation) }
    var flip by remember { mutableStateOf(store.flip) }
    val camera = remember(back) { cameraId(activity, back) }
    // Boxes only fit the view they were drawn on. The default view keeps the old key.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = (if (rotation == 0 && !flip) camera else "${camera}_${rotation}_$flip") + if (landscape) "_land" else ""
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    if (!allowed) {
        Column { Text("Camera permission is missing."); Button({ ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") } }
        return
    }
    var frame by remember(view) { mutableStateOf<Bitmap?>(null) }
    val file = remember(view) { File(activity.filesDir, "focus_gaze_$view.bin") }
    var profile by remember(view) { mutableStateOf(FocusProfile.load(file)) }
    var mode by remember(view) { mutableStateOf(Mode.WATCH) }
    var finish by remember(view) { mutableStateOf(false) }
    var recorded by remember(view) { mutableIntStateOf(0) }
    var screenOff by remember { mutableStateOf(store.screenOff) }
    var setGaze by remember(view) { mutableStateOf(false) }
    var leniency by remember { mutableFloatStateOf(store.leniency) }
    var seen by remember(view) { mutableStateOf(Seen.UNCERTAIN) }
    var session by remember { mutableLongStateOf(0) }
    var waitSeconds by remember(view) { mutableLongStateOf(0) }
    val machine = remember { PresenceMachine() }
    var start by remember { mutableLongStateOf(0) }
    val alarm = remember { AwayAlarm() }
    // Progress from before this session. Null when nothing can be lost.
    var before by remember { mutableStateOf<Map<String, Long>?>(null) }
    var alarmLeft by remember { mutableLongStateOf(0) }
    var cancelled by remember { mutableStateOf(false) }
    var gesture by remember { mutableIntStateOf(store.gesture) }
    // With gestures on, time only counts between the start and stop gestures.
    var inSession by remember { mutableStateOf(false) }
    var gestureMissing by remember { mutableStateOf(false) }
    val hold = remember { GestureHold() }
    var total by remember { mutableLongStateOf(store.totalMs) }
    var lastFrame by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lost by remember { mutableStateOf(false) }
    val tick by rememberUpdatedState(onTick)

    DisposableEffect(view, ScreenCast.running, screenOff) {
        var disposed = false
        lastFrame = SystemClock.elapsedRealtime(); lost = false
        val exec = Executors.newSingleThreadExecutor()
        // Detection has its own thread so inference never holds up streamed frames.
        val detectExec = Executors.newSingleThreadExecutor()
        val busy = AtomicBoolean(false)
        val detector = PersonDetector(activity)
        val faces = FaceReader(activity)
        val gazeSamples = mutableListOf<FloatArray>()
        // The Curbox check screen stays tied to its activity.
        // Started while visible, so a running session can keep the camera after you leave the app.
        val background = if (allowSetup) AlwaysOn() else null
        if (background != null) ContextCompat.startForegroundService(activity, Intent(activity, CameraService::class.java))
        var processed = 0L
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
        var lastBeep = 0L
        var gestures: GestureReader? = null
        val samples = mutableListOf<FloatArray>()
        var recording = Mode.WATCH
        var previous: FloatArray? = null
        val notes = activity.getSystemService(NotificationManager::class.java)
        // 0 waiting for a gesture, 1 not studying, 2 studying.
        var noted: Int? = null
        // Filled in below, once the camera provider exists.
        var release: () -> Unit = {}
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
        analysis.setAnalyzer(exec) { image ->
            // Turning the phone upside down in landscape doesn't restart the camera.
            @Suppress("DEPRECATION")
            run { analysis.targetRotation = activity.windowManager.defaultDisplay.rotation }
            val now = SystemClock.elapsedRealtime()
            val detect = now - processed >= 250 && !busy.get()
            run {
                val m = Matrix().apply { postRotate((image.imageInfo.rotationDegrees + rotation).toFloat())
                    if (flip) postScale(-1f, 1f)
                }
                val raw = image.toBitmap()
                val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (Stream.active) Stream.offer(ScreenCast.compose(bmp))
                // Preview every frame; detection stays at 4 a second on its own thread.
                frame = bmp; lastFrame = now
                if (detect) {
                    processed = now
                    busy.set(true)
                    detectExec.execute {
                        val current = mode
                        if (current != recording) { recording = current; samples.clear() }
                        val (found, box) = runCatching { detector.find(bmp) }.getOrDefault(Seen.UNCERTAIN to null)
                        val gray = grayCells(bmp)
                        val face = faces.read(bmp)
                        if (setGaze && faces.hasGaze && face[0] == 1f && face[4] > 0.25f) {
                            gazeSamples.add(face)
                            if (gazeSamples.size >= 32) {
                                store.saveGaze(view, screenRange(gazeSamples))
                                gazeSamples.clear(); setGaze = false
                            }
                        }
                        val gaze = store.gaze(view)
                        val useScreen = store.useScreen
                        // For someone who studies on this screen, looking at it counts as studying.
                        val onScreen = useScreen && gaze != null && lookingAtScreen(face, gaze)
                        if (!useScreen) { face[5] = 0f; face[6] = 0f }
                        val x = box?.let { features(gray, previous, it, face) }
                        previous = gray
                        val learned = profile
                        val s = when {
                            current != Mode.WATCH -> Seen.UNCERTAIN
                            detector.sawPhone -> Seen.ABSENT
                            onScreen -> Seen.PRESENT
                            found != Seen.PRESENT -> found
                            // Eye calibration alone is enough to judge, with no recording.
                            learned == null || x == null -> if (useScreen && gaze != null) Seen.ABSENT else Seen.UNCERTAIN
                            learned.isStudying(x, leniency) -> Seen.PRESENT
                            else -> Seen.ABSENT
                        }
                        if (current != Mode.WATCH) {
                            if (x != null) samples.add(x)
                            // 4 samples a second at most.
                            if (samples.size >= current.target || (finish && samples.size >= current.minimum)) {
                                val result = if (current == Mode.STUDY) FocusProfile.learn(samples) else learned?.withOther(samples)
                                result?.save(file)
                                samples.clear()
                                ContextCompat.getMainExecutor(activity).execute { profile = result; mode = Mode.WATCH; finish = false }
                            }
                        }
                        val count = samples.size
                        // The Curbox check screen counts without gestures.
                        val wanted = if (allowSetup) gestureNames.getOrNull(store.gesture - 1)?.first else null
                        val reader = if (wanted != null) gestures ?: GestureReader(activity).also { gestures = it } else null
                        // Without the model nothing could ever start, so don't wait for a gesture.
                        val gated = reader?.available == true
                        val missing = reader != null && !gated
                        if (!gated) inSession = false
                        if (gated && current == Mode.WATCH && hold.update(reader!!.shows(bmp, wanted!!), now)) {
                            inSession = !inSession
                            machine.stop()
                            // Either way the last session is over and its time is kept.
                            before = null
                            if (inSession) { cancelled = false; ContextCompat.getMainExecutor(activity).execute { session = 0 } }
                            tone?.startTone(if (inSession) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 500)
                        }
                        val idle = gated && !inSession
                        if (idle) machine.stop()
                        val was = machine.counting
                        val credit = machine.update(if (idle) Seen.ABSENT else s, now, found)
                        if (idle) machine.forgetAbsence()
                        val pause = (machine.pauseLeft(now) + 999) / 1000
                        if (machine.counting && !was) { start = System.currentTimeMillis(); if (before == null && !gated) session = 0 }
                        // With the alarm on, a session lasts through short breaks until it is finished or cancelled.
                        val alarmOn = allowSetup && store.awayAlarm
                        if (!alarmOn) before = null
                        if (credit > 0) {
                            if (alarmOn && before == null) { before = store.progress(); if (!gated) session = 0 }
                            cancelled = false
                            store.add(credit, start)
                        }
                        val left = alarm.update(if (before != null && current == Mode.WATCH) found else Seen.PRESENT,
                            now, store.awaySeconds * 1000L, store.graceSeconds * 1000L)
                        if (left > 0 && now - lastBeep >= 1000) { lastBeep = now; tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 500) }
                        var lostSession = false
                        if (left == 0L) before?.let {
                            store.restore(it); before = null; lostSession = true; inSession = false
                            tone?.startTone(ToneGenerator.TONE_SUP_ERROR, 1500)
                        }
                        ContextCompat.getMainExecutor(activity).execute {
                            seen = s; recorded = count; session += credit; waitSeconds = pause
                            alarmLeft = if (left > 0) (left + 999) / 1000 else 0
                            if (lostSession) { session = 0; cancelled = true }
                            gestureMissing = missing
                            total = store.totalMs; tick(machine.counting)
                            // Stopped by gesture or cancelled while you were away: camera off too.
                            if (idle && !ScreenCast.running && !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) release()
                        }
                        // With gestures on, only a running session says whether you are studying.
                        val noteState = if (idle) 0 else if (machine.counting) 2 else 1
                        if (!disposed && allowSetup && noted != noteState) {
                            noted = noteState
                            if (!idle) notes.notify(1, studyNote(activity, machine.counting))
                            // The camera service's notification can't be removed, only made neutral.
                            else if (background != null) notes.notify(1, studyNote(activity, null))
                            else notes.cancel(1)
                        }
                        busy.set(false)
                    }
                }
            }
            image.close()
        }
        val future = ProcessCameraProvider.getInstance(activity)
        val selector = if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        fun bind() {
            if (disposed) return
            runCatching {
                val provider = future.get()
                if (!provider.isBound(analysis)) {
                    provider.unbindAll() // another screen of this app may hold the camera
                    provider.bindToLifecycle(background ?: activity, selector, analysis)
                }
            }.onFailure { lost = true }
        }
        future.addListener({ bind() }, ContextCompat.getMainExecutor(activity))
        release = {
            if (future.isDone) future.get().unbind(analysis)
            if (background != null) activity.stopService(Intent(activity, CameraService::class.java))
            notes.cancel(1); noted = null
            // Any session is over; its time is kept.
            before = null; alarmLeft = 0; inSession = false
        }
        /** Whether the camera should carry on now that the app is out of sight. */
        fun keepCamera(): Boolean {
            if (background == null) return false
            val dark = !activity.getSystemService(PowerManager::class.java).isInteractive
            val running = inSession || before != null || machine.counting
            return ScreenCast.running ||
                (running && (!dark || store.screenOff))
        }
        val onResume = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (background != null) ContextCompat.startForegroundService(activity, Intent(activity, CameraService::class.java))
                if (future.isDone) bind()
            }
            if (event == Lifecycle.Event.ON_STOP && !keepCamera()) release()
        }
        activity.lifecycle.addObserver(onResume)
        onDispose {
            disposed = true
            activity.lifecycle.removeObserver(onResume)
            background?.end()
            notes.cancel(1)
            if (background != null) activity.stopService(Intent(activity, CameraService::class.java))
            if (future.isDone) future.get().unbind(analysis)
            analysis.clearAnalyzer()
            // Queued behind any running frame, so nothing is submitted after shutdown.
            exec.execute { detectExec.execute { detector.close(); faces.close(); gestures?.close(); tone?.release() }; detectExec.shutdown() }; exec.shutdown()
        }
    }
    LaunchedEffect(Unit) {
        while (true) { delay(1000); lost = SystemClock.elapsedRealtime() - lastFrame > 3000 }
    }

    var calibrate by remember { mutableStateOf(false) }
    // Derived, so the panel doesn't redraw on every camera frame.
    val ratio by remember(view) { derivedStateOf { frame?.let { it.width.toFloat() / it.height } ?: 0.75f } }
    var streamMenu by remember { mutableStateOf(false) }
    val controls: @Composable () -> Unit = {
        Row {
            TextButton({ streamMenu = true }) { Text(if (Stream.available) "Stream" else "Camera") }
            if (allowSetup) TextButton({ calibrate = true }) { Text("Calibration") }
        }
    }
    if (streamMenu) StreamDialog(activity, store, camera = {
        TextButton({ back = !back; store.backCamera = back }) { Text(if (back) "Camera: Back" else "Camera: Front") }
        TextButton({ rotation = (rotation + 90) % 360; store.rotation = rotation }) { Text("Rotate: $rotation°") }
        TextButton({ flip = !flip; store.flip = flip }) { Text(if (flip) "Flip: On" else "Flip: Off") }
    }) { streamMenu = false }
    if (calibrate) AlertDialog(onDismissRequest = { calibrate = false }, title = { Text("Calibration") },
        confirmButton = { TextButton({ calibrate = false }) { Text("Close") } },
        text = {
            Column {
                Button({ mode = Mode.STUDY; calibrate = false }) { Text("Record studying (10 min)") }
                if (profile != null) TextButton({ mode = Mode.OTHER; calibrate = false }) { Text("Record distractions (2 min)") }
                var useScreen by remember { mutableStateOf(store.useScreen) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(useScreen, { useScreen = it; store.useScreen = it })
                    Text("Add this if you will use the screen of your camera device")
                }
                if (useScreen) Button({ setGaze = true; calibrate = false }) { Text("Calibrate eyes: look around the screen edges") }
            }
        })
    if (settingsOpen && allowSetup) BigPopup("Settings", onCloseSettings) {
                var leniencyInfo by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Leniency: ${"%.1f".format(leniency)}")
                    IconButton({ leniencyInfo = true }) { Icon(Icons.Filled.Info, "About leniency") }
                }
                Slider(leniency, { leniency = it; store.leniency = it }, valueRange = 0.7f..1.6f)
                if (leniencyInfo) AlertDialog(onDismissRequest = { leniencyInfo = false }, title = { Text("Leniency") },
                    confirmButton = { TextButton({ leniencyInfo = false }) { Text("OK") } },
                    text = {
                        Text("How closely you must match your study recording to count as studying.\n\n" +
                            "Higher (up to 1.6) forgives more: shifting in your seat still counts, but some distractions may too.\n\n" +
                            "Lower (down to 0.7) is stricter: fewer distractions slip through, but real study may be missed.\n\n" +
                            "1.0 is the normal setting. It only matters after you record studying, and it does not change " +
                            "phone detection or eye calibration.")
                    })
                Row { Switch(screenOff, { screenOff = it; store.screenOff = it }); Text(" Keep timing with screen off (camera stays on)") }
                if (Build.VERSION.SDK_INT >= 26) TextButton({
                    val channel = studyChannel(activity)
                    activity.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, channel))
                }) { Text("Notification settings") }
                Text("Start and stop sessions by gesture")
                Row {
                    (listOf("Off") + gestureNames.map { it.second }).forEachIndexed { i, label ->
                        FilterChip(gesture == i, {
                            gesture = i; store.gesture = i; inSession = false; before = null; alarmLeft = 0
                        }, { Text(label) })
                        Spacer(Modifier.width(8.dp))
                    }
                }
                var away by remember { mutableStateOf(store.awayAlarm) }
                Row { Switch(away, { away = it; store.awayAlarm = it; if (!it) { before = null; alarmLeft = 0 } }); Text(" Away alarm (cancels the session)") }
                if (away) {
                    var after by remember { mutableIntStateOf(store.awaySeconds) }
                    DurationButton("Beep after being away", after) { after = it.coerceAtLeast(10); store.awaySeconds = after }
                    var grace by remember { mutableIntStateOf(store.graceSeconds) }
                    Text("Time to get back once it beeps: ${grace}s")
                    Slider(grace.toFloat(), { grace = it.toInt(); store.graceSeconds = grace }, valueRange = 10f..30f, steps = 19)
                }
            if (Stream.available) {
                var on by remember { mutableStateOf(store.streaming) }
                Row { Switch(on, { on = it; Stream.enabled = it; store.streaming = it }); Text(" Stream to OBS") }
                if (on) {
                    var wifi by remember { mutableStateOf(store.wifiStream) }
                    Row { Switch(wifi, { wifi = it; store.wifiStream = it; Stream.wifi = it }); Text(" Also allow Wi-Fi") }
                    CopyRow("USB", "http://localhost:8080")
                    if (wifi) {
                        val ip by produceState<String?>(null) { while (true) { value = Stream.address(); delay(3000) } }
                        ip?.let { CopyRow("Wi-Fi", "http://$it:8080/?key=${store.streamToken}") } ?: Text("Wi-Fi: not connected")
                    }
                }
            }
                BackupControls(activity)
    }
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        frame?.let { bmp ->
            // With the overlay on, show what is streamed and let fingers move it.
            val shown = ScreenCast.compose(bmp)
            val drag = if (ScreenCast.running && ScreenCast.source == 1) Modifier.pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ -> ScreenCast.move(pan.x / size.width, pan.y / size.height, zoom) }
            } else Modifier
            Box(modifier, contentAlignment = Alignment.Center) {
                // Sized to the picture itself, so the hint sits in its corner.
                Box(Modifier.aspectRatio(ratio)) {
                    Image((if (ScreenCast.source == 1) shown else bmp).asImageBitmap(), null, Modifier.fillMaxSize().then(drag), contentScale = ContentScale.Fit)
                    if (allowSetup && gesture != 0 && !inSession && !gestureMissing) Icon(
                        if (gesture == 1) thumbIcon else palmIcon,
                        "Hold ${gestureNames.getOrNull(gesture - 1)?.second?.lowercase()} to start",
                        Modifier.align(Alignment.TopStart).padding(8.dp).size(32.dp), tint = Color.White.copy(alpha = 0.55f))
                }
            }
        }
    }
    // Today's total on the left, the session in the middle, the book on the right.
    val stats: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (store.dailyReset) LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM yyyy")) else "Total",
                    style = MaterialTheme.typography.labelMedium)
                Text(hms(total), style = MaterialTheme.typography.titleMedium)
            }
            Text(hms(session), style = MaterialTheme.typography.headlineLarge)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                val studying = seen == Seen.PRESENT && !lost
                Icon(if (studying) bookIcon else bookOffIcon, if (studying) "Studying" else "Not studying",
                    Modifier.size(32.dp), tint = if (studying) MaterialTheme.colorScheme.primary else Color(0xFFE5484D))
            }
        }
    }
    val panel: @Composable ColumnScope.() -> Unit = {
        header()
        if (lost) Text("Camera disconnected. Timer stopped.", color = MaterialTheme.colorScheme.error)
        if (alarmLeft > 0 && !lost) Text("Come back! Session is cancelled in ${alarmLeft}s", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleLarge)
        if (cancelled) Text("Session cancelled: you were away too long.", color = MaterialTheme.colorScheme.error)
        if (!wide) {
            stats()
            preview(Modifier.fillMaxWidth().aspectRatio(ratio))
        }
        controls()
        if (setGaze) Text("Keep your head still and move only your eyes around the screen’s edges…")
        if (mode != Mode.WATCH) {
            Text(if (mode == Mode.STUDY) "Study as you normally would: read, write, think, turn pages."
                else "Now do what you do when distracted: use your phone, look around, slouch.")
            Text("Recorded ${hms(recorded * 250L)} of ${hms(mode.target * 250L)}. Pauses when you're out of view.")
            Row {
                TextButton({ finish = true }, enabled = recorded >= mode.minimum) { Text("Finish early") }
                TextButton({ mode = Mode.WATCH; finish = false }) { Text("Cancel") }
            }
        } else {
            if (profile == null && !(store.useScreen && store.gaze(view) != null)) Text("Tap Calibration to record yourself studying")
            else if (waitSeconds > 0 && !lost) Text("Welcome back. Timer can start in ${waitSeconds}s")
            if (gestureMissing) Text("Gesture model missing")
            if (before != null) TextButton({ before = null; alarmLeft = 0; inSession = false }) { Text("Finish session (keep time)") }
        }
        // Room to scroll the last item clear of the floating buttons.
        if (allowSetup && !wide) Spacer(Modifier.height(80.dp))
    }
    // Wide screens stack like portrait: stats, then the camera as large as fits, then the buttons.
    if (wide) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(0.7f)) { stats() }
        preview(Modifier.weight(1f).fillMaxWidth())
        // Narrow enough to stay clear of the two floating buttons.
        Column(Modifier.fillMaxWidth(0.7f).heightIn(max = 180.dp).padding(top = 8.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, content = panel)
    } else Column(content = panel)
}

@Composable
private fun CopyRow(name: String, url: String) {
    val clipboard = LocalClipboardManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) { Text("$name: $url") }
        TextButton({ clipboard.setText(AnnotatedString(url)) }) { Text("Copy") }
    }
}
