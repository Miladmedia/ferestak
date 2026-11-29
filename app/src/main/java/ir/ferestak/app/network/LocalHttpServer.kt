package ir.ferestak.app.network

import android.content.Context
import ir.ferestak.app.core.model.SharedItem
import ir.ferestak.app.core.security.TokenManager
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalHttpServer(
    private val context: Context,
    private val bindIp: String,
    private val port: Int,
    private val tokenProvider: () -> String?,
    private val expiryProvider: () -> Long,
    private val itemsProvider: () -> List<SharedItem>,
    private val onClientActivity: (clientKey: String, bytesSent: Long) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val activeClients = ConcurrentHashMap<String, Long>()
    private val clientCounter = AtomicInteger(0)
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: ExecutorService? = null
    private var clientExecutor: ExecutorService? = null

    fun start(): Int {
        if (running.get()) return serverSocket?.localPort ?: port
        val socket = ServerSocket(port, 32, InetAddress.getByName(bindIp)).apply {
            reuseAddress = true
        }
        serverSocket = socket
        running.set(true)

        acceptExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ferestak-accept").apply { isDaemon = true }
        }
        clientExecutor = Executors.newCachedThreadPool { r ->
            Thread(r, "ferestak-client").apply { isDaemon = true }
        }

        acceptExecutor?.execute {
            while (running.get()) {
                try {
                    val client = socket.accept()
                    val key = "${client.inetAddress.hostAddress}:${client.port}:${clientCounter.incrementAndGet()}"
                    activeClients[key] = System.currentTimeMillis()
                    onClientActivity(key, 0L)
                    clientExecutor?.execute { handleClient(client, key) }
                } catch (_: IOException) {
                    if (!running.get()) break
                }
            }
        }
        return socket.localPort
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        acceptExecutor?.shutdownNow()
        clientExecutor?.shutdownNow()
        activeClients.clear()
    }

    private fun handleClient(socket: Socket, clientKey: String) {
        socket.use { sock ->
            sock.soTimeout = 30_000
            val input = sock.getInputStream()
            val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
            val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeResponse(out, 400, "text/plain; charset=utf-8", "Bad Request".toByteArray())
                return
            }
            val method = parts[0]
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            if (method != "GET" && method != "HEAD") {
                writeResponse(out, 405, "text/plain; charset=utf-8", "Method Not Allowed".toByteArray())
                return
            }

            val qIndex = rawTarget.indexOf('?')
            val path = if (qIndex >= 0) rawTarget.substring(0, qIndex) else rawTarget
            val query = if (qIndex >= 0) rawTarget.substring(qIndex + 1) else ""
            val queryParams = parseQuery(query)

            val providedToken = queryParams["token"]
            if (!TokenManager.isTokenValid(providedToken, tokenProvider(), expiryProvider())) {
                writeResponse(out, 403, "text/html; charset=utf-8", forbiddenHtml().toByteArray(StandardCharsets.UTF_8))
                return
            }

            val items = itemsProvider()
            when {
                path == "/" || path == "/index.html" -> {
                    val html = buildReceiverHtml(providedToken.orEmpty(), items)
                    writeResponse(out, 200, "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8), headOnly = method == "HEAD")
                }

                path == "/download-all.zip" -> {
                    streamZip(out, items, clientKey, headOnly = method == "HEAD")
                }

                path.startsWith("/file/") -> {
                    val id = URLDecoder.decode(path.removePrefix("/file/"), StandardCharsets.UTF_8.name())
                    val item = items.firstOrNull { it.id == id }
                    if (item == null) {
                        writeResponse(out, 404, "text/plain; charset=utf-8", "فایل یافت نشد یا حذف شده است".toByteArray(StandardCharsets.UTF_8))
                    } else {
                        streamSingleItem(out, item, headers["range"], clientKey, headOnly = method == "HEAD")
                    }
                }

                else -> {
                    writeResponse(out, 404, "text/plain; charset=utf-8", "Not Found".toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    private fun streamSingleItem(
        out: OutputStream,
        item: SharedItem,
        rangeHeader: String?,
        clientKey: String,
        headOnly: Boolean
    ) {
        val safeName = TokenManager.sanitizeFileName(item.displayName)
        val mime = item.mimeType.ifBlank { "application/octet-stream" }

        if (item.vcfContent != null) {
            val bytes = item.vcfContent.toByteArray(StandardCharsets.UTF_8)
            writeStreamHeaders(
                out = out,
                statusCode = 200,
                contentType = "text/vcard; charset=utf-8",
                fileName = safeName,
                contentLength = bytes.size.toLong(),
                acceptRanges = false
            )
            if (!headOnly) {
                out.write(bytes)
                out.flush()
                onClientActivity(clientKey, bytes.size.toLong())
            }
            return
        }

        val uri = item.uri ?: run {
            writeResponse(out, 404, "text/plain; charset=utf-8", "منبع فایل در دسترس نیست".toByteArray(StandardCharsets.UTF_8))
            return
        }

        val totalSize = item.sizeBytes.takeIf { it > 0L } ?: 0L
        val range = if (totalSize > 0L) parseRange(rangeHeader, totalSize) else null

        context.contentResolver.openInputStream(uri)?.use { rawIn ->
            if (range != null) {
                val (start, end) = range
                val length = end - start + 1
                skipFully(rawIn, start)
                writeStreamHeaders(
                    out = out,
                    statusCode = 206,
                    contentType = mime,
                    fileName = safeName,
                    contentLength = length,
                    acceptRanges = true,
                    contentRange = "bytes $start-$end/$totalSize"
                )
                if (!headOnly) {
                    val sent = copyLimited(rawIn, out, length, clientKey)
                    out.flush()
                    if (sent > 0L) onClientActivity(clientKey, sent)
                }
            } else {
                writeStreamHeaders(
                    out = out,
                    statusCode = 200,
                    contentType = mime,
                    fileName = safeName,
                    contentLength = if (totalSize > 0L) totalSize else -1L,
                    acceptRanges = totalSize > 0L
                )
                if (!headOnly) {
                    val sent = copyAll(rawIn, out, clientKey)
                    out.flush()
                    if (sent > 0L) onClientActivity(clientKey, sent)
                }
            }
        } ?: writeResponse(out, 410, "text/plain; charset=utf-8", "دسترسی به فایل ممکن نیست".toByteArray(StandardCharsets.UTF_8))
    }

    private fun streamZip(
        out: OutputStream,
        items: List<SharedItem>,
        clientKey: String,
        headOnly: Boolean
    ) {
        writeStreamHeaders(
            out = out,
            statusCode = 200,
            contentType = "application/zip",
            fileName = "ferestak-files.zip",
            contentLength = -1L,
            acceptRanges = false
        )
        if (headOnly) return

        var totalWritten = 0L
        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zipOut ->
            val usedNames = mutableSetOf<String>()
            for (item in items) {
                var entryName = TokenManager.sanitizeFileName(item.displayName)
                var idx = 1
                while (!usedNames.add(entryName)) {
                    entryName = "${idx++}_$entryName"
                }
                zipOut.putNextEntry(ZipEntry(entryName))
                if (item.vcfContent != null) {
                    val b = item.vcfContent.toByteArray(StandardCharsets.UTF_8)
                    zipOut.write(b)
                    totalWritten += b.size
                } else if (item.uri != null) {
                    context.contentResolver.openInputStream(item.uri)?.use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val r = input.read(buffer)
                            if (r <= 0) break
                            zipOut.write(buffer, 0, r)
                            totalWritten += r
                        }
                    }
                }
                zipOut.closeEntry()
            }
            zipOut.finish()
            zipOut.flush()
        }
        if (totalWritten > 0L) onClientActivity(clientKey, totalWritten)
    }

    private fun copyAll(input: InputStream, out: OutputStream, clientKey: String): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var chunk = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
            chunk += read
            if (chunk >= 512 * 1024) {
                onClientActivity(clientKey, chunk)
                chunk = 0L
            }
        }
        if (chunk > 0L) onClientActivity(clientKey, chunk)
        return total
    }

    private fun copyLimited(input: InputStream, out: OutputStream, maxBytes: Long, clientKey: String): Long {
        val buffer = ByteArray(64 * 1024)
        var remaining = maxBytes
        var total = 0L
        var chunk = 0L
        while (remaining > 0L) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
            total += read
            chunk += read
            if (chunk >= 512 * 1024) {
                onClientActivity(clientKey, chunk)
                chunk = 0L
            }
        }
        if (chunk > 0L) onClientActivity(clientKey, chunk)
        return total
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var left = bytesToSkip
        val buf = ByteArray(64 * 1024)
        while (left > 0L) {
            val skipped = input.skip(left)
            if (skipped > 0L) {
                left -= skipped
            } else {
                val read = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (read <= 0) break
                left -= read
            }
        }
    }

    private fun parseRange(rangeHeader: String?, fileSize: Long): Pair<Long, Long>? {
        if (rangeHeader.isNullOrBlank() || !rangeHeader.startsWith("bytes=")) return null
        val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()
        return try {
            if (startStr.isEmpty()) {
                val suffix = endStr.toLong()
                if (suffix <= 0L) return null
                val start = maxOf(0L, fileSize - suffix)
                start to (fileSize - 1)
            } else {
                val start = startStr.toLong()
                val end = if (endStr.isEmpty()) fileSize - 1 else minOf(fileSize - 1, endStr.toLong())
                if (start < 0L || start > end || end >= fileSize) null else start to end
            }
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun writeStreamHeaders(
        out: OutputStream,
        statusCode: Int,
        contentType: String,
        fileName: String,
        contentLength: Long,
        acceptRanges: Boolean,
        contentRange: String? = null
    ) {
        val statusText = if (statusCode == 206) "Partial Content" else "OK"
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $statusCode $statusText\r\n")
        sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Cache-Control: no-store\r\n")
        if (acceptRanges) sb.append("Accept-Ranges: bytes\r\n")
        if (contentRange != null) sb.append("Content-Range: $contentRange\r\n")
        if (contentLength >= 0L) sb.append("Content-Length: $contentLength\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        out.flush()
    }

    private fun writeResponse(
        out: OutputStream,
        statusCode: Int,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean = false
    ) {
        val statusText = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            410 -> "Gone"
            else -> "Error"
        }
        val headers = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        if (!headOnly) {
            out.write(body)
        }
        out.flush()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8.name())
                val v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name())
                k to v
            }
        }.toMap()
    }

    private fun forbiddenHtml(): String = """
        <!doctype html>
        <html lang="fa" dir="rtl">
        <head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>فرستک — دسترسی نامعتبر</title></head>
        <body style="font-family:sans-serif;padding:24px;text-align:center;">
          <h2>نشست نامعتبر یا منقضی‌شده</h2>
          <p>نشانی یا توکن دسترسی معتبر نیست یا فرستنده نشست را متوقف کرده است.</p>
        </body></html>
    """.trimIndent()

    private fun buildReceiverHtml(token: String, items: List<SharedItem>): String {
        val rows = items.joinToString("\n") { item ->
            val safeName = escapeHtml(item.displayName)
            val safeMime = escapeHtml(item.mimeType)
            val sizeKb = item.sizeBytes / 1024
            val url = "/file/${item.id}?token=$token"
            """
            <div class="card">
              <div class="meta">
                <div class="name">$safeName</div>
                <div class="sub">$safeMime • ${sizeKb} KB</div>
              </div>
              <a class="btn" href="$url" download="$safeName">دریافت فایل</a>
            </div>
            """.trimIndent()
        }

        return """
        <!doctype html>
        <html lang="fa" dir="rtl">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>فرستک — دریافت فایل</title>
          <style>
            body { margin:0; font-family: Vazirmatn, system-ui, sans-serif; background:#0f172a; color:#f8fafc; }
            .wrap { max-width:720px; margin:0 auto; padding:20px; }
            .box { background:rgba(30,41,59,.85); border:1px solid rgba(148,163,184,.25); border-radius:18px; padding:18px; margin-bottom:14px; }
            .card { display:flex; justify-content:space-between; align-items:center; gap:12px; background:rgba(15,23,42,.65); border-radius:14px; padding:14px; margin-top:10px; }
            .name { font-weight:700; word-break:break-word; }
            .sub { font-size:12px; color:#94a3b8; margin-top:4px; }
            .btn { background:#38bdf8; color:#0f172a; text-decoration:none; padding:10px 16px; border-radius:12px; font-weight:700; white-space:nowrap; }
            .zip-btn { display:inline-block; background:#22c55e; color:#052e16; text-decoration:none; padding:10px 16px; border-radius:12px; font-weight:700; margin-top:10px; }
            .hint { font-size:13px; color:#cbd5e1; line-height:1.7; }
          </style>
        </head>
        <body>
          <div class="wrap">
            <div class="box">
              <h2>فرستک — فایل‌های اشتراک‌گذاری‌شده</h2>
              <p class="hint">دریافت مستقیم از طریق شبکه محلی بدون نیاز به اینترنت. در iOS یا ویندوز ممکن است پیام «بدون اینترنت» نمایش داده شود که در شبکه محلی طبیعی است.</p>
              ${if (items.size > 1) """<a class="zip-btn" href="/download-all.zip?token=$token">دانلود همه به‌صورت ZIP</a>""" else ""}
            </div>
            ${if (items.isEmpty()) """<div class="box"><p class="hint">در حال حاضر فایلی برای اشتراک انتخاب نشده است.</p></div>""" else rows}
          </div>
        </body>
        </html>
        """.trimIndent()
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}
