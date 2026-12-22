package com.carloj005.awanime.data.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale

internal enum class DlnaSeekStrategy {
    REL_TIME_HHMMSS,
    REL_TIME_HMMSS,
    ABS_TIME_HHMMSS,
    REL_TIME_MS_FRAC,
    REL_BYTE,
}

internal fun interface DlnaSoapExecutor {
    fun execute(
        host: String,
        port: Int,
        path: String,
        headers: Map<String, String>,
        body: ByteArray,
        timeoutMs: Int,
    ): LanHttpResponse
}

/**
 * Pure-Kotlin UPnP / DLNA AVTransport discovery & controller.
 * Works natively with Samsung Smart TV (Tizen), LG Smart TV (webOS), Sony, Philips, Panasonic,
 * Vestel/Telefunken/Toshiba/Finlux/Hitachi/JVC, Hisense, Xbox, Kodi, and VLC without external SDKs.
 */
object DlnaDiscovery {

    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900

    internal const val MAX_PLAUSIBLE_DURATION_MS = 12L * 3600L * 1000L
    internal const val VESTEL_MS_INFLATION_THRESHOLD_MS = 24L * 3600L * 1000L
    private const val RAW_SECONDS_MS_THRESHOLD = 43_200L // 12h in seconds -> unmistakably milliseconds

    private val SEARCH_TARGETS = listOf(
        "urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:service:AVTransport:1",
    )

