package com.carloj005.awanime.data.cast

import com.carloj005.awanime.data.network.AnimeUnityClient
import com.carloj005.awanime.data.network.UrlSecurityPolicy
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Zero-transcode LAN HTTP/1.1 media server used for:
 * 1) Serving local offline downloaded MP4 files over Wi-Fi with HTTP Range (206) seeking.
 * 2) Zero-copy 64KB chunked pass-through of VixCloud MP4/HLS streams for DLNA TVs (Samsung/LG)
 *    that require plain HTTP LAN URLs + DLNA headers (`Accept-Ranges`, `transferMode.dlna.org`).
 * 3) Hosting the built-in Smart TV HTML5 Web Receiver (`/tv/<token>`) with remote playback control.
 *
 * Security:
 * - Every route requires the per-session 128-bit random token.
 * - HLS segment relay uses an internal integer index table (never proxies arbitrary user URLs).
 */
class LocalCastMediaServer(
    private val mediaHttpClient: OkHttpClient,
    private val bindAddressOverride: String? = null,
) {
    data class WebRemoteCommand(
        val seq: Long,
        val action: String,
        val valueMs: Long = 0L,
    )

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var acceptThread: Thread? = null
    @Volatile
    private var workerPool: ExecutorService? = null

    @Volatile
    var hostIp: String? = null
        private set
    @Volatile
    var port: Int = 0
        private set

    private val token: String = generateToken()
    private val shortCode: String = token.take(6)

    @Volatile
    private var activeMedia: CastMediaRequest? = null

    data class UpstreamMediaMeta(
        val contentLength: Long,
        val contentType: String,
        val acceptsRanges: Boolean,
    )

    private val allowedUpstreamById = ConcurrentHashMap<Int, String>()
    private val upstreamIdByUrl = ConcurrentHashMap<String, Int>()
    private val rewrittenM3u8Cache = ConcurrentHashMap<String, Pair<Long, ByteArray>>()
    private val upstreamMetaCache = ConcurrentHashMap<String, UpstreamMediaMeta>()
    private val nextUpstreamId = AtomicInteger(1)

    private val commandSeq = AtomicLong(0L)
    @Volatile
    private var latestWebCommand: WebRemoteCommand? = null
    @Volatile
    var onWebPlayerStatusReport: ((playing: Boolean, posMs: Long, durMs: Long) -> Unit)? = null

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    @Synchronized
    fun ensureStarted(): String {
        val existing = serverSocket
        val existingHost = hostIp
        if (existing != null && !existing.isClosed && existingHost != null) {
            return "http://$existingHost:$port"
        }

        val ip = bindAddressOverride ?: LanNetworkUtils.findLocalLanIpv4Address()
            ?: throw IllegalStateException("Collega il telefono al Wi-Fi della stessa rete della TV.")
        val sock = ServerSocket(0, 16, InetAddress.getByName(ip))
        sock.reuseAddress = true
        val pool = Executors.newCachedThreadPool()

        serverSocket = sock
        workerPool = pool
        hostIp = ip
        port = sock.localPort

        val t = Thread({
            while (!sock.isClosed) {
                val client = try {
                    sock.accept()
                } catch (_: Exception) {
                    break
                }
                pool.execute { handleClient(client) }
            }
        }, "aw-cast-media-server").apply { isDaemon = true }
        acceptThread = t
        t.start()
        return "http://$ip:$port"
    }

    fun updateMedia(media: CastMediaRequest) {
        activeMedia = media
        allowedUpstreamById.clear()
        upstreamIdByUrl.clear()
        rewrittenM3u8Cache.clear()
        upstreamMetaCache.clear()
        nextUpstreamId.set(1)
        pushWebCommand("reload", media.startPositionMs)
    }

    fun pushWebCommand(action: String, valueMs: Long = 0L) {
        latestWebCommand = WebRemoteCommand(
            seq = commandSeq.incrementAndGet(),
            action = action,
            valueMs = valueMs,
        )
    }

    fun baseOrigin(): String = ensureStarted()
    fun mp4RelayUrl(): String = "${baseOrigin()}/s/$token/video.mp4"
    fun hlsRelayUrl(): String = "${baseOrigin()}/s/$token/master.m3u8"
    fun webReceiverUrl(): String = "${baseOrigin()}/tv/$shortCode"

    /**
     * Resolves the byte size of the currently active MP4 (instant for offline files, fast cached
     * `HEAD` / `Range: bytes=0-0` probe for remote CDNs) so DLNA DIDL-Lite metadata and `HEAD`
     * responses always advertise an accurate `Content-Length` to enable Pause & Seek on strict TVs.
     */
    fun probeActiveMp4SizeBytes(): Long? {
        val media = activeMedia ?: return null
        val localPath = media.localFilePath
        if (!localPath.isNullOrBlank()) {
            val f = File(localPath)
            return if (f.exists() && f.isFile) f.length().takeIf { it > 0L } else null
        }
        val mp4Url = media.mp4Url?.takeIf { it.isNotBlank() } ?: return null
        val ref = media.mp4Referer?.ifBlank { media.referer } ?: media.referer
        return probeUpstreamMediaMeta(mp4Url, ref)?.contentLength?.takeIf { it > 0L }
    }

    internal fun probeUpstreamMediaMeta(
        upstreamUrl: String,
        referer: String = "https://vixcloud.cc/",
        defaultContentType: String = "video/mp4",
    ): UpstreamMediaMeta? {
        if (!UrlSecurityPolicy.isTrustedMediaUrl(upstreamUrl)) return null
        upstreamMetaCache[upstreamUrl]?.let { return it }

        val probeClient = mediaHttpClient.newBuilder()
            .callTimeout(3_500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
        val ref = referer.ifBlank { "https://vixcloud.cc/" }
        val origin = ref.trimEnd('/')

        // 1. Try fast HEAD first
        val headMeta = runCatching {
            val headReq = Request.Builder()
                .url(upstreamUrl)
                .head()
                .header("User-Agent", AnimeUnityClient.USER_AGENT)
                .header("Referer", ref)
                .header("Origin", origin)
                .build()
            probeClient.newCall(headReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val len = resp.header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: return@use null
                val rawCt = resp.header("Content-Type")
                val ct = if (rawCt.isNullOrBlank() || rawCt.contains("octet-stream", ignoreCase = true)) {
                    defaultContentType
                } else {
                    rawCt
                }
                val ranges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) != false
                UpstreamMediaMeta(contentLength = len, contentType = ct, acceptsRanges = ranges)
            }
        }.getOrNull()

        if (headMeta != null) {
            upstreamMetaCache[upstreamUrl] = headMeta
            return headMeta
        }

        // 2. Fallback: GET Range: bytes=0-0 (handles CDNs that return 403/405 or omit Content-Length on HEAD)
        val rangeMeta = runCatching {
            val rangeReq = Request.Builder()
                .url(upstreamUrl)
                .header("User-Agent", AnimeUnityClient.USER_AGENT)
                .header("Referer", ref)
                .header("Origin", origin)
                .header("Range", "bytes=0-0")
                .build()
            val call = probeClient.newCall(rangeReq)
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) return@use null
                    val totalFromRange = parseTotalLengthFromContentRange(resp.header("Content-Range"))
                    val len = totalFromRange
                        ?: resp.header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it > 1L }
                        ?: return@use null
                    val rawCt = resp.header("Content-Type")
                    val ct = if (rawCt.isNullOrBlank() || rawCt.contains("octet-stream", ignoreCase = true)) {
                        defaultContentType
                    } else {
                        rawCt
                    }
                    UpstreamMediaMeta(
                        contentLength = len,
                        contentType = ct,
                        acceptsRanges = resp.code == 206 || totalFromRange != null,
                    )
                }
            } finally {
                runCatching { call.cancel() }
            }
        }.getOrNull()

        if (rangeMeta != null) {
            upstreamMetaCache[upstreamUrl] = rangeMeta
        }
        return rangeMeta
    }

    internal fun parseTotalLengthFromContentRange(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        val slash = contentRange.lastIndexOf('/')
        if (slash < 0) return null
        val totalStr = contentRange.substring(slash + 1).trim()
        return totalStr.toLongOrNull()?.takeIf { it > 0L }
    }

    /**
     * Checks whether a remote stream URL can be fetched directly by Apple TV's AVPlayer
     * without custom `Referer` / `Origin` headers (enabling 0ms direct CDN playback when allowed,
     * and seamless LAN HLS/MP4 relay when the CDN requires VixCloud Referer headers).
     */
    fun isDirectUrlAccessibleWithoutReferer(url: String): Boolean {
        if (!UrlSecurityPolicy.isTrustedMediaUrl(url)) return false
        return runCatching {
            val probeClient = mediaHttpClient.newBuilder()
                .callTimeout(3_000, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "AppleCoreMedia/1.0.0.21J354 (Apple TV; U; CPU OS 17_0 like Mac OS X; en_us)")
                .header("Range", "bytes=0-127")
                .build()
            probeClient.newCall(req).execute().use { resp ->
                resp.code == 200 || resp.code == 206
            }
        }.getOrDefault(false)
    }

    /**
     * Fetches a trusted upstream playlist/key URL on behalf of Apple TV when tvOS 26+ sends
     * an `unhandledURL` (FCUP) request on the AirPlay 2 EventChannel.
     * Strictly enforces `UrlSecurityPolicy.isTrustedMediaUrl` and an 8 MiB response cap.
     */
    fun fetchForFcup(
        url: String,
        requestedHeaders: Map<String, String>,
    ): Triple<Int, Map<String, String>, ByteArray> {
        if (!UrlSecurityPolicy.isTrustedMediaUrl(url)) {
            return Triple(403, emptyMap(), ByteArray(0))
        }
        val skippedReq = setOf("accept-encoding", "host")
        val skippedResp = setOf("connection", "content-encoding", "content-length", "keep-alive", "transfer-encoding")
        val maxBytes = 8 * 1024 * 1024
        return runCatching {
            val fcupClient = mediaHttpClient.newBuilder()
                .callTimeout(15_000, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
            val ref = activeMedia?.referer?.ifBlank { "https://vixcloud.cc/" } ?: "https://vixcloud.cc/"
            val reqBuilder = Request.Builder().url(url)
            for ((k, v) in requestedHeaders) {
                if (k.lowercase(Locale.ROOT) !in skippedReq) {
                    reqBuilder.header(k, v)
                }
            }
            reqBuilder.header("Referer", ref)
            reqBuilder.header("Origin", ref.trimEnd('/'))
            fcupClient.newCall(reqBuilder.build()).execute().use { resp ->
                val baos = ByteArrayOutputStream()
                val stream = resp.body?.byteStream()
                if (stream != null) {
                    val buf = ByteArray(32 * 1024)
                    while (baos.size() < maxBytes) {
                        val n = stream.read(buf, 0, minOf(buf.size, maxBytes - baos.size()))
                        if (n <= 0) break
                        baos.write(buf, 0, n)
                    }
                }
                val bytes = baos.toByteArray()
                val outHeaders = LinkedHashMap<String, String>()
                for (name in resp.headers.names()) {
                    if (name.lowercase(Locale.ROOT) !in skippedResp) {
                        resp.header(name)?.let { outHeaders[name] = it }
                    }
                }
                outHeaders["Content-Length"] = bytes.size.toString()
                Triple(resp.code, outHeaders, bytes)
            }
        }.getOrElse {
            Triple(502, emptyMap(), ByteArray(0))
        }
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        workerPool?.shutdownNow()
        workerPool = null
        allowedUpstreamById.clear()
        upstreamIdByUrl.clear()
        rewrittenM3u8Cache.clear()
        upstreamMetaCache.clear()
        activeMedia = null
        latestWebCommand = null
        onWebPlayerStatusReport = null
    }

    private fun registerUpstreamUrl(rawUrl: String): Int {
        upstreamIdByUrl[rawUrl]?.let { return it }
        val id = nextUpstreamId.getAndIncrement()
        allowedUpstreamById[id] = rawUrl
        upstreamIdByUrl[rawUrl] = id
        return id
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.tcpNoDelay = true
            sock.soTimeout = 20_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.ROOT)
            val fullTarget = parts[1]

            val reqHeaders = LinkedHashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val sep = line.indexOf(':')
                if (sep > 0) {
                    reqHeaders[line.substring(0, sep).trim().lowercase(Locale.ROOT)] =
                        line.substring(sep + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                writeSimpleResponse(output, 204, "No Content", "text/plain", ByteArray(0))
                return
            }

            val path = fullTarget.substringBefore('?')
            val query = fullTarget.substringAfter('?', "")

            when {
                path == "/tv/$shortCode" || path == "/tv/$shortCode/" -> {
                    serveWebReceiverHtml(output, headOnly = method == "HEAD")
                }
                path == "/s/$token/video.mp4" -> {
                    serveMp4(output, reqHeaders["range"], headOnly = method == "HEAD")
                }
                path == "/s/$token/master.m3u8" -> {
                    val hlsUrl = activeMedia?.hlsUrl
                    if (hlsUrl.isNullOrBlank()) {
                        writeSimpleResponse(output, 404, "Not Found", "text/plain", "No HLS stream".toByteArray())
                    } else {
                        serveRewrittenM3u8(output, hlsUrl, headOnly = method == "HEAD")
                    }
                }
                path == "/s/$token/seg" || path.startsWith("/s/$token/seg.") -> {
                    val idx = parseQueryParam(query, "i")?.toIntOrNull()
                    val upstream = idx?.let { allowedUpstreamById[it] }
                    if (upstream == null) {
                        writeSimpleResponse(output, 403, "Forbidden", "text/plain", "Invalid segment".toByteArray())
                    } else {
                        val isPl = parseQueryParam(query, "p") == "1"
                        if (isPl) {
                            serveRewrittenM3u8(output, upstream, headOnly = method == "HEAD")
                        } else {
                            val inferredCt = when {
                                path.endsWith(".ts", ignoreCase = true) -> "video/mp2t"
                                path.endsWith(".m4s", ignoreCase = true) || path.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
                                path.endsWith(".vtt", ignoreCase = true) -> "text/vtt; charset=utf-8"
                                path.endsWith(".aac", ignoreCase = true) -> "audio/aac"
                                else -> "video/mp2t"
                            }
                            proxyUpstreamStream(
                                output = output,
                                upstreamUrl = upstream,
                                rangeHeader = reqHeaders["range"],
                                headOnly = method == "HEAD",
                                defaultContentType = inferredCt,
                                overrideOctetStream = path.endsWith(".ts", ignoreCase = true) ||
                                    path.endsWith(".vtt", ignoreCase = true),
                            )
                        }
                    }
                }
                path == "/s/$token/status" -> {
                    serveWebStatusJson(output)
                }
                path == "/s/$token/report" -> {
                    val playing = parseQueryParam(query, "playing") == "1"
                    val posMs = parseQueryParam(query, "pos")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val durMs = parseQueryParam(query, "dur")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    onWebPlayerStatusReport?.invoke(playing, posMs, durMs)
                    writeSimpleResponse(output, 200, "OK", "application/json", """{"ok":true}""".toByteArray())
                }
                else -> {
                    writeSimpleResponse(output, 403, "Forbidden", "text/plain", "Forbidden".toByteArray())
                }
            }
        }
    }

    private fun serveMp4(output: OutputStream, rangeHeader: String?, headOnly: Boolean) {
        val media = activeMedia
        if (media == null) {
            writeSimpleResponse(output, 404, "Not Found", "text/plain", "No media".toByteArray())
            return
        }
        val localPath = media.localFilePath
        if (!localPath.isNullOrBlank()) {
            val file = File(localPath)
            if (!file.exists() || !file.isFile) {
                writeSimpleResponse(output, 404, "Not Found", "text/plain", "File missing".toByteArray())
                return
            }
            serveLocalFileWithRange(output, file, "video/mp4", rangeHeader, headOnly)
            return
        }
        val mp4Url = media.mp4Url
        if (!mp4Url.isNullOrBlank()) {
            val mp4Ref = media.mp4Referer?.ifBlank { media.referer } ?: media.referer
            if (headOnly) {
                val meta = probeUpstreamMediaMeta(mp4Url, mp4Ref, defaultContentType = "video/mp4")
                if (meta != null && meta.contentLength > 0L) {
                    val head = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: ${meta.contentType}\r\n")
                        append("Content-Length: ${meta.contentLength}\r\n")
                        append("Accept-Ranges: bytes\r\n")
                        append(commonCorsAndDlnaHeaders())
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(head.toByteArray(StandardCharsets.ISO_8859_1))
                    output.flush()
                    return
                }
            }
            proxyUpstreamStream(
                output = output,
                upstreamUrl = mp4Url,
                rangeHeader = rangeHeader,
                headOnly = headOnly,
                defaultContentType = "video/mp4",
                overrideOctetStream = true,
                refererOverride = mp4Ref,
            )
            return
        }
        writeSimpleResponse(output, 404, "Not Found", "text/plain", "No MP4 candidate".toByteArray())
    }

    private fun serveLocalFileWithRange(
        output: OutputStream,
        file: File,
        contentType: String,
        rangeHeader: String?,
        headOnly: Boolean,
    ) {
        val totalLen = file.length()
        if (totalLen <= 0L) {
            writeSimpleResponse(output, 404, "Not Found", "text/plain", ByteArray(0))
            return
        }
        var start = 0L
        var end = totalLen - 1L
        var isPartial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            val spec = rangeHeader.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val startStr = spec.substring(0, dash).trim()
                val endStr = spec.substring(dash + 1).trim()
                val parsedStart = startStr.toLongOrNull()
                val parsedEnd = endStr.toLongOrNull()
                if (parsedStart != null) {
                    start = parsedStart
                    end = (parsedEnd ?: (totalLen - 1L)).coerceAtMost(totalLen - 1L)
                    isPartial = true
                } else if (parsedEnd != null && parsedEnd > 0L) {
                    start = (totalLen - parsedEnd).coerceAtLeast(0L)
                    end = totalLen - 1L
                    isPartial = true
                }
            }
        }

        if (start < 0L || start >= totalLen || end < start) {
            val head = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                "Content-Range: bytes */$totalLen\r\n" +
                "Connection: close\r\n\r\n"
            output.write(head.toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()
            return
        }

        val contentLength = end - start + 1L
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val headers = buildString {
            append("$statusLine\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $contentLength\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$totalLen\r\n")
            }
            append(commonCorsAndDlnaHeaders())
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        if (headOnly) {
            output.flush()
            return
        }

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(64 * 1024)
            var remaining = contentLength
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val n = raf.read(buf, 0, toRead)
                if (n <= 0) break
                output.write(buf, 0, n)
                remaining -= n
            }
            output.flush()
        }
    }

    private fun serveRewrittenM3u8(output: OutputStream, playlistUrl: String, headOnly: Boolean) {
        if (!UrlSecurityPolicy.isTrustedMediaUrl(playlistUrl)) {
            writeSimpleResponse(output, 403, "Forbidden", "text/plain", ByteArray(0))
            return
        }
        val now = System.currentTimeMillis()
        val cached = rewrittenM3u8Cache[playlistUrl]
        if (cached != null && (now - cached.first) < 60_000L) {
            writeSimpleResponse(
                output = output,
                code = 200,
                reason = "OK",
                contentType = "application/vnd.apple.mpegurl",
                body = if (headOnly) ByteArray(0) else cached.second,
                explicitLength = cached.second.size.toLong(),
            )
            return
        }
        val ref = activeMedia?.referer?.ifBlank { "https://vixcloud.cc/" } ?: "https://vixcloud.cc/"
        val req = Request.Builder()
            .url(playlistUrl)
            .header("User-Agent", AnimeUnityClient.USER_AGENT)
            .header("Referer", ref)
            .header("Origin", ref.trimEnd('/'))
            .build()
        try {
            mediaHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    writeSimpleResponse(output, resp.code, "Upstream Error", "text/plain", ByteArray(0))
                    return
                }
                val rawText = resp.body?.string().orEmpty()
                val baseHttpUrl = resp.request.url
                val rewritten = rewriteM3u8Playlist(rawText, baseHttpUrl.toString())
                val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                rewrittenM3u8Cache[playlistUrl] = System.currentTimeMillis() to bytes
                writeSimpleResponse(
                    output = output,
                    code = 200,
                    reason = "OK",
                    contentType = "application/vnd.apple.mpegurl",
                    body = if (headOnly) ByteArray(0) else bytes,
                    explicitLength = bytes.size.toLong(),
                )
            }
        } catch (_: Exception) {
            writeSimpleResponse(output, 502, "Bad Gateway", "text/plain", ByteArray(0))
        }
    }

    internal fun rewriteM3u8Playlist(rawPlaylist: String, basePlaylistUrl: String): String {
        val base = basePlaylistUrl.toHttpUrlOrNull() ?: return rawPlaylist
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        val lines = rawPlaylist.lines()
        val out = ArrayList<String>(lines.size)
        var nextIsVariantPlaylist = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                out.add(line)
                continue
            }
            if (trimmed.startsWith("#")) {
                if (trimmed.startsWith("#EXT-X-STREAM-INF")) {
                    nextIsVariantPlaylist = true
                }
                val replaced = uriAttrRegex.replace(line) { m ->
                    val rawUri = m.groupValues[1]
                    val resolved = base.resolve(rawUri)?.toString()
                    if (resolved != null && UrlSecurityPolicy.isTrustedMediaUrl(resolved)) {
                        val id = registerUpstreamUrl(resolved)
                        val isPl = trimmed.startsWith("#EXT-X-MEDIA")
                        if (isPl) {
                            """URI="/s/$token/seg.m3u8?i=$id&p=1""""
                        } else {
                            val ext = safeMediaExtension(rawUri)
                            """URI="/s/$token/seg$ext?i=$id""""
                        }
                    } else {
                        m.value
                    }
                }
                out.add(replaced)
            } else {
                val resolved = base.resolve(trimmed)?.toString()
                if (resolved != null && UrlSecurityPolicy.isTrustedMediaUrl(resolved)) {
                    val id = registerUpstreamUrl(resolved)
                    val isSubPlaylist = nextIsVariantPlaylist || trimmed.contains(".m3u8", ignoreCase = true)
                    if (isSubPlaylist) {
                        out.add("/s/$token/seg.m3u8?i=$id&p=1")
                    } else {
                        val ext = safeMediaExtension(trimmed)
                        out.add("/s/$token/seg$ext?i=$id")
                    }
                } else {
                    out.add(line)
                }
                nextIsVariantPlaylist = false
            }
        }
        return out.joinToString("\n")
    }

    private fun safeMediaExtension(rawUri: String): String {
        val cleanPath = rawUri.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return when {
            cleanPath.endsWith(".ts") -> ".ts"
            cleanPath.endsWith(".m4s") -> ".m4s"
            cleanPath.endsWith(".mp4") -> ".mp4"
            cleanPath.endsWith(".vtt") -> ".vtt"
            cleanPath.endsWith(".aac") -> ".aac"
            cleanPath.endsWith(".key") -> ".key"
            else -> ""
        }
    }

    private fun proxyUpstreamStream(
        output: OutputStream,
        upstreamUrl: String,
        rangeHeader: String?,
        headOnly: Boolean,
        defaultContentType: String = "video/mp2t",
        overrideOctetStream: Boolean = false,
        refererOverride: String? = null,
    ) {
        if (!UrlSecurityPolicy.isTrustedMediaUrl(upstreamUrl)) {
            writeSimpleResponse(output, 403, "Forbidden", "text/plain", ByteArray(0))
            return
        }
        val ref = refererOverride?.ifBlank { null }
            ?: activeMedia?.referer?.ifBlank { "https://vixcloud.cc/" }
            ?: "https://vixcloud.cc/"
        val reqBuilder = Request.Builder()
            .url(upstreamUrl)
            .header("User-Agent", AnimeUnityClient.USER_AGENT)
            .header("Referer", ref)
            .header("Origin", ref.trimEnd('/'))
        if (!rangeHeader.isNullOrBlank()) {
            reqBuilder.header("Range", rangeHeader)
        }
        if (headOnly) {
            reqBuilder.head()
        }

        val call = mediaHttpClient.newCall(reqBuilder.build())
        try {
            call.execute().use { resp ->
                val rawCt = resp.header("Content-Type")
                val ct = when {
                    rawCt.isNullOrBlank() -> defaultContentType
                    overrideOctetStream && rawCt.contains("octet-stream", ignoreCase = true) -> defaultContentType
                    else -> rawCt
                }
                val cl = resp.header("Content-Length")
                    ?: if (resp.code == 200 && rangeHeader.isNullOrBlank()) {
                        upstreamMetaCache[upstreamUrl]?.contentLength?.toString()
                    } else {
                        null
                    }
                val cr = resp.header("Content-Range")
                val reason = httpReasonPhrase(resp.code)
                val head = buildString {
                    append("HTTP/1.1 ${resp.code} $reason\r\n")
                    append("Content-Type: $ct\r\n")
                    if (!cl.isNullOrBlank()) append("Content-Length: $cl\r\n")
                    if (!cr.isNullOrBlank()) append("Content-Range: $cr\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append(commonCorsAndDlnaHeaders())
                    append("Connection: close\r\n\r\n")
                }
                output.write(head.toByteArray(StandardCharsets.ISO_8859_1))
                if (headOnly) {
                    output.flush()
                    return
                }
                val stream = resp.body?.byteStream() ?: return
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        } catch (_: Exception) {
            // Immediately abort upstream download when Apple TV/Smart TV drops the segment socket during rapid seeking
            runCatching { call.cancel() }
        }
    }

    private fun httpReasonPhrase(code: Int): String = when (code) {
        200 -> "OK"
        204 -> "No Content"
        206 -> "Partial Content"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        416 -> "Range Not Satisfiable"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        else -> if (code in 200..299) "OK" else "Error"
    }

    private fun serveWebStatusJson(output: OutputStream) {
        val media = activeMedia
        val cmd = latestWebCommand
        val streamUrl = when {
            media == null -> ""
            media.isOfflineFile || !media.mp4Url.isNullOrBlank() -> "/s/$token/video.mp4"
            !media.hlsUrl.isNullOrBlank() -> "/s/$token/master.m3u8"
            else -> ""
        }
        val titleEsc = jsonEscape(media?.title.orEmpty())
        val subEsc = jsonEscape(media?.subtitle.orEmpty())
        val cmdJson = if (cmd != null) {
            """{"seq":${cmd.seq},"action":"${jsonEscape(cmd.action)}","valueMs":${cmd.valueMs}}"""
        } else {
            "null"
        }
        val body = """{"title":"$titleEsc","subtitle":"$subEsc","streamUrl":"$streamUrl","startMs":${media?.startPositionMs ?: 0L},"cmd":$cmdJson}"""
            .toByteArray(StandardCharsets.UTF_8)
        writeSimpleResponse(output, 200, "OK", "application/json; charset=utf-8", body)
    }

    private fun serveWebReceiverHtml(output: OutputStream, headOnly: Boolean) {
        val media = activeMedia
        val title = htmlEscape(media?.title ?: "AW Anime TV")
        val subtitle = htmlEscape(media?.subtitle.orEmpty())
        val streamUrl = when {
            media == null -> ""
            media.isOfflineFile || !media.mp4Url.isNullOrBlank() -> "/s/$token/video.mp4"
            !media.hlsUrl.isNullOrBlank() -> "/s/$token/master.m3u8"
            else -> ""
        }
        val startSec = (media?.startPositionMs ?: 0L) / 1000.0
        val html = """<!DOCTYPE html>
<html lang="it">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>$title — AW Anime TV</title>
<style>
  html,body{margin:0;padding:0;width:100%;height:100%;background:#000;color:#fff;font-family:system-ui,sans-serif;overflow:hidden}
  video{width:100%;height:100%;object-fit:contain;background:#000}
  #hud{position:fixed;top:16px;left:20px;background:rgba(0,0,0,.62);padding:10px 16px;border-radius:12px;transition:opacity .4s}
  #hud.hide{opacity:0;pointer-events:none}
  #t{font-size:18px;font-weight:700}#s{font-size:13px;color:#ccc;margin-top:2px}
</style>
</head>
<body>
<video id="v" controls autoplay playsinline src="$streamUrl"></video>
<div id="hud"><div id="t">$title</div><div id="s">$subtitle</div></div>
<script>
const v=document.getElementById('v'),hud=document.getElementById('hud'),tEl=document.getElementById('t'),sEl=document.getElementById('s');
let lastSeq=0,started=false;
v.addEventListener('loadedmetadata',()=>{if(!started&&$startSec>1){v.currentTime=$startSec;}started=true;v.play().catch(()=>{});});
setTimeout(()=>hud.classList.add('hide'),4000);
setInterval(async()=>{
  try{
    const r=await fetch('/s/$token/status');const d=await r.json();
    if(d.title)tEl.textContent=d.title;if(d.subtitle!==undefined)sEl.textContent=d.subtitle;
    if(d.cmd&&d.cmd.seq>lastSeq){
      lastSeq=d.cmd.seq;
      if(d.cmd.action==='play')v.play().catch(()=>{});
      else if(d.cmd.action==='pause')v.pause();
      else if(d.cmd.action==='seek')v.currentTime=d.cmd.valueMs/1000;
      else if(d.cmd.action==='reload'&&d.streamUrl){started=false;v.src=d.streamUrl;v.load();hud.classList.remove('hide');setTimeout(()=>hud.classList.add('hide'),4000);}
    }
    const pos=Math.floor((v.currentTime||0)*1000),dur=Math.floor((v.duration||0)*1000);
    fetch('/s/$token/report?playing='+(v.paused?'0':'1')+'&pos='+pos+'&dur='+dur).catch(()=>{});
  }catch(_){}
},900);
</script>
</body>
</html>""".toByteArray(StandardCharsets.UTF_8)
        writeSimpleResponse(
            output = output,
            code = 200,
            reason = "OK",
            contentType = "text/html; charset=utf-8",
            body = if (headOnly) ByteArray(0) else html,
            explicitLength = html.size.toLong(),
        )
    }

    private fun commonCorsAndDlnaHeaders(): String =
        "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Range, Content-Type\r\n" +
            "Access-Control-Allow-Private-Network: true\r\n" +
            "transferMode.dlna.org: Streaming\r\n" +
            "contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n"

    private fun writeSimpleResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        explicitLength: Long = body.size.toLong(),
    ) {
        val head = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: $explicitLength\r\n" +
            commonCorsAndDlnaHeaders() +
            "Connection: close\r\n\r\n"
        output.write(head.toByteArray(StandardCharsets.ISO_8859_1))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var saw = false
        while (true) {
            val b = input.read()
            if (b == -1) return if (saw) baos.toString(StandardCharsets.ISO_8859_1.name()) else null
            saw = true
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 8192) break
        }
        return baos.toString(StandardCharsets.ISO_8859_1.name())
    }

    private fun parseQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == key) {
                return pair.substring(eq + 1)
            }
        }
        return null
    }

    private fun jsonEscape(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "")

    private fun htmlEscape(raw: String): String =
        raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun generateToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
