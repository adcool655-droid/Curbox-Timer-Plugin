package neth.iecal.curboxtablepresence

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment

/** The shared device screen, and how it is mixed into the stream. Detection never sees it. */
object ScreenCast {
    var running by mutableStateOf(false)
    @Volatile var latest: Bitmap? = null
    /** 0 camera only, 1 screen placed over the camera, 2 screen only. */
    var source by mutableIntStateOf(0)
    /** Left, top and width of the overlay, as fractions of the camera frame. */
    @Volatile var x = 0.5f
    @Volatile var y = 0.05f
    @Volatile var width = 0.45f

    fun move(dx: Float, dy: Float, zoom: Float) {
        width = (width * zoom).coerceIn(0.15f, 1f)
        x = (x + dx).coerceIn(0f, 1f - width)
        y = (y + dy).coerceIn(0f, 0.95f)
    }

    fun compose(camera: Bitmap): Bitmap {
        val screen = latest
        if (!running || screen == null || source == 0) return camera
        if (source == 2) return screen
        val out = camera.copy(Bitmap.Config.ARGB_8888, true)
        val w = width * out.width
        val left = x * out.width
        val top = y * out.height
        Canvas(out).drawBitmap(screen, null, RectF(left, top, left + w, top + w * screen.height / screen.width), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}

class ScreenCastService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val thread = HandlerThread("screen").apply { start() }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("cast", "Screen sharing", NotificationManager.IMPORTANCE_LOW))
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "cast") else Notification.Builder(this)
        val note = b.setSmallIcon(android.R.drawable.ic_menu_share).setContentTitle("Your screen is being streamed").build()
        // The foreground type must be in place before the projection is taken.
        if (Build.VERSION.SDK_INT >= 29) startForeground(2, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(2, note)
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null || projection != null) { if (projection == null) stopSelf(); return START_NOT_STICKY }
        val handler = Handler(thread.looper)
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data) ?: run { stopSelf(); return START_NOT_STICKY }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() { override fun onStop() = stopSelf() }, Handler(Looper.getMainLooper()))
        val m = resources.displayMetrics
        val scale = minOf(1f, 1280f / maxOf(m.widthPixels, m.heightPixels))
        val w = (m.widthPixels * scale).toInt()
        val h = (m.heightPixels * scale).toInt()
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { image ->
                val plane = image.planes[0]
                val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                ScreenCast.latest = Bitmap.createBitmap(padded, 0, 0, w, h)
            }
        }, handler)
        display = p.createVirtualDisplay("obs", w, h, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        ScreenCast.running = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ScreenCast.running = false; ScreenCast.latest = null
        display?.release(); reader?.close(); projection?.stop(); thread.quitSafely()
        super.onDestroy()
    }
}

@Composable
fun StreamDialog(context: Context, store: Store, camera: @Composable () -> Unit, onClose: () -> Unit) {
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val data = it.data
        if (it.resultCode == Activity.RESULT_OK && data != null) {
            androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, ScreenCastService::class.java).putExtra("data", data))
            store.streaming = true; Stream.enabled = true
        }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text(if (Stream.available) "Stream" else "Camera") },
        confirmButton = { TextButton(onClose) { Text("Done") } },
        text = {
            Column {
                camera()
                if (Stream.available) {
                    listOf("Camera only", "Camera + device screen", "Device screen only").forEachIndexed { i, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(ScreenCast.source == i, {
                                ScreenCast.source = i
                                if (i == 0) context.stopService(Intent(context, ScreenCastService::class.java))
                                else if (!ScreenCast.running) consent.launch(context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
                            })
                            Text(name)
                        }
                    }
                    if (ScreenCast.source == 1) Text("Drag on the preview to move the screen; pinch to resize.")
                }
            }
        })
}