    suspend fun discoverRenderers(timeoutMs: Int = 2_400): List<CastDevice> = withContext(Dispatchers.IO) {
        val locations = LinkedHashSet<String>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                socket.broadcast = true
                val group = InetAddress.getByName(SSDP_ADDR)

                for (st in SEARCH_TARGETS) {
                    val req = (
                        "M-SEARCH * HTTP/1.1\r\n" +
                            "HOST: $SSDP_ADDR:$SSDP_PORT\r\n" +
                            "MAN: \"ssdp:discover\"\r\n" +
                            "MX: 2\r\n" +
                            "ST: $st\r\n" +
                            "\r\n"
                        ).toByteArray(StandardCharsets.ISO_8859_1)
                    socket.send(DatagramPacket(req, req.size, group, SSDP_PORT))
                }

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val senderIp = packet.address?.hostAddress
                        if (!LanNetworkUtils.isPrivateLanIpv4(senderIp)) continue
                        val text = String(packet.data, 0, packet.length, StandardCharsets.ISO_8859_1)
                        parseSsdpLocation(text)?.let { loc -> locations.add(loc) }
                    } catch (_: Exception) {
                        // Receive timeout tick
                    }
                }
            }
        }

        val devices = LinkedHashMap<String, CastDevice>()
        for (location in locations) {
            fetchDeviceDescription(location)?.let { dev ->
                devices.putIfAbsent(dev.id, dev)
            }
        }
        devices.values.toList()
    }

    internal fun parseSsdpLocation(rawPacket: String): String? {
        for (line in rawPacket.lines()) {
            val sep = line.indexOf(':')
            if (sep <= 0) continue
            if (line.substring(0, sep).trim().equals("LOCATION", ignoreCase = true)) {
                val url = line.substring(sep + 1).trim()
                val uri = runCatching { URI(url) }.getOrNull() ?: return null
                if (uri.scheme.equals("http", ignoreCase = true) && LanNetworkUtils.isPrivateLanIpv4(uri.host)) {
                    return url
                }
            }
        }
        return null
    }

    private fun fetchDeviceDescription(locationUrl: String): CastDevice? {
        val uri = runCatching { URI(locationUrl) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (!LanNetworkUtils.isPrivateLanIpv4(host)) return null
        val port = if (uri.port > 0) uri.port else 80
        val path = buildString {
            append(uri.rawPath?.takeIf { it.isNotBlank() } ?: "/")
            if (!uri.rawQuery.isNullOrBlank()) append("?${uri.rawQuery}")
        }
        val resp = runCatching {
            LanNetworkUtils.httpRequest(host = host, port = port, method = "GET", path = path, timeoutMs = 2_500)
        }.getOrNull() ?: return null
        if (resp.statusCode !in 200..299 || resp.body.isBlank()) return null
        return parseDeviceXml(resp.body, host = host, port = port, baseLocationUrl = locationUrl)
    }

    internal fun parseDeviceXml(
        xml: String,
        host: String,
        port: Int,
        baseLocationUrl: String? = null,
    ): CastDevice? {
        val friendlyName = extractXmlTag(xml, "friendlyName")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val modelName = extractXmlTag(xml, "modelName")?.trim().orEmpty()
        val manufacturer = extractXmlTag(xml, "manufacturer")?.trim().orEmpty()
        val udn = extractXmlTag(xml, "UDN")?.trim()?.takeIf { it.isNotBlank() } ?: "dlna_${host}_$port"
        val urlBase = extractXmlTag(xml, "URLBase")?.trim()?.takeIf { it.startsWith("http://", ignoreCase = true) }
            ?: baseLocationUrl

        val serviceBlocks = Regex("""<service\b[^>]*>(.*?)</service>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()

        var avControlPath: String? = null
        var avServiceType: String? = null
        var rcControlPath: String? = null
        var rcServiceType: String? = null

        for (block in serviceBlocks) {
            val sType = extractXmlTag(block, "serviceType")?.trim().orEmpty()
            val cUrl = extractXmlTag(block, "controlURL")?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val normalizedPath = normalizeControlPath(cUrl, urlBase)
            if (sType.contains("AVTransport", ignoreCase = true) && avControlPath == null) {
                avControlPath = normalizedPath
                avServiceType = sType
            } else if (sType.contains("RenderingControl", ignoreCase = true) && rcControlPath == null) {
                rcControlPath = normalizedPath
                rcServiceType = sType
            }
        }

        if (avControlPath.isNullOrBlank()) return null
        val displayModel = listOf(manufacturer, modelName)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .ifBlank { "Smart TV DLNA" }

        return CastDevice(
            id = "dlna:$udn",
            name = friendlyName,
            model = displayModel,
            host = host,
            port = port,
            protocol = CastProtocol.DLNA,
            controlUrl = avControlPath,
            renderingControlUrl = rcControlPath,
            serviceType = avServiceType ?: "urn:schemas-upnp-org:service:AVTransport:1",
            renderingControlServiceType = rcServiceType ?: "urn:schemas-upnp-org:service:RenderingControl:1",
        )
    }

    internal fun normalizeControlPath(rawUrl: String, baseLocationUrl: String? = null): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true)) {
            val uri = runCatching { URI(trimmed) }.getOrNull()
            if (uri != null) {
                return buildString {
                    append(uri.rawPath?.takeIf { it.isNotBlank() } ?: "/")
                    if (!uri.rawQuery.isNullOrBlank()) append("?${uri.rawQuery}")
                }
            }
        }
        if (trimmed.startsWith("/")) return trimmed
        if (!baseLocationUrl.isNullOrBlank()) {
            val resolved = runCatching { URI(baseLocationUrl).resolve(trimmed) }.getOrNull()
            if (resolved != null && !resolved.rawPath.isNullOrBlank()) {
                return buildString {
                    append(resolved.rawPath)
                    if (!resolved.rawQuery.isNullOrBlank()) append("?${resolved.rawQuery}")
                }
            }
        }
        return "/$trimmed"
    }

    internal fun extractXmlTag(xml: String, tag: String): String? {
        val regex = Regex("""<(?:[A-Za-z0-9_-]+:)?$tag\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?$tag>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return regex.find(xml)?.groupValues?.getOrNull(1)
            ?.replace("&amp;", "&")
            ?.replace("&lt;", "<")
            ?.replace("&gt;", ">")
            ?.replace("&quot;", "\"")
            ?.replace("&apos;", "'")
    }

    internal fun parseSoapError(xml: String): Pair<Int?, String?> {
        val code = extractXmlTag(xml, "errorCode")?.trim()?.toIntOrNull()
        val desc = extractXmlTag(xml, "errorDescription")?.trim()?.takeIf { it.isNotBlank() }
        return code to desc
    }

    internal fun buildDidlLiteMetadata(
        title: String,
        subtitle: String,
        posterUrl: String?,
        mediaUrl: String,
        mimeType: String,
        durationMs: Long = 0L,
        sizeBytes: Long? = null,
    ): String {
        val safeTitle = xmlEscape(if (subtitle.isNotBlank()) "$title — $subtitle" else title)
        val safeUrl = xmlEscape(mediaUrl)
        val artTag = if (!posterUrl.isNullOrBlank()) {
            "<upnp:albumArtURI>${xmlEscape(posterUrl)}</upnp:albumArtURI>"
        } else {
            ""
        }
        val protoInfo = "http-get:*:$mimeType:DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
        val resAttrs = buildString {
            append("""protocolInfo="$protoInfo"""")
            if (durationMs > 0L) {
                append(""" duration="${formatDlnaTime(durationMs)}"""")
            }
            if (sizeBytes != null && sizeBytes > 0L) {
                append(""" size="$sizeBytes"""")
            }
        }
        return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:dlna="urn:schemas-dlna-org:metadata-1-0/">""" +
            """<item id="1" parentID="0" restricted="1">""" +
            """<dc:title>$safeTitle</dc:title>""" +
            """<upnp:class>object.item.videoItem</upnp:class>""" +
            artTag +
            """<res $resAttrs>$safeUrl</res>""" +
            """</item></DIDL-Lite>"""
    }

    internal fun formatDlnaTime(positionMs: Long): String {
        val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    internal fun formatDlnaTimeSingleHour(positionMs: Long): String {
        val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    }

    internal fun formatDlnaTimeWithMillis(positionMs: Long): String {
        val safeMs = positionMs.coerceAtLeast(0L)
        val totalSec = safeMs / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        val ms = safeMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, ms)
    }

    internal fun parseDlnaTimeMs(raw: String?): Long {
        val trimmed = raw?.trim() ?: return 0L
        if (trimmed.isEmpty() || trimmed.equals("NOT_IMPLEMENTED", ignoreCase = true) || trimmed.startsWith("-")) {
            return 0L
        }
        val clean = trimmed.substringBefore('.').substringBefore('/')
        val fracStr = if ('.' in trimmed) {
            trimmed.substringAfter('.').takeWhile { it.isDigit() }
        } else {
            ""
        }
        val fracMs = when (fracStr.length) {
            0 -> 0L
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            else -> fracStr.take(3).toLongOrNull() ?: 0L
        }

        if (':' !in clean) {
            val numeric = clean.toLongOrNull() ?: return 0L
            if (numeric <= 0L) return 0L
            return if (numeric >= RAW_SECONDS_MS_THRESHOLD) numeric else numeric * 1000L + fracMs
        }

        val parts = clean.split(':')
        if (parts.size == 2) {
            val m = parts[0].toLongOrNull() ?: return 0L
            val s = parts[1].toLongOrNull() ?: return 0L
            return ((m * 60L) + s).coerceAtLeast(0L) * 1000L + fracMs
        }
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        // Vestel/Telefunken quirk: some firmwares stuff milliseconds into the seconds field (`00:00:1397000`).
        if (h == 0L && m == 0L && s >= RAW_SECONDS_MS_THRESHOLD) {
            return s
        }
        return ((h * 3600L) + (m * 60L) + s).coerceAtLeast(0L) * 1000L + fracMs
    }

    /**
     * Guards against the Vestel / Telefunken / Toshiba UPnP `GetPositionInfo` bug where `TrackDuration`
     * is formatted with milliseconds treated as seconds (e.g. a 23:17 episode reported as `388:03:20`,
     * exactly 1000x inflated). Never lets a >12h bogus duration overwrite a valid known duration.
     */
    internal fun sanitizeDlnaDurationMs(reportedMs: Long, knownDurationMs: Long): Long {
        val safeKnown = knownDurationMs.coerceAtLeast(0L)
        if (reportedMs <= 0L) return safeKnown

        if (safeKnown > 0L) {
            val scaledDown = reportedMs / 1000L
            if (reportedMs > safeKnown * 10L &&
                scaledDown in (safeKnown / 2L).coerceAtLeast(1_000L)..(safeKnown * 2L)
            ) {
                return scaledDown
            }
            if (reportedMs > MAX_PLAUSIBLE_DURATION_MS && safeKnown <= MAX_PLAUSIBLE_DURATION_MS) {
                return safeKnown
            }
            return reportedMs
        }

        if (reportedMs >= VESTEL_MS_INFLATION_THRESHOLD_MS) {
            val scaledDown = reportedMs / 1000L
            if (scaledDown in 10_000L..MAX_PLAUSIBLE_DURATION_MS) {
                return scaledDown
            }
            return 0L
        }
        return reportedMs
    }

    /**
     * Guards `RelTime` against 1000x millisecond-as-seconds inflation on buggy DLNA renderers.
     */
    internal fun sanitizeDlnaPositionMs(reportedPosMs: Long, effectiveDurationMs: Long): Long {
        if (reportedPosMs <= 0L) return 0L
        if (effectiveDurationMs > 0L && reportedPosMs > effectiveDurationMs * 2L) {
            val scaledDown = reportedPosMs / 1000L
            if (scaledDown <= effectiveDurationMs + 10_000L) {
                return scaledDown
            }
            return effectiveDurationMs
        }
        if (effectiveDurationMs <= 0L && reportedPosMs >= VESTEL_MS_INFLATION_THRESHOLD_MS) {
            return (reportedPosMs / 1000L).coerceAtLeast(0L)
        }
        return reportedPosMs
    }

    internal fun xmlEscape(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}

internal class DlnaCastTransport(
    override val device: CastDevice,
    private val onStatusUpdate: (CastPlaybackState, Long, Long, Float?) -> Unit,
    private val onDisconnected: (String?) -> Unit,
    private val soapExecutor: DlnaSoapExecutor = DlnaSoapExecutor { host, port, path, headers, body, timeoutMs ->
        LanNetworkUtils.httpRequest(
            host = host,
            port = port,
            method = "POST",
            path = path,
            headers = headers,
            body = body,
            timeoutMs = timeoutMs,
        )
    },
    private val pollIntervalMs: Long = 2_000L,
) : ActiveCastTransport {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Serialize ALL UPnP SOAP calls so background polling never collides with Pause/Seek/SetVolume
    // on single-threaded Vestel / Telefunken / embedded Smart TV HTTP servers.
    private val soapMutex = Mutex()
    private var pollJob: Job? = null
    private var initialSeekJob: Job? = null

    @Volatile
    private var closed = false
    @Volatile
    private var lastKnownDurationMs = 0L
    @Volatile
    private var totalMediaSizeBytes = 0L
    @Volatile
    private var pausePollingUntilMs = 0L
    @Volatile
    private var preferredSeekStrategy: DlnaSeekStrategy? = null
    @Volatile
    private var initialVolumeFetched = false

    private val avControlUrl: String = device.controlUrl ?: "/upnp/control/AVTransport1"
    private val avServiceType: String = device.serviceType ?: "urn:schemas-upnp-org:service:AVTransport:1"
    private val rcServiceType: String =
        device.renderingControlServiceType ?: "urn:schemas-upnp-org:service:RenderingControl:1"

    override suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                pollJob?.cancel()
                initialSeekJob?.cancel()
                preferredSeekStrategy = null
                initialVolumeFetched = false

                server.updateMedia(media)
                // Use local HTTP MP4 relay for Smart TV DLNA compatibility (HTTP Range + DLNA headers + HEAD Content-Length)
                val (mediaUrl, mimeType, isMp4) = when {
                    media.isOfflineFile || !media.mp4Url.isNullOrBlank() ->
                        Triple(server.mp4RelayUrl(), "video/mp4", true)
                    !media.hlsUrl.isNullOrBlank() ->
                        Triple(server.hlsRelayUrl(), "application/vnd.apple.mpegurl", false)
                    else -> throw IOException("Nessuno stream disponibile per questa Smart TV DLNA.")
                }

                lastKnownDurationMs = media.durationMs.coerceAtLeast(0L)
                totalMediaSizeBytes = if (isMp4) {
                    runCatching { server.probeActiveMp4SizeBytes() }.getOrNull() ?: 0L
                } else {
                    0L
                }
                deferPolling(2_000L)

                runCatching {
                    soapAction(
                        path = avControlUrl,
                        serviceType = avServiceType,
                        action = "Stop",
                        innerXml = "<InstanceID>0</InstanceID>",
                    )
                }

                val didl = DlnaDiscovery.buildDidlLiteMetadata(
                    title = media.title,
                    subtitle = media.subtitle,
                    posterUrl = media.posterUrl,
                    mediaUrl = mediaUrl,
                    mimeType = mimeType,
                    durationMs = lastKnownDurationMs,
                    sizeBytes = totalMediaSizeBytes.takeIf { it > 0L },
                )
                var setUriResp = soapAction(
                    path = avControlUrl,
                    serviceType = avServiceType,
                    action = "SetAVTransportURI",
                    innerXml = "<InstanceID>0</InstanceID>" +
                        "<CurrentURI>${DlnaDiscovery.xmlEscape(mediaUrl)}</CurrentURI>" +
                        "<CurrentURIMetaData>${DlnaDiscovery.xmlEscape(didl)}</CurrentURIMetaData>",
                )
                // Fallback for strict TVs that reject DIDL-Lite metadata: retry with empty metadata
                if (setUriResp.statusCode !in 200..299) {
                    setUriResp = soapAction(
                        path = avControlUrl,
                        serviceType = avServiceType,
                        action = "SetAVTransportURI",
                        innerXml = "<InstanceID>0</InstanceID>" +
                            "<CurrentURI>${DlnaDiscovery.xmlEscape(mediaUrl)}</CurrentURI>" +
                            "<CurrentURIMetaData></CurrentURIMetaData>",
                    )
                }
                if (setUriResp.statusCode !in 200..299) {
                    val (errCode, errDesc) = DlnaDiscovery.parseSoapError(setUriResp.body)
                    val detail = listOfNotNull(errCode?.let { "UPnP $it" }, errDesc).joinToString(" ")
                        .ifBlank { "HTTP ${setUriResp.statusCode}" }
                    throw IOException("Smart TV ha rifiutato lo stream DLNA ($detail).")
                }

                val playResp = soapAction(
                    path = avControlUrl,
                    serviceType = avServiceType,
                    action = "Play",
                    innerXml = "<InstanceID>0</InstanceID><Speed>1</Speed>",
                )
                if (playResp.statusCode !in 200..299) {
                    val (errCode, _) = DlnaDiscovery.parseSoapError(playResp.body)
                    val detail = errCode?.let { "UPnP $it" } ?: "HTTP ${playResp.statusCode}"
                    throw IOException("Impossibile avviare la riproduzione sulla TV ($detail).")
                }

                onStatusUpdate(CastPlaybackState.BUFFERING, media.startPositionMs, lastKnownDurationMs, null)

                if (media.startPositionMs >= 3_000L) {
                    scheduleInitialResumeSeek(media.startPositionMs)
                }
                startPolling()
            }
        }

    private fun scheduleInitialResumeSeek(startPositionMs: Long) {
        initialSeekJob?.cancel()
        initialSeekJob = scope.launch {
            // Wait until the TV transitions out of TRANSITIONING into PLAYING before seeking
            // (Vestel / Samsung DLNA stacks throw UPnP 701 if Seek arrives mid-buffering).
            val deadline = System.currentTimeMillis() + 6_000L
            while (isActive && !closed && System.currentTimeMillis() < deadline) {
                delay(550L)
                val state = runCatching { queryTransportState() }.getOrNull()
                if (state == "PLAYING") break
            }
            if (!closed) {
                delay(350L)
                if (!closed) {
                    seekTo(startPositionMs)
                }
            }
        }
    }

    override suspend fun play(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            deferPolling(1_600L)
            var resp = soapAction(
                path = avControlUrl,
                serviceType = avServiceType,
                action = "Play",
                innerXml = "<InstanceID>0</InstanceID><Speed>1</Speed>",
            )
            if (resp.statusCode !in 200..299) {
                delay(250L)
                resp = soapAction(
                    path = avControlUrl,
                    serviceType = avServiceType,
                    action = "Play",
                    innerXml = "<InstanceID>0</InstanceID><Speed>1</Speed>",
                    soapActionHeaderName = "SOAPAction",
                )
            }
            if (resp.statusCode !in 200..299) {
                // Some Vestel firmwares return 500/701 even when already transitioned to PLAYING
                val actualState = runCatching { queryTransportState() }.getOrNull()
                if (actualState == "PLAYING") return@runCatching
                val (errCode, errDesc) = DlnaDiscovery.parseSoapError(resp.body)
                val detail = errCode?.let { "UPnP $it${errDesc?.let { d -> " $d" }.orEmpty()}" }
                    ?: "HTTP ${resp.statusCode}"
                throw IOException("DLNA Play rifiutato ($detail)")
            }
            Unit
        }
    }

    override suspend fun pause(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            deferPolling(1_600L)
            var resp = soapAction(
                path = avControlUrl,
                serviceType = avServiceType,
                action = "Pause",
                innerXml = "<InstanceID>0</InstanceID>",
            )
            if (resp.statusCode !in 200..299) {
                delay(250L)
                resp = soapAction(
                    path = avControlUrl,
                    serviceType = avServiceType,
                    action = "Pause",
                    innerXml = "<InstanceID>0</InstanceID>",
                    soapActionHeaderName = "SOAPAction",
                )
            }
            if (resp.statusCode !in 200..299) {
                // Vestel quirk: TV may visually pause while returning a SOAP Fault on Pause
                val actualState = runCatching { queryTransportState() }.getOrNull()
                if (actualState == "PAUSED_PLAYBACK" || actualState == "PAUSED") return@runCatching
                val (errCode, errDesc) = DlnaDiscovery.parseSoapError(resp.body)
                val detail = errCode?.let { "UPnP $it${errDesc?.let { d -> " $d" }.orEmpty()}" }
                    ?: "HTTP ${resp.statusCode}"
                throw IOException("DLNA Pause rifiutato ($detail)")
            }
            Unit
        }
    }

    override suspend fun seekTo(positionMs: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            deferPolling(1_800L)
            val knownDur = lastKnownDurationMs
            val clampedMs = if (knownDur > 1_000L) {
                positionMs.coerceIn(0L, knownDur - 1_000L)
            } else {
                positionMs.coerceAtLeast(0L)
            }

            val candidates = buildSeekStrategyList(knownDur)
            var lastErrorDetail = "HTTP 500"
            var triedAltHeaderCasing = false

            for (strategy in candidates) {
                val (unit, target) = buildSeekUnitAndTarget(strategy, clampedMs, knownDur) ?: continue
                var resp = sendSeekSoap(unit, target, "SOAPACTION")
                if (resp.statusCode in 200..299) {
                    preferredSeekStrategy = strategy
                    return@runCatching
                }

                var (errCode, errDesc) = DlnaDiscovery.parseSoapError(resp.body)
                // UPnP 701 (Transition not available) can occur briefly while TV is buffering -> retry once
                if (errCode == 701) {
                    delay(300L)
                    resp = sendSeekSoap(unit, target, "SOAPACTION")
                    if (resp.statusCode in 200..299) {
                        preferredSeekStrategy = strategy
                        return@runCatching
                    }
                    val parsed = DlnaDiscovery.parseSoapError(resp.body)
                    errCode = parsed.first
                    errDesc = parsed.second
                }

                if (!triedAltHeaderCasing && (resp.statusCode == 400 || resp.statusCode == 401 || errCode == 401)) {
                    triedAltHeaderCasing = true
                    resp = sendSeekSoap(unit, target, "SOAPAction")
                    if (resp.statusCode in 200..299) {
                        preferredSeekStrategy = strategy
                        return@runCatching
                    }
                    val parsed = DlnaDiscovery.parseSoapError(resp.body)
                    errCode = parsed.first
                    errDesc = parsed.second
                }

                lastErrorDetail = errCode?.let { "UPnP $it${errDesc?.let { d -> " $d" }.orEmpty()}" }
                    ?: "HTTP ${resp.statusCode}"
                if (errCode == 401) break
            }

            throw IOException("DLNA Seek rifiutato ($lastErrorDetail)")
        }
    }

    override suspend fun setVolume(volume01: Float): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val rcPath = device.renderingControlUrl ?: return@runCatching
            deferPolling(1_000L)
            val volInt = (volume01.coerceIn(0f, 1f) * 100f).toInt()
            val resp = soapAction(
                path = rcPath,
                serviceType = rcServiceType,
                action = "SetVolume",
                innerXml = "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$volInt</DesiredVolume>",
            )
            if (resp.statusCode !in 200..299) {
                throw IOException("DLNA SetVolume HTTP ${resp.statusCode}")
            }
            Unit
        }
    }

    override suspend fun stopAndClose() {
        closed = true
        initialSeekJob?.cancel()
        pollJob?.cancel()
        withContext(Dispatchers.IO) {
            runCatching {
                soapAction(avControlUrl, avServiceType, "Stop", "<InstanceID>0</InstanceID>")
            }
        }
        scope.cancel()
    }

    private fun deferPolling(ms: Long) {
        val target = System.currentTimeMillis() + ms
        if (target > pausePollingUntilMs) {
            pausePollingUntilMs = target
        }
    }

    private fun buildSeekStrategyList(knownDurMs: Long): List<DlnaSeekStrategy> {
        val all = buildList {
            preferredSeekStrategy?.let { add(it) }
            add(DlnaSeekStrategy.REL_TIME_HHMMSS)
            add(DlnaSeekStrategy.REL_TIME_HMMSS)
            add(DlnaSeekStrategy.ABS_TIME_HHMMSS)
            add(DlnaSeekStrategy.REL_TIME_MS_FRAC)
            if (totalMediaSizeBytes > 0L && knownDurMs > 0L) {
                add(DlnaSeekStrategy.REL_BYTE)
            }
        }
        return all.distinct()
    }

    private fun buildSeekUnitAndTarget(
        strategy: DlnaSeekStrategy,
        positionMs: Long,
        knownDurMs: Long,
    ): Pair<String, String>? {
        return when (strategy) {
            DlnaSeekStrategy.REL_TIME_HHMMSS -> "REL_TIME" to DlnaDiscovery.formatDlnaTime(positionMs)
            DlnaSeekStrategy.REL_TIME_HMMSS -> "REL_TIME" to DlnaDiscovery.formatDlnaTimeSingleHour(positionMs)
            DlnaSeekStrategy.ABS_TIME_HHMMSS -> "ABS_TIME" to DlnaDiscovery.formatDlnaTime(positionMs)
            DlnaSeekStrategy.REL_TIME_MS_FRAC -> "REL_TIME" to DlnaDiscovery.formatDlnaTimeWithMillis(positionMs)
            DlnaSeekStrategy.REL_BYTE -> {
                if (totalMediaSizeBytes <= 0L || knownDurMs <= 0L) return null
                val fraction = (positionMs.toDouble() / knownDurMs.toDouble()).coerceIn(0.0, 0.995)
                val byteOffset = (fraction * totalMediaSizeBytes.toDouble()).toLong().coerceAtLeast(0L)
                "X_DLNA_REL_BYTE" to byteOffset.toString()
            }
        }
    }

    private suspend fun sendSeekSoap(unit: String, target: String, headerName: String): LanHttpResponse {
        return soapAction(
            path = avControlUrl,
            serviceType = avServiceType,
            action = "Seek",
            innerXml = "<InstanceID>0</InstanceID><Unit>$unit</Unit><Target>$target</Target>",
            soapActionHeaderName = headerName,
        )
    }

    private suspend fun queryTransportState(): String? {
        val resp = soapAction(avControlUrl, avServiceType, "GetTransportInfo", "<InstanceID>0</InstanceID>")
        if (resp.statusCode !in 200..299) return null
        return DlnaDiscovery.extractXmlTag(resp.body, "CurrentTransportState")?.trim()?.uppercase(Locale.ROOT)
    }

    private suspend fun queryInitialVolume(): Float? {
        val rcPath = device.renderingControlUrl ?: return null
        val resp = soapAction(
            path = rcPath,
            serviceType = rcServiceType,
            action = "GetVolume",
            innerXml = "<InstanceID>0</InstanceID><Channel>Master</Channel>",
        )
        if (resp.statusCode !in 200..299) return null
        val raw = DlnaDiscovery.extractXmlTag(resp.body, "CurrentVolume")?.trim()?.toIntOrNull() ?: return null
        return (raw.coerceIn(0, 100) / 100f)
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var consecutiveErrors = 0
            while (isActive && !closed) {
                delay(pollIntervalMs)
                val now = System.currentTimeMillis()
                val waitRemaining = pausePollingUntilMs - now
                if (waitRemaining > 0L) {
                    delay(waitRemaining.coerceAtMost(2_000L))
                }
                if (closed) break
                try {
                    val transportResp = soapAction(avControlUrl, avServiceType, "GetTransportInfo", "<InstanceID>0</InstanceID>")
                    val posResp = soapAction(avControlUrl, avServiceType, "GetPositionInfo", "<InstanceID>0</InstanceID>")
                    if (transportResp.statusCode in 200..299 && posResp.statusCode in 200..299) {
                        consecutiveErrors = 0
                        val stateStr = DlnaDiscovery.extractXmlTag(transportResp.body, "CurrentTransportState")
                            ?.trim()
                            .orEmpty()
                        val rawRel = DlnaDiscovery.parseDlnaTimeMs(DlnaDiscovery.extractXmlTag(posResp.body, "RelTime"))
                        val rawDur = DlnaDiscovery.parseDlnaTimeMs(DlnaDiscovery.extractXmlTag(posResp.body, "TrackDuration"))
                        val durTime = DlnaDiscovery.sanitizeDlnaDurationMs(rawDur, lastKnownDurationMs)
                        if (durTime > 0L) lastKnownDurationMs = durTime
                        val relTime = DlnaDiscovery.sanitizeDlnaPositionMs(rawRel, durTime)

                        val mapped = when (stateStr.uppercase(Locale.ROOT)) {
                            "PLAYING" -> CastPlaybackState.PLAYING
                            "PAUSED_PLAYBACK", "PAUSED" -> CastPlaybackState.PAUSED
                            "TRANSITIONING" -> CastPlaybackState.BUFFERING
                            "STOPPED", "NO_MEDIA_PRESENT" -> {
                                if (durTime > 0L && relTime >= durTime - 5_000L) CastPlaybackState.ENDED
                                else CastPlaybackState.PAUSED
                            }
                            else -> CastPlaybackState.BUFFERING
                        }

                        var vol: Float? = null
                        if (!initialVolumeFetched && mapped == CastPlaybackState.PLAYING) {
                            initialVolumeFetched = true
                            vol = runCatching { queryInitialVolume() }.getOrNull()
                        }
                        onStatusUpdate(mapped, relTime, durTime, vol)
                    } else {
                        consecutiveErrors++
                    }
                } catch (_: Exception) {
                    consecutiveErrors++
                }
                if (consecutiveErrors >= 6 && !closed) {
                    onDisconnected("Connessione DLNA con ${device.name} persa.")
                    break
                }
            }
        }
    }

    private suspend fun soapAction(
        path: String,
        serviceType: String,
        action: String,
        innerXml: String,
        soapActionHeaderName: String = "SOAPACTION",
    ): LanHttpResponse = soapMutex.withLock {
        val envelope = """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body><u:$action xmlns:u="$serviceType">$innerXml</u:$action></s:Body></s:Envelope>"""
        val bytes = envelope.toByteArray(StandardCharsets.UTF_8)
        soapExecutor.execute(
            host = device.host,
            port = device.port,
            path = path,
            headers = mapOf(
                "Content-Type" to "text/xml; charset=\"utf-8\"",
                soapActionHeaderName to "\"$serviceType#$action\"",
                "User-Agent" to "UPnP/1.0 DLNADOC/1.50 AWAnime/1.9",
            ),
            body = bytes,
            timeoutMs = 5_000,
        )
    }
}
