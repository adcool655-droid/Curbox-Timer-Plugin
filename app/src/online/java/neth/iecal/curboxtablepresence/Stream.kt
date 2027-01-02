package neth.iecal.curboxtablepresence

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * MJPEG on port 8080. USB: `adb forward tcp:8080 tcp:8080`. Wi-Fi (opt-in) also needs ?key=token.
 * Only the newest frame is kept at each step, so a slow link drops frames instead of lagging.
 */
object Stream {
    const val available = true
    private const val PORT = 8080

    @Volatile var token = ""
    @Volatile var enabled = false
        set(v) { field = v; if (v) start() else stop() }
    @Volatile var wifi = false
        set(v) { if (field == v) return; field = v; if (enabled) { stop(); start() } }

    private class Client(val socket: Socket) { val next = ArrayBlockingQueue<ByteArray>(1) }
    private val clients = CopyOnWriteArrayList<Client>()
    private val slots = Semaphore(6)
    private val pending = ArrayBlockingQueue<Bitmap>(1)
    @Volatile private var server: ServerSocket? = null
    val active get() = enabled && clients.isNotEmpty()

    init { thread(isDaemon = true) { while (true) encode(pending.take()) } }

    /** Never blocks the camera thread. */
    fun offer(frame: Bitmap) {
        if (!active) return
        pending.poll(); pending.offer(frame)
    }

    private fun encode(frame: Bitmap) {
        val jpeg = ByteArrayOutputStream(64 * 1024).also { frame.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
        val packet = ByteArrayOutputStream(jpeg.size + 128).apply {
            write("--f\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.size}\r\n\r\n".toByteArray())
            write(jpeg); write("\r\n".toByteArray())
        }.toByteArray()
        for (c in clients) { c.next.poll(); c.next.offer(packet) }
    }

    @Synchronized private fun start() {
        if (server != null) return
        val s = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(if (wifi) "0.0.0.0" else "127.0.0.1", PORT))
            }
        }.getOrNull() ?: return
        server = s
        thread {
            try {
                while (true) {
                    val socket = s.accept()
                    if (!slots.tryAcquire()) { socket.close(); continue }
                    thread {
                        try { serve(Client(socket), s) }
                        catch (_: IOException) { }
                        finally { runCatching { socket.close() }; slots.release() }
                    }
                }
            } catch (_: IOException) { }
        }
    }

    private fun serve(c: Client, owner: ServerSocket) {
        val socket = c.socket
        socket.soTimeout = 3000
        socket.tcpNoDelay = true
        socket.sendBufferSize = 64 * 1024
        val buf = ByteArray(2048)
        var n = 0
        while (n < buf.size && '\n'.code.toByte() !in buf.copyOf(n)) {
            val got = socket.getInputStream().read(buf, n, buf.size - n)
            if (got < 0) return
            n += got
        }
        val path = String(buf, 0, n).substringBefore("\r\n").split(" ").getOrNull(1)
        val out = socket.getOutputStream()
        if (!socket.inetAddress.isLoopbackAddress && (token.isEmpty() || path != "/?key=$token")) {
            out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".toByteArray())
            return
        }
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=f\r\n" +
            "Cache-Control: no-store\r\n\r\n").toByteArray())
        clients.add(c)
        try {
            // The server check ends this client if streaming was stopped or rebound.
            while (server === owner) {
                val packet = c.next.poll(1, TimeUnit.SECONDS) ?: continue
                out.write(packet)
            }
        } finally { clients.remove(c) }
    }

    @Synchronized private fun stop() {
        runCatching { server?.close() }; server = null
        clients.forEach { runCatching { it.socket.close() } }; clients.clear()
    }

    /** The phone's Wi-Fi or hotspot IPv4 address, if it has one. */
    fun address(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { nic -> nic.isUp && listOf("wlan", "swlan", "ap").any { nic.name.startsWith(it) } }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address }?.hostAddress
    }.getOrNull()
}
