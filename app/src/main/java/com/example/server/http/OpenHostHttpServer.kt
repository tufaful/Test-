package com.example.server.http

import com.example.core.network.NetworkUtils
import com.example.core.security.SecurityUtils
import com.example.database.SiteEntity
import com.example.filedrop.FileDropHandler
import com.example.inspector.RequestInspectorStore
import com.example.runtime.php.PhpRuntimeManager
import com.example.runtime.php.PhpRuntimeStatus
import com.example.transfer.FileTransferHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import org.json.JSONObject

enum class ServerMode { WEBSITE, TRANSFER, FILE_DROP }

/**
 * First-party pure-Kotlin HTTP/1.1 server for OpenHost.
 * Supports static hosting, Range (206), HEAD, GZIP, CORS, ETag/304, SPA fallback,
 * custom 404, directory listing, live reload, Basic Auth (PBKDF2), PHP CGI delegation,
 * Wi-Fi File Transfer, and File Drop.
 */
class OpenHostHttpServer(
    val serverName: String,
    val port: Int,
    val bindHost: String,
    val mode: ServerMode,
    private val siteConfig: SiteEntity? = null,
    private val phpRuntime: PhpRuntimeManager? = null,
    private val transferHandler: FileTransferHandler? = null,
    private val dropHandler: FileDropHandler? = null,
    private val inspector: RequestInspectorStore? = null,
    private val maxBodyBytes: Long = 32L * 1024 * 1024
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val reloadToken = AtomicLong(1L)

    @Volatile
    var isRunning: Boolean = false
        private set

    fun notifyFileChanged() {
        reloadToken.incrementAndGet()
    }

    fun start(): Result<Unit> = runCatching {
        if (isRunning) return@runCatching
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(InetAddress.getByName(bindHost), port), 64)
        serverSocket = ss
        isRunning = true
        acceptJob = scope.launch {
            while (isActive && isRunning) {
                try {
                    val client = ss.accept()
                    launch { handleClient(client) }
                } catch (_: Exception) {
                    if (!isRunning) break
                }
            }
        }
    }

    fun stop() {
        isRunning = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
    }

    private fun handleClient(socket: Socket) {
        val startMs = System.currentTimeMillis()
        val clientIp = socket.inetAddress?.hostAddress ?: "unknown"
        var method = "GET"
        var path = "/"
        var query = ""
        var headers = emptyMap<String, String>()
        var rawBodyStr = ""
        var statusCode = 500
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val reqLine = readAsciiLine(input) ?: return
            val parts = reqLine.split(' ')
            if (parts.size < 2) {
                sendSimpleResponse(output, 400, "Bad Request", "Malformed HTTP request line.", headOnly = false)
                statusCode = 400
                return
            }
            method = parts[0].uppercase()
            val fullTarget = parts[1]
            path = fullTarget.substringBefore('?')
            query = if ('?' in fullTarget) fullTarget.substringAfter('?') else ""

            val hdrMap = linkedMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    hdrMap[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }
            headers = hdrMap

            val isChunked = hdrMap["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
            val contentLength = hdrMap["content-length"]?.toLongOrNull() ?: 0L
            if (!isChunked && contentLength > maxBodyBytes) {
                sendSimpleResponse(output, 413, "Payload Too Large", "Request exceeds ${NetworkUtils.formatBytes(maxBodyBytes)} limit.", method == "HEAD")
                statusCode = 413
                return
            }
            val bodyBytes = when {
                isChunked -> readChunkedBody(input, maxBodyBytes) ?: run {
                    sendSimpleResponse(output, 413, "Payload Too Large", "Chunked request exceeds ${NetworkUtils.formatBytes(maxBodyBytes)} limit.", method == "HEAD")
                    statusCode = 413
                    return
                }
                contentLength > 0L -> readExactBytes(input, contentLength.toInt())
                else -> ByteArray(0)
            }
            val contentType = hdrMap["content-type"].orEmpty()
            rawBodyStr = if (contentType.contains("multipart/form-data", true)) {
                "[multipart upload: ${bodyBytes.size} bytes]"
            } else {
                String(bodyBytes, StandardCharsets.UTF_8)
            }

            if (method == "OPTIONS" && (siteConfig?.corsEnabled == true || mode != ServerMode.WEBSITE)) {
                sendCorsPreflight(output)
                statusCode = 204
                return
            }

            val remotePort = socket.port
            val localIp = socket.localAddress?.hostAddress ?: bindHost
            statusCode = when (mode) {
                ServerMode.WEBSITE -> handleWebsiteRequest(method, path, query, hdrMap, bodyBytes, output, clientIp, remotePort, localIp)
                ServerMode.TRANSFER -> handleTransferRequest(method, path, hdrMap, bodyBytes, output)
                ServerMode.FILE_DROP -> handleDropRequest(method, path, hdrMap, bodyBytes, output, clientIp)
            }
        } catch (_: Exception) {
            runCatching {
                val out = BufferedOutputStream(socket.getOutputStream())
                sendSimpleResponse(out, 500, "Internal Server Error", "Unexpected server error.", method == "HEAD")
            }
        } finally {
            inspector?.record(
                siteName = serverName,
                method = method,
                path = path,
                queryString = query,
                headers = headers,
                rawBody = rawBodyStr,
                statusCode = statusCode,
                latencyMs = System.currentTimeMillis() - startMs,
                clientIp = clientIp
            )
            runCatching { socket.close() }
        }
    }

    private fun handleWebsiteRequest(
        method: String,
        path: String,
        query: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray,
        output: OutputStream,
        clientIp: String,
        remotePort: Int = 0,
        serverAddr: String = bindHost
    ): Int {
        val site = siteConfig ?: return sendSimple(output, 500, "Internal Server Error", "Missing site config", method == "HEAD")
        val cors = site.corsEnabled
        val headOnly = method == "HEAD"

        if (site.authEnabled) {
            val creds = SecurityUtils.parseBasicAuthHeader(headers["authorization"])
            val valid = creds != null &&
                creds.first == (site.authUsername ?: "") &&
                SecurityUtils.verifySecret(creds.second, site.authPasswordHash, site.authSalt)
            if (!valid) {
                sendResponse(
                    output = output,
                    status = 401,
                    reason = "Unauthorized",
                    mimeType = "text/plain; charset=utf-8",
                    bytes = "Authentication required.".toByteArray(StandardCharsets.UTF_8),
                    extraHeaders = mapOf("WWW-Authenticate" to "Basic realm=\"OpenHost\""),
                    headOnly = headOnly,
                    cors = cors
                )
                return 401
            }
        }

        if (path == "/__openhost_reload") {
            sendResponse(
                output = output,
                status = 200,
                reason = "OK",
                mimeType = "text/plain; charset=utf-8",
                bytes = reloadToken.get().toString().toByteArray(StandardCharsets.UTF_8),
                extraHeaders = mapOf("Cache-Control" to "no-store"),
                headOnly = headOnly,
                cors = cors
            )
            return 200
        }

        val rootDir = File(site.rootPath)
        val resolved = SecurityUtils.resolveSafePath(rootDir, path)
            ?: return sendSimple(output, 403, "Forbidden", "Access denied.", headOnly, cors)

        var target = resolved
        if (target.isDirectory) {
            val indexPhp = File(target, "index.php")
            val indexHtml = File(target, "index.html")
            val phpReady = phpRuntime?.detectRuntime() is PhpRuntimeStatus.Ready
            target = when {
                indexPhp.exists() && (phpReady || !indexHtml.exists()) -> indexPhp
                indexHtml.exists() -> indexHtml
                indexPhp.exists() -> indexPhp
                site.directoryListing -> return sendDirectoryListing(target, rootDir, path, output, headOnly, cors)
                else -> return sendSimple(output, 403, "Forbidden", "Directory listing disabled.", headOnly, cors)
            }
        }

        if (!target.exists()) {
            if (site.spaFallback && !path.substringAfterLast('/').contains('.')) {
                val spaIndex = File(rootDir, "index.html")
                if (spaIndex.exists()) {
                    return serveStaticFile(spaIndex, headers, output, headOnly, site)
                }
            }
            val custom404 = site.custom404Path?.takeIf { it.isNotBlank() }?.let {
                SecurityUtils.resolveSafePath(rootDir, "/$it")
            }
            if (custom404 != null && custom404.exists() && custom404.isFile) {
                val bytes = custom404.readBytes()
                sendResponse(output, 404, "Not Found", "text/html; charset=utf-8", bytes, headOnly = headOnly, cors = cors)
                return 404
            }
            return sendSimple(output, 404, "Not Found", "File not found: $path", headOnly, cors)
        }

        if (target.extension.equals("php", ignoreCase = true)) {
            return servePhpFile(target, rootDir, method, path, query, headers, bodyBytes, output, clientIp, remotePort, serverAddr, cors, headOnly)
        }

        return serveStaticFile(target, headers, output, headOnly, site)
    }

    private fun servePhpFile(
        phpFile: File,
        rootDir: File,
        method: String,
        path: String,
        query: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray,
        output: OutputStream,
        clientIp: String,
        remotePort: Int,
        serverAddr: String,
        cors: Boolean,
        headOnly: Boolean
    ): Int {
        val runtime = phpRuntime
        val statusInfo = runtime?.detectRuntime()
        if (runtime == null || statusInfo !is PhpRuntimeStatus.Ready) {
            val msg = "PHP 8.4 native runtime (libphp.so / libphp_cgi.so) is not bundled in this build.\n" +
                "Run native/php-build/build_php_android.sh with Android NDK r27+ to enable live PHP execution."
            sendResponse(output, 503, "Service Unavailable", "text/plain; charset=utf-8", msg.toByteArray(StandardCharsets.UTF_8), headOnly = headOnly, cors = cors)
            return 503
        }
        val env = buildMap {
            put("REDIRECT_STATUS", "200")
            put("GATEWAY_INTERFACE", "CGI/1.1")
            put("SERVER_PROTOCOL", "HTTP/1.1")
            put("SERVER_SOFTWARE", "OpenHost/1.0")
            put("SERVER_NAME", headers["host"]?.substringBefore(':') ?: "localhost")
            put("SERVER_ADDR", serverAddr)
            put("SERVER_PORT", port.toString())
            put("REQUEST_METHOD", method)
            put("REQUEST_URI", if (query.isNotBlank()) "$path?$query" else path)
            put("QUERY_STRING", query)
            put("SCRIPT_NAME", path)
            put("PHP_SELF", path)
            put("SCRIPT_FILENAME", phpFile.canonicalPath)
            put("DOCUMENT_ROOT", rootDir.canonicalPath)
            put("REMOTE_ADDR", clientIp)
            put("REMOTE_PORT", remotePort.toString())
            put("CONTENT_TYPE", headers["content-type"].orEmpty())
            put("CONTENT_LENGTH", bodyBytes.size.toString())
            headers.forEach { (k, v) ->
                if (!k.equals("content-type", true) && !k.equals("content-length", true)) {
                    put("HTTP_" + k.uppercase().replace('-', '_'), v)
                }
            }
        }
        val raw = runBlocking {
            runtime.executeCgiRequest(phpFile, rootDir, bodyBytes, env, 15)
        }
        if (!raw.runtimeAvailable) {
            sendResponse(output, 503, "Service Unavailable", "text/plain; charset=utf-8", raw.stderr.toByteArray(StandardCharsets.UTF_8), headOnly = headOnly, cors = cors)
            return 503
        }
        if (raw.exitCode != 0 && raw.stdoutBytes.isEmpty()) {
            val errBody = raw.stderr.ifBlank { "PHP execution failed (exit ${raw.exitCode})." }
            sendResponse(output, 500, "Internal Server Error", "text/plain; charset=utf-8", errBody.toByteArray(StandardCharsets.UTF_8), headOnly = headOnly, cors = cors)
            return 500
        }
        val parsed = if (statusInfo.cgiBinaryPath != null) {
            com.example.runtime.php.PhpCgiResponseParser.parse(raw.stdoutBytes)
        } else {
            val text = String(raw.stdoutBytes, StandardCharsets.UTF_8)
            val mime = if (text.trimStart().startsWith("{") || text.trimStart().startsWith("[")) {
                "application/json; charset=utf-8"
            } else {
                "text/html; charset=utf-8"
            }
            com.example.runtime.php.ParsedCgiResponse(
                statusCode = if (raw.exitCode == 0) 200 else 500,
                statusReason = if (raw.exitCode == 0) "OK" else "Internal Server Error",
                headers = listOf("Content-Type" to mime),
                bodyBytes = raw.stdoutBytes
            )
        }
        val sb = StringBuilder("HTTP/1.1 ${parsed.statusCode} ${parsed.statusReason}\r\n")
        parsed.headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("Content-Length: ${parsed.bodyBytes.size}\r\n")
        sb.append("Connection: close\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        if (cors && parsed.headers.none { it.first.equals("Access-Control-Allow-Origin", true) }) {
            sb.append("Access-Control-Allow-Origin: *\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        if (!headOnly && parsed.bodyBytes.isNotEmpty()) output.write(parsed.bodyBytes)
        output.flush()
        return parsed.statusCode
    }

    private fun serveStaticFile(
        file: File,
        headers: Map<String, String>,
        output: OutputStream,
        headOnly: Boolean,
        site: SiteEntity
    ): Int {
        val mime = NetworkUtils.mimeTypeFor(file.name)
        val fileLen = file.length()
        val etag = "\"${fileLen.toString(16)}-${file.lastModified().toString(16)}\""
        val cacheHeader = if (site.cacheControlSeconds > 0) "public, max-age=${site.cacheControlSeconds}" else "no-store"

        if (matchesIfNoneMatch(headers["if-none-match"], etag)) {
            writeHeaderBlock(
                output, 304, "Not Modified",
                buildMap {
                    put("ETag", etag)
                    put("Cache-Control", cacheHeader)
                    if (site.corsEnabled) put("Access-Control-Allow-Origin", "*")
                }
            )
            output.flush()
            return 304
        }

        val rangeHeader = headers["range"]
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val parsedRange = parseByteRange(rangeHeader, fileLen)
            if (parsedRange == null) {
                writeHeaderBlock(
                    output, 416, "Range Not Satisfiable",
                    buildMap {
                        put("Content-Range", "bytes */$fileLen")
                        put("Content-Length", "0")
                        put("Accept-Ranges", "bytes")
                        if (site.corsEnabled) put("Access-Control-Allow-Origin", "*")
                    }
                )
                output.flush()
                return 416
            }
            val (start, end) = parsedRange
            val contentLen = end - start + 1
            writeHeaderBlock(
                output, 206, "Partial Content",
                buildMap {
                    put("Content-Type", mime)
                    put("Accept-Ranges", "bytes")
                    put("Content-Range", "bytes $start-$end/$fileLen")
                    put("Content-Length", contentLen.toString())
                    put("ETag", etag)
                    put("Cache-Control", cacheHeader)
                    if (site.corsEnabled) put("Access-Control-Allow-Origin", "*")
                }
            )
            if (!headOnly) {
                streamFileRange(file, start, contentLen, output)
            }
            output.flush()
            return 206
        }

        // Inject live reload snippet before </body> (or append) when enabled
        val isHtml = mime.startsWith("text/html")
        if (isHtml && site.liveReload && fileLen < 2L * 1024 * 1024) {
            val rawHtml = file.readText(StandardCharsets.UTF_8)
            val bodyCloseIdx = rawHtml.lastIndexOf("</body>", ignoreCase = true)
            val injected = if (bodyCloseIdx >= 0) {
                rawHtml.substring(0, bodyCloseIdx) + LIVE_RELOAD_SCRIPT + "\n" + rawHtml.substring(bodyCloseIdx)
            } else {
                rawHtml + "\n" + LIVE_RELOAD_SCRIPT
            }
            val raw = injected.toByteArray(StandardCharsets.UTF_8)
            val useGzip = site.gzipEnabled && headers["accept-encoding"]?.contains("gzip", true) == true
            val payload = if (useGzip) gzip(raw) else raw
            sendResponse(
                output, 200, "OK", mime, payload,
                extraHeaders = buildMap {
                    put("Cache-Control", "no-store")
                    if (useGzip) {
                        put("Content-Encoding", "gzip")
                        put("Vary", "Accept-Encoding")
                    }
                },
                headOnly = headOnly,
                cors = site.corsEnabled
            )
            return 200
        }

        val useGzip = site.gzipEnabled &&
            NetworkUtils.isCompressible(mime) &&
            fileLen in 512..(4L * 1024 * 1024) &&
            headers["accept-encoding"]?.contains("gzip", true) == true
        if (useGzip) {
            val gz = gzip(file.readBytes())
            sendResponse(
                output, 200, "OK", mime, gz,
                extraHeaders = mapOf(
                    "Content-Encoding" to "gzip",
                    "Vary" to "Accept-Encoding",
                    "ETag" to etag,
                    "Cache-Control" to cacheHeader
                ),
                headOnly = headOnly,
                cors = site.corsEnabled
            )
            return 200
        }

        writeHeaderBlock(
            output, 200, "OK",
            buildMap {
                put("Content-Type", mime)
                put("Content-Length", fileLen.toString())
                put("Accept-Ranges", "bytes")
                put("ETag", etag)
                put("Cache-Control", cacheHeader)
                if (site.corsEnabled) put("Access-Control-Allow-Origin", "*")
            }
        )
        if (!headOnly) {
            file.inputStream().use { input ->
                val buf = ByteArray(65_536)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
            }
        }
        output.flush()
        return 200
    }

    private fun handleTransferRequest(
        method: String,
        path: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray,
        output: OutputStream
    ): Int {
        val handler = transferHandler ?: return sendSimple(output, 503, "Service Unavailable", "Transfer disabled", method == "HEAD")
        if (handler.isExpired()) {
            return sendSimple(output, 410, "Gone", "This temporary Wi-Fi File Transfer session has expired.", method == "HEAD")
        }
        val securityHeaders = mapOf(
            "X-Frame-Options" to "SAMEORIGIN",
            "Referrer-Policy" to "no-referrer",
            "Cache-Control" to "no-store"
        )
        val isXhr = headers["x-openhost-xhr"] == "1"
        if (path == "/__logout") {
            handler.revokeSession(headers["cookie"])
            writeHeaderBlock(
                output, 302, "Found",
                mapOf(
                    "Location" to "/",
                    "Set-Cookie" to "oh_transfer=; Max-Age=0; HttpOnly; SameSite=Strict; Path=/",
                    "Content-Length" to "0"
                )
            )
            output.flush()
            return 302
        }
        if (path == "/__auth" && method == "POST") {
            val form = String(bodyBytes, StandardCharsets.UTF_8)
            val pin = form.split('&').firstOrNull { it.startsWith("pin=") }
                ?.substringAfter("pin=")
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault("") }
                .orEmpty()
            if (handler.isLockedOut()) {
                val html = handler.renderPinPage(error = false, locked = true).toByteArray(StandardCharsets.UTF_8)
                sendResponse(output, 429, "Too Many Requests", "text/html; charset=utf-8", html, securityHeaders, headOnly = false, cors = false)
                return 429
            }
            val token = handler.verifyPinAndCreateSession(pin)
            if (token != null) {
                writeHeaderBlock(
                    output, 302, "Found",
                    mapOf(
                        "Location" to "/",
                        "Set-Cookie" to "oh_transfer=$token; HttpOnly; SameSite=Strict; Path=/",
                        "Content-Length" to "0"
                    )
                )
                output.flush()
                return 302
            } else {
                val html = handler.renderPinPage(error = true, locked = handler.isLockedOut()).toByteArray(StandardCharsets.UTF_8)
                sendResponse(output, 401, "Unauthorized", "text/html; charset=utf-8", html, securityHeaders, headOnly = false, cors = false)
                return 401
            }
        }
        if (!handler.isAuthorized(headers["cookie"])) {
            val html = handler.renderPinPage(error = false).toByteArray(StandardCharsets.UTF_8)
            sendResponse(output, 200, "OK", "text/html; charset=utf-8", html, securityHeaders, headOnly = method == "HEAD", cors = false)
            return 200
        }
        if (path.startsWith("/download/")) {
            val rawName = runCatching { URLDecoder.decode(path.removePrefix("/download/"), "UTF-8") }.getOrDefault("")
            val file = handler.resolveDownload(rawName)
                ?: return sendSimple(output, 404, "Not Found", "File not found.", method == "HEAD")
            val safeDisp = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
            val fileLen = file.length()
            val rangeHeader = headers["range"]
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val parsedRange = parseByteRange(rangeHeader, fileLen)
                if (parsedRange == null) {
                    writeHeaderBlock(output, 416, "Range Not Satisfiable", mapOf("Content-Range" to "bytes */$fileLen", "Content-Length" to "0"))
                    output.flush()
                    return 416
                }
                val (start, end) = parsedRange
                val len = end - start + 1
                writeHeaderBlock(
                    output, 206, "Partial Content",
                    mapOf(
                        "Content-Type" to NetworkUtils.mimeTypeFor(file.name),
                        "Content-Length" to len.toString(),
                        "Content-Range" to "bytes $start-$end/$fileLen",
                        "Accept-Ranges" to "bytes",
                        "Content-Disposition" to "attachment; filename*=UTF-8''$safeDisp"
                    )
                )
                if (method != "HEAD") streamFileRange(file, start, len, output)
                output.flush()
                return 206
            }
            writeHeaderBlock(
                output, 200, "OK",
                mapOf(
                    "Content-Type" to NetworkUtils.mimeTypeFor(file.name),
                    "Content-Length" to fileLen.toString(),
                    "Accept-Ranges" to "bytes",
                    "Content-Disposition" to "attachment; filename*=UTF-8''$safeDisp"
                )
            )
            if (method != "HEAD") file.inputStream().use { it.copyTo(output, 65_536) }
            output.flush()
            return 200
        }
        if (path.startsWith("/delete/") && method == "POST") {
            val rawName = runCatching { URLDecoder.decode(path.removePrefix("/delete/"), "UTF-8") }.getOrDefault("")
            val deleted = handler.deleteSharedFile(rawName)
            val msg = if (deleted) "Deleted \"$rawName\"." else "Could not delete \"$rawName\"."
            val html = handler.renderTransferPortal(msg, isError = !deleted).toByteArray(StandardCharsets.UTF_8)
            sendResponse(output, if (deleted) 200 else 404, if (deleted) "OK" else "Not Found", "text/html; charset=utf-8", html, securityHeaders, headOnly = false, cors = false)
            return if (deleted) 200 else 404
        }
        if (path == "/upload" && method == "POST") {
            val parts = parseMultipartFiles(headers["content-type"].orEmpty(), bodyBytes)
            var savedCount = 0
            var failedCount = 0
            var lastBytes = 0L
            parts.forEach { (name, bytes) ->
                if (handler.saveUpload(name, bytes).isSuccess) {
                    savedCount++
                    lastBytes += bytes.size
                } else {
                    failedCount++
                }
            }
            val ok = savedCount > 0 && failedCount == 0
            val msg = when {
                parts.isEmpty() -> "No file found in upload request."
                ok -> "Uploaded $savedCount file(s) (${NetworkUtils.formatBytes(lastBytes)})."
                savedCount > 0 -> "Uploaded $savedCount file(s), $failedCount failed."
                else -> "Upload failed."
            }
            if (isXhr) {
                val json = JSONObject().put("ok", ok).put("saved", savedCount).put("message", msg).toString()
                sendResponse(output, if (savedCount > 0) 200 else 400, if (savedCount > 0) "OK" else "Bad Request", "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8), securityHeaders, headOnly = false, cors = false)
                return if (savedCount > 0) 200 else 400
            }
            val html = handler.renderTransferPortal(msg, isError = savedCount == 0).toByteArray(StandardCharsets.UTF_8)
            sendResponse(output, if (savedCount > 0) 200 else 400, if (savedCount > 0) "OK" else "Bad Request", "text/html; charset=utf-8", html, securityHeaders, headOnly = false, cors = false)
            return if (savedCount > 0) 200 else 400
        }
        val html = handler.renderTransferPortal().toByteArray(StandardCharsets.UTF_8)
        sendResponse(output, 200, "OK", "text/html; charset=utf-8", html, securityHeaders, headOnly = method == "HEAD", cors = false)
        return 200
    }

    private fun handleDropRequest(
        method: String,
        path: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray,
        output: OutputStream,
        clientIp: String
    ): Int {
        val handler = dropHandler ?: return sendSimple(output, 503, "Service Unavailable", "File Drop disabled", method == "HEAD")
        val securityHeaders = mapOf(
            "X-Frame-Options" to "SAMEORIGIN",
            "Referrer-Policy" to "no-referrer",
            "Cache-Control" to "no-store"
        )
        val isXhr = headers["x-openhost-xhr"] == "1"
        if (path == "/drop" && method == "POST") {
            val parts = parseMultipartFiles(headers["content-type"].orEmpty(), bodyBytes)
            var savedCount = 0
            var totalBytes = 0L
            val errors = mutableListOf<String>()
            parts.forEach { (name, bytes) ->
                handler.saveDroppedFile(name, bytes, clientIp)
                    .onSuccess {
                        savedCount++
                        totalBytes += bytes.size
                    }
                    .onFailure {
                        errors.add(it.message ?: "failed")
                    }
            }
            val statusMsg = when {
                parts.isEmpty() -> "No file found in upload request."
                savedCount > 0 && errors.isEmpty() -> "Received $savedCount file(s) (${NetworkUtils.formatBytes(totalBytes)})."
                savedCount > 0 -> "Received $savedCount file(s), ${errors.size} failed."
                else -> "Upload failed: ${errors.firstOrNull() ?: "empty or invalid file"}."
            }
            if (isXhr) {
                val json = JSONObject().put("ok", savedCount > 0).put("saved", savedCount).put("message", statusMsg).toString()
                sendResponse(output, if (savedCount > 0) 200 else 400, if (savedCount > 0) "OK" else "Bad Request", "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8), securityHeaders, headOnly = false, cors = false)
                return if (savedCount > 0) 200 else 400
            }
            val html = handler.renderDropPortal(statusMsg, isError = savedCount == 0).toByteArray(StandardCharsets.UTF_8)
            sendResponse(output, if (savedCount > 0) 200 else 400, if (savedCount > 0) "OK" else "Bad Request", "text/html; charset=utf-8", html, securityHeaders, headOnly = false, cors = false)
            return if (savedCount > 0) 200 else 400
        }
        val html = handler.renderDropPortal().toByteArray(StandardCharsets.UTF_8)
        sendResponse(output, 200, "OK", "text/html; charset=utf-8", html, securityHeaders, headOnly = method == "HEAD", cors = false)
        return 200
    }

    private fun sendDirectoryListing(
        dir: File,
        rootDir: File,
        reqPath: String,
        output: OutputStream,
        headOnly: Boolean,
        cors: Boolean
    ): Int {
        val displayPath = runCatching { URLDecoder.decode(reqPath, "UTF-8") }.getOrDefault(reqPath)
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        val items = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        val parentRow = if (dir.canonicalPath != rootDir.canonicalPath) {
            val parentDir = dir.parentFile
            val parentRel = if (parentDir != null && parentDir.canonicalPath != rootDir.canonicalPath) {
                "/" + parentDir.relativeTo(rootDir).path.replace(File.separatorChar, '/')
            } else "/"
            """<tr><td><a href="$parentRel">../</a></td><td>—</td><td>—</td></tr>"""
        } else ""
        val rows = items.joinToString("\n") { f ->
            val rel = f.relativeTo(rootDir).path.replace(File.separatorChar, '/')
            val href = "/" + rel.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
            val label = if (f.isDirectory) "${f.name}/" else f.name
            val size = if (f.isDirectory) "—" else NetworkUtils.formatBytes(f.length())
            val mtime = df.format(Date(f.lastModified()))
            """<tr><td><a href="$href">${SecurityUtils.escapeHtml(label)}</a></td><td>$size</td><td class="m">$mtime</td></tr>"""
        }
        val html = """
            <!DOCTYPE html><html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Index of ${SecurityUtils.escapeHtml(displayPath)}</title>
            <style>body{font-family:system-ui;background:#0d1117;color:#f1f5f9;padding:24px;}table{width:100%;max-width:780px;border-collapse:collapse;}th,td{padding:10px;border-bottom:1px solid #1e293b;text-align:left;}th{color:#94a3b8;font-size:12px;}.m{color:#94a3b8;font-size:12px;}a{color:#2dd4bf;text-decoration:none;}</style>
            </head><body><h2>Index of ${SecurityUtils.escapeHtml(displayPath)}</h2><table><thead><tr><th>Name</th><th>Size</th><th>Modified</th></tr></thead><tbody>$parentRow$rows</tbody></table></body></html>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        sendResponse(output, 200, "OK", "text/html; charset=utf-8", html, headOnly = headOnly, cors = cors)
        return 200
    }

    private fun sendCorsPreflight(output: OutputStream) {
        writeHeaderBlock(
            output, 204, "No Content",
            mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Methods" to "GET, HEAD, POST, PUT, DELETE, OPTIONS",
                "Access-Control-Allow-Headers" to "Content-Type, Authorization, X-Requested-With",
                "Content-Length" to "0"
            )
        )
        output.flush()
    }

    private fun sendSimple(
        output: OutputStream,
        status: Int,
        reason: String,
        body: String,
        headOnly: Boolean,
        cors: Boolean = false
    ): Int {
        sendSimpleResponse(output, status, reason, body, headOnly, cors)
        return status
    }

    private fun sendSimpleResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        body: String,
        headOnly: Boolean,
        cors: Boolean = false
    ) {
        sendResponse(output, status, reason, "text/plain; charset=utf-8", body.toByteArray(StandardCharsets.UTF_8), headOnly = headOnly, cors = cors)
    }

    private fun sendResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        mimeType: String,
        bytes: ByteArray,
        extraHeaders: Map<String, String> = emptyMap(),
        headOnly: Boolean = false,
        cors: Boolean = false
    ) {
        val headers = buildMap {
            put("Content-Type", mimeType)
            put("Content-Length", bytes.size.toString())
            put("Connection", "close")
            put("X-Content-Type-Options", "nosniff")
            if (cors) put("Access-Control-Allow-Origin", "*")
            putAll(extraHeaders)
        }
        writeHeaderBlock(output, status, reason, headers)
        if (!headOnly && bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun writeHeaderBlock(output: OutputStream, status: Int, reason: String, headers: Map<String, String>) {
        val sb = StringBuilder("HTTP/1.1 $status $reason\r\n")
        headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
    }

    private fun readAsciiLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString(StandardCharsets.ISO_8859_1.name())
            if (b == '\n'.code) {
                val arr = buf.toByteArray()
                val end = if (prev == '\r'.code && arr.isNotEmpty()) arr.size - 1 else arr.size
                return String(arr, 0, end, StandardCharsets.ISO_8859_1)
            }
            buf.write(b)
            prev = b
            if (buf.size() > 16_384) return null
        }
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val data = ByteArray(count)
        var pos = 0
        while (pos < count) {
            val n = input.read(data, pos, count - pos)
            if (n <= 0) break
            pos += n
        }
        return if (pos == count) data else data.copyOf(pos)
    }

    private fun readChunkedBody(input: InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readAsciiLine(input) ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize == 0) {
                // Consume trailing CRLF / trailers
                while (true) {
                    val trailer = readAsciiLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            if (out.size().toLong() + chunkSize > maxBytes) return null
            val chunk = readExactBytes(input, chunkSize)
            out.write(chunk)
            readAsciiLine(input) // consume trailing CRLF after chunk data
        }
        return out.toByteArray()
    }

    private fun parseByteRange(rangeHeader: String, fileLen: Long): Pair<Long, Long>? {
        if (fileLen <= 0L) return null
        val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
        if ('-' !in spec) return null
        val startStr = spec.substringBefore('-').trim()
        val endStr = spec.substringAfter('-').trim()
        val start: Long
        val end: Long
        if (startStr.isEmpty()) {
            // Suffix byte range: bytes=-N (last N bytes)
            val suffix = endStr.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            start = (fileLen - suffix).coerceAtLeast(0L)
            end = fileLen - 1L
        } else {
            start = startStr.toLongOrNull() ?: return null
            end = (endStr.toLongOrNull() ?: (fileLen - 1L)).coerceAtMost(fileLen - 1L)
        }
        return if (start in 0 until fileLen && end >= start) start to end else null
    }

    private fun matchesIfNoneMatch(headerVal: String?, etag: String): Boolean {
        if (headerVal.isNullOrBlank()) return false
        val trimmed = headerVal.trim()
        if (trimmed == "*") return true
        return trimmed.split(',').any { candidate ->
            val norm = candidate.trim().removePrefix("W/").trim()
            norm == etag
        }
    }

    private fun streamFileRange(file: File, start: Long, contentLen: Long, output: OutputStream) {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(65_536)
            var remaining = contentLen
            while (remaining > 0) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val n = raf.read(buf, 0, toRead)
                if (n <= 0) break
                output.write(buf, 0, n)
                remaining -= n
            }
        }
    }

    private fun gzip(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    /**
     * RFC 7578 multipart/form-data multi-file extractor returning list of (filename, bytes).
     */
    private fun parseMultipartFiles(contentType: String, body: ByteArray): List<Pair<String, ByteArray>> {
        val boundaryVal = contentType.substringAfter("boundary=", "").substringBefore(';').trim().trim('"')
        if (boundaryVal.isEmpty()) return emptyList()
        val boundaryBytes = "--$boundaryVal".toByteArray(StandardCharsets.ISO_8859_1)
        val headerEndMarker = "\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1)
        val results = mutableListOf<Pair<String, ByteArray>>()

        var pos = indexOfBytes(body, boundaryBytes, 0)
        while (pos >= 0) {
            val partStart = pos + boundaryBytes.size
            if (partStart + 2 <= body.size && body[partStart] == '-'.code.toByte() && body[partStart + 1] == '-'.code.toByte()) break
            val hdrStart = if (partStart + 2 <= body.size && body[partStart] == '\r'.code.toByte()) partStart + 2 else partStart
            val hdrEnd = indexOfBytes(body, headerEndMarker, hdrStart)
            if (hdrEnd < 0) break
            val hdrText = String(body, hdrStart, hdrEnd - hdrStart, StandardCharsets.UTF_8)
            val dataStart = hdrEnd + 4
            val nextBoundary = indexOfBytes(body, boundaryBytes, dataStart)
            if (nextBoundary < 0) break
            val dataEnd = (nextBoundary - 2).coerceAtLeast(dataStart)
            val filenameMatch = Regex("""filename="([^"]+)"""").find(hdrText)
            if (filenameMatch != null) {
                val filename = filenameMatch.groupValues[1]
                results.add(filename to body.copyOfRange(dataStart, dataEnd))
            }
            pos = nextBoundary
        }
        return results
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty() || from >= haystack.size) return -1
        outer@ for (i in from..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    companion object {
        private val LIVE_RELOAD_SCRIPT = """
            <script>
            (function(){
              var t=null;
              setInterval(function(){
                fetch('/__openhost_reload').then(function(r){return r.text();}).then(function(v){
                  if(t===null) t=v; else if(t!==v) location.reload();
                }).catch(function(){});
              }, 1500);
            })();
            </script>
        """.trimIndent()
    }
}
