package neth.iecal.curboxtablepresence

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * MJPEG over loopback only (127.0.0.1:8080). Reach it from a computer with
 * `adb forward tcp:8080 tcp:8080`. Frames are sent straight out of memory, never stored.
 */
object Stream {
    const val available = true
    @Volatile var enabled = false
        set(v) { field = v; if (v) start() else stop() }
    private val clients = CopyOnWriteArrayList<OutputStream>()
    @Volatile private var server: ServerSocket? = null
    val active get() = enabled && clients.isNotEmpty()

    private fun start() {
        if (server != null) return
        val s = runCatching { ServerSocket(8080, 2, InetAddress.getByName("127.0.0.1")) }.getOrNull() ?: return
        server = s
        Thread {
            try {
                while (true) {
                    val c = s.accept()
                    runCatching {
                        c.getInputStream().read(ByteArray(2048))
                        val o = c.getOutputStream()
                        o.write(("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=f\r\n" +
                            "Cache-Control: no-store\r\n\r\n").toByteArray())
                        o.flush(); clients.add(o)
                    }
                }
            } catch (_: IOException) { }
        }.start()
    }

    private fun stop() {
        runCatching { server?.close() }; server = null
        clients.forEach { runCatching { it.close() } }; clients.clear()
    }

    fun offer(frame: Bitmap) {
        if (!active) return
        val jpeg = ByteArrayOutputStream().also { frame.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
        val head = "--f\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.size}\r\n\r\n".toByteArray()
        for (o in clients) try { o.write(head); o.write(jpeg); o.write("\r\n".toByteArray()); o.flush() }
            catch (_: IOException) { clients.remove(o); runCatching { o.close() } }
    }
}
