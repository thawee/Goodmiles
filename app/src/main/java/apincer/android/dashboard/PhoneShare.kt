package apincer.android.dashboard

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.concurrent.thread

/** One file offered to the phone. [bytes] is read when the phone asks, so the page always hands over the latest. */
class SharedFile(
    val path: String,
    val title: String,
    val name: String,
    val type: String,
    val copyable: Boolean,
    val size: () -> Long? = { null },
    val bytes: () -> ByteArray?,
)

/**
 * Hands the test results and the drive log to a phone on the same Wi-Fi, without a file manager or an account. It
 * listens only on [address], answers only GET for [files] and the page listing them, and only under a random path that
 * the QR code carries. It runs from construction until [close]. [opened] is called with each title fetched, or null for
 * the page, on a background thread.
 */
class PhoneShare(private val address: InetAddress, private val files: List<SharedFile>, private val opened: (String?) -> Unit = {}) : Closeable {
    private val key = ByteArray(10).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val socket = ServerSocket(0, 8, address)
    // A phone's browser holds spare connections open, so one idle connection must not block the next.
    private val workers = Executors.newFixedThreadPool(4)
    val url = "http://${address.hostAddress}:${socket.localPort}/$key/"

    init {
        thread(name = "PhoneShare", isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: IOException) { break }
                try {
                    workers.execute { client.use { runCatching { answer(it) } } }
                } catch (_: RejectedExecutionException) {
                    client.close()
                }
            }
        }
    }

    override fun close() {
        socket.close()
        workers.shutdownNow()
    }

    private fun answer(client: Socket) {
        client.soTimeout = 5_000
        val request = client.getInputStream().requestHead()?.lineSequence()?.first()?.split(' ') ?: return
        val path = request.getOrNull(1).orEmpty()
        val file = files.firstOrNull { path == "/$key/${it.path}" }
        when {
            request[0] != "GET" -> client.send("405 Method Not Allowed", TEXT, "Not allowed".toByteArray())
            path == "/$key/" -> {
                client.send("200 OK", "text/html; charset=utf-8", page(files).toByteArray())
                opened(null)
            }
            else -> {
                val bytes = file?.bytes?.invoke()
                if (bytes == null) return client.send("404 Not Found", TEXT, "Not found".toByteArray())
                client.send("200 OK", file.type, bytes, "Content-Disposition: attachment; filename=\"${file.name}\"\r\n")
                opened(file.title)
            }
        }
    }

    private fun Socket.send(status: String, type: String, body: ByteArray, extra: String = "") = getOutputStream().run {
        write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n" +
            "Referrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n$extra\r\n").toByteArray())
        write(body)
        flush()
    }

    private companion object {
        const val TEXT = "text/plain; charset=utf-8"
    }
}

/** The request up to its blank line, or null when it ends early or is too long to be a browser's. */
private fun InputStream.requestHead(): String? {
    val head = StringBuilder()
    while (!head.endsWith("\r\n\r\n")) {
        val c = read()
        if (c < 0 || head.length >= 16 * 1024) return null
        head.append(c.toChar())
    }
    return head.toString()
}

private fun page(files: List<SharedFile>): String {
    val parts = files.mapNotNull { f ->
        val size: Long
        val copy: String
        if (f.copyable) {
            val bytes = f.bytes() ?: return@mapNotNull null
            size = bytes.size.toLong()
            copy = "<button onclick=\"c(this)\">Copy</button><textarea readonly rows=12>${String(bytes).html()}</textarea>"
        } else {
            size = f.size() ?: f.bytes()?.size?.toLong() ?: return@mapNotNull null
            copy = ""
        }
        "<section><h2>${f.title.html()}</h2><p>${(size + 1023) / 1024} KB</p><a href=\"${f.path}\">Download</a>$copy</section>"
    }
    // The clipboard API needs HTTPS, so Copy selects the text and uses the older command.
    return """<!DOCTYPE html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Goodmiles</title>
<style>:root{color-scheme:light dark}body{font:17px system-ui;max-width:640px;margin:0 auto;padding:20px}section{margin:24px 0}h2{margin:0}
a,button{display:inline-block;font:600 17px system-ui;padding:14px 20px;margin:0 8px 12px 0;border:0;border-radius:12px;background:#2458b8;color:#fff;text-decoration:none}
textarea{width:100%;box-sizing:border-box;font:13px monospace}</style>
<h1>Goodmiles</h1>${parts.joinToString("").ifEmpty { "<p>Nothing recorded yet.</p>" }}<p>This page works only while the QR code is on the head unit.</p>
<script>function c(b){var t=b.nextElementSibling;t.focus();t.setSelectionRange(0,t.value.length);b.textContent=document.execCommand('copy')?'Copied':'Select the text and copy it'}</script></html>"""
}

private fun String.html() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/**
 * The head unit's address on Wi-Fi, its own hotspot or a cable. Mobile data and VPN addresses are left out: a phone
 * beside it cannot reach them.
 */
fun localAddress(): InetAddress? = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { n -> n.isUp && !n.isLoopback && !n.isPointToPoint && DISTANT_LINKS.none { n.name.startsWith(it) } }
        // Head units name their Wi-Fi in different ways, so the usual name is only preferred.
        .sortedBy { !it.name.startsWith("wlan") }
        .flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
}.getOrNull()

private val DISTANT_LINKS = listOf("rmnet", "r_rmnet", "ccmni", "radio", "pdp", "ppp", "wwan", "v4-", "tun", "dummy")
