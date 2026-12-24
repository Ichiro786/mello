package app.mello.diagnostics

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Serves the redacted report to a phone or computer on the same network, only while the
 * diagnostics screen is open. The path carries a random 128-bit token, so a device on the LAN
 * that does not see the screen cannot guess it. Read-only; one request at a time.
 */
class ReportServer(private val body: () -> String) {
    val token: String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    @Volatile private var active: Socket? = null
    private var socket: ServerSocket? = null

    /** Starts listening; returns the URL to show, or null without a LAN address. */
    fun start(): String? {
        val address = lanAddress() ?: return null
        val server = ServerSocket(0, 4, address)
        socket = server
        thread(name = "MelloReportServer", isDaemon = true) {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (_: java.io.IOException) { break }
                active = client
                runCatching { client.use { if (!server.isClosed) serve(it) } }
                active = null
            }
        }
        return "http://${address.hostAddress}:${server.localPort}/$token/report.json"
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        runCatching { active?.close() }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 5_000
        val input = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.US_ASCII))
        val request = StringBuilder()
        while (true) {
            val ch = input.read()
            if (ch < 0 || request.length >= 512) return
            if (ch == 10 || ch == 13) break
            request.append(ch.toChar())
        }
        val path = request.toString().split(' ').getOrNull(1) ?: ""
        val ok = request.startsWith("GET ") && (path == "/$token/report.json" || path == "/$token/")
        val payload = if (ok) body().toByteArray(Charsets.UTF_8) else "Not found".toByteArray()
        val head = buildString {
            append(if (ok) "HTTP/1.1 200 OK\r\n" else "HTTP/1.1 404 Not Found\r\n")
            append(if (ok) "Content-Type: application/json; charset=utf-8\r\n" else "Content-Type: text/plain\r\n")
            if (ok) append("Content-Disposition: attachment; filename=\"mello-diagnostics.json\"\r\n")
            append("Cache-Control: no-store\r\nConnection: close\r\nContent-Length: ${payload.size}\r\n\r\n")
        }
        client.getOutputStream().apply {
            write(head.toByteArray())
            write(payload)
            flush()
        }
    }

    private fun lanAddress(): InetAddress? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    }.getOrNull()
}
