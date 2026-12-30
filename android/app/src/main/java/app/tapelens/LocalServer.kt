package app.tapelens

import android.content.Context
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * A tiny loopback-only HTTP server that serves the bundled measuring screen.
 *
 * Why this exists: Chrome only exposes WebXR on a *secure context*. `https://` and
 * `localhost` / `127.0.0.1` qualify, `file://` does not reliably, and a WebView cannot
 * run WebXR at all. So the app carries its own HTML and hands it to Chrome over a
 * loopback socket — nothing ever leaves the phone, and no hosting is involved.
 */
internal class LocalServer(private val context: Context) {

    @Volatile
    private var socket: ServerSocket? = null

    @Volatile
    private var html: ByteArray? = null

    /** The port we actually managed to bind, or 0. */
    @Volatile
    var port: Int = 0
        private set

    val url: String get() = "http://127.0.0.1:$port/"

    val isRunning: Boolean get() = port != 0

    /** Binds and starts serving. Returns the URL, or null if no port could be bound. */
    fun start(): String? {
        stop()
        val bound = bind() ?: return null
        socket = bound
        thread(isDaemon = true, name = "tapelens-http") { acceptLoop(bound) }
        return url
    }

    fun stop() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        port = 0
    }

    private fun bind(): ServerSocket? {
        for (candidate in PREFERRED_PORTS) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress("127.0.0.1", candidate))
                port = candidate
                return s
            } catch (_: Exception) {
                // port in use — try the next one
            }
        }
        return null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                null
            } ?: continue
            thread(isDaemon = true, name = "tapelens-http-client") { respond(client) }
        }
    }

    private fun respond(client: Socket) {
        try {
            client.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            // Drain the headers; this server only ever sends one resource.
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }

            val isGet = requestLine.startsWith("GET ")
            val body = if (isGet) loadHtml() else ByteArray(0)
            val code = if (isGet) "200 OK" else "405 Method Not Allowed"

            val header = buildString {
                append("HTTP/1.1 ").append(code).append("\r\n")
                append("Content-Type: text/html; charset=utf-8\r\n")
                append("Content-Length: ").append(body.size).append("\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }

            val out = BufferedOutputStream(client.getOutputStream())
            out.write(header.toByteArray(Charsets.US_ASCII))
            if (body.isNotEmpty()) out.write(body)
            out.flush()
        } catch (_: Exception) {
            // A browser closing a connection early is not an error worth reporting.
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun loadHtml(): ByteArray {
        html?.let { return it }
        val bytes = context.assets.open("index.html").use { it.readBytes() }
        html = bytes
        return bytes
    }

    private companion object {
        val PREFERRED_PORTS = 8731..8791
    }
}
