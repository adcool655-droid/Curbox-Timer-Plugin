package neth.iecal.curboxtablepresence

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.SystemClock
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

fun frontCameraId(c: Context): String {
    val m = c.getSystemService(CameraManager::class.java)
    return m.cameraIdList.firstOrNull {
        m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
    } ?: "none"
}

fun hms(ms: Long) = "%02d:%02d:%02d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60)

/** Calibration and live status. onTick reports (counting now) after every frame. */
@Composable
fun PresenceScreen(activity: ComponentActivity, onTick: (Boolean) -> Unit = {}) {
    val store = remember { Store(activity) }
    val camera = remember { frontCameraId(activity) + if (Stream.available) "-hd" else "" }
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    if (!allowed) {
        Column { Text("Camera permission is missing."); Button({ ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") } }
        return
    }
    var frame by remember { mutableStateOf<Bitmap?>(null) }
    var zone by remember { mutableStateOf(store.zone(camera)) }
    var table by remember { mutableStateOf(store.table(camera)) }
    var calibrating by remember { mutableStateOf(zone == null) }
    var seen by remember { mutableStateOf(Seen.UNCERTAIN) }
    var person by remember { mutableStateOf<Box?>(null) }
    var session by remember { mutableLongStateOf(0) }
    var total by remember { mutableLongStateOf(store.totalMs) }
    var lastFrame by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lost by remember { mutableStateOf(false) }
    val tick by rememberUpdatedState(onTick)

    DisposableEffect(Unit) {
        if (Stream.available) Stream.enabled = store.streamOn
        val exec = Executors.newSingleThreadExecutor()
        val detector = PersonDetector(activity)
        val machine = PresenceMachine()
        var start = 0L
        var processed = 0L
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(if (Stream.available) Size(1280, 720) else Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
        analysis.setAnalyzer(exec) { image ->
            val now = SystemClock.elapsedRealtime()
            val detect = now - processed >= 250
            if (detect || Stream.active) {
                val m = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                val raw = image.toBitmap()
                val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                Stream.offer(bmp)
                if (detect) {
                processed = now
                val z = zone
                val (s, box) = if (z == null || calibrating) Seen.UNCERTAIN to null
                    else runCatching { detector.judge(bmp, z) }.getOrDefault(Seen.UNCERTAIN to null)
                val was = machine.counting
                val credit = machine.update(s, now)
                if (machine.counting && !was) { start = System.currentTimeMillis(); session = 0 }
                if (credit > 0) store.add(credit, start)
                ContextCompat.getMainExecutor(activity).execute {
                    frame = bmp; seen = s; person = box; session += credit
                    total = store.totalMs; lastFrame = now; tick(machine.counting)
                }
            }
            }
            image.close()
        }
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            runCatching { future.get().bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, analysis) }
                .onFailure { lost = true }
        }, ContextCompat.getMainExecutor(activity))
        onDispose {
            if (future.isDone) future.get().unbind(analysis)
            Stream.enabled = false; analysis.clearAnalyzer(); exec.execute { detector.close() }; exec.shutdown()
        }
    }
    LaunchedEffect(Unit) {
        while (true) { delay(1000); lost = SystemClock.elapsedRealtime() - lastFrame > 3000 }
    }

    var drawZone by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf(Offset.Zero) }
    Column {
        if (lost) Text("Camera disconnected. Timer stopped.", color = Color.Red)
        frame?.let { bmp ->
            Box(Modifier.fillMaxWidth().aspectRatio(bmp.width.toFloat() / bmp.height)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize().pointerInput(calibrating, drawZone) {
                    if (calibrating) detectDragGestures(onDragStart = { from = it }) { c, _ ->
                        val a = from; val p = c.position
                        val box = Box((minOf(a.x, p.x) / size.width).coerceIn(0f, 1f), (minOf(a.y, p.y) / size.height).coerceIn(0f, 1f),
                            (maxOf(a.x, p.x) / size.width).coerceIn(0f, 1f), (maxOf(a.y, p.y) / size.height).coerceIn(0f, 1f))
                        if (drawZone) zone = box else table = box
                    }
                }) {
                    fun draw(b: Box?, color: Color) { if (b != null) drawRect(color,
                        Offset(b.l * size.width, b.t * size.height),
                        androidx.compose.ui.geometry.Size((b.r - b.l) * size.width, (b.b - b.t) * size.height), style = Stroke(5f)) }
                    draw(table, Color.Yellow); draw(zone, Color.Green); draw(person, Color.White)
                }
            }
        }
        if (calibrating) {
            Text(if (drawZone) "Sit normally. Drag a box where your head and torso are." else "Drag a box around the table edge.")
            val ok = table != null && (!drawZone || (zone?.area ?: 0f) > 0.02f)
            Button(enabled = ok, onClick = {
                if (!drawZone) drawZone = true
                else { store.calibrate(camera, table!!, zone!!); zone = store.zone(camera); table = store.table(camera); calibrating = false }
            }) { Text(if (drawZone) "Save" else "Next") }
        } else {
            Text("Calibrated ✓   ${if (lost) Seen.UNCERTAIN else seen}", style = MaterialTheme.typography.titleLarge)
            Text("Session ${hms(session)}", style = MaterialTheme.typography.headlineMedium)
            Text("${if (store.dailyReset) "Today" else "Total"} ${hms(total)} of ${store.targetMinutes} min")
            store.pendingNote(camera)?.let { Text(it) }
            TextButton({ calibrating = true; drawZone = false }) { Text("Recalibrate") }
            if (Stream.available) {
                var on by remember { mutableStateOf(store.streamOn) }
                Row { Switch(on, { on = it; Stream.enabled = it; store.streamOn = it }); Text(" Stream to OBS over USB (localhost:8080)") }
            }
        }
    }
}
