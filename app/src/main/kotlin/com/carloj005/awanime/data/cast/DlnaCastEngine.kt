package com.carloj005.awanime.data.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin UPnP / DLNA AVTransport discovery & controller.
 * Works natively with Samsung Smart TV (Tizen), LG Smart TV (webOS), Sony, Philips, Panasonic,
 * Hisense, Xbox, Kodi, and VLC without external SDKs.
 */
object DlnaDiscovery {

    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900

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
        return parseDeviceXml(resp.body, host = host, port = port)
    }

    internal fun parseDeviceXml(xml: String, host: String, port: Int): CastDevice? {
        val friendlyName = extractXmlTag(xml, "friendlyName")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val modelName = extractXmlTag(xml, "modelName")?.trim().orEmpty()
        val manufacturer = extractXmlTag(xml, "manufacturer")?.trim().orEmpty()
        val udn = extractXmlTag(xml, "UDN")?.trim()?.takeIf { it.isNotBlank() } ?: "dlna_${host}_$port"

        val serviceBlocks = Regex("""<service\b[^>]*>(.*?)</service>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()

        var avControlPath: String? = null
        var avServiceType: String? = null
        var rcControlPath: String? = null

        for (block in serviceBlocks) {
            val sType = extractXmlTag(block, "serviceType")?.trim().orEmpty()
            val cUrl = extractXmlTag(block, "controlURL")?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val normalizedPath = normalizeControlPath(cUrl)
            if (sType.contains("AVTransport", ignoreCase = true) && avControlPath == null) {
                avControlPath = normalizedPath
                avServiceType = sType
            } else if (sType.contains("RenderingControl", ignoreCase = true) && rcControlPath == null) {
                rcControlPath = normalizedPath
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
        )
    }

    private fun normalizeControlPath(rawUrl: String): String {
        if (rawUrl.startsWith("http://", ignoreCase = true)) {
            val uri = runCatching { URI(rawUrl) }.getOrNull()
            if (uri != null) {
                return buildString {
                    append(uri.rawPath?.takeIf { it.isNotBlank() } ?: "/")
                    if (!uri.rawQuery.isNullOrBlank()) append("?${uri.rawQuery}")
                }
            }
        }
        return if (rawUrl.startsWith("/")) rawUrl else "/$rawUrl"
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

    internal fun buildDidlLiteMetadata(
        title: String,
        subtitle: String,
        posterUrl: String?,
        mediaUrl: String,
        mimeType: String,
    ): String {
        val safeTitle = xmlEscape(if (subtitle.isNotBlank()) "$title — $subtitle" else title)
        val safeUrl = xmlEscape(mediaUrl)
        val artTag = if (!posterUrl.isNullOrBlank()) {
            "<upnp:albumArtURI>${xmlEscape(posterUrl)}</upnp:albumArtURI>"
        } else {
            ""
        }
        val protoInfo = "http-get:*:$mimeType:DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
        return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""" +
            """<item id="1" parentID="0" restricted="1">""" +
            """<dc:title>$safeTitle</dc:title>""" +
            """<upnp:class>object.item.videoItem.movie</upnp:class>""" +
            artTag +
            """<res protocolInfo="$protoInfo">$safeUrl</res>""" +
            """</item></DIDL-Lite>"""
    }

    internal fun formatDlnaTime(positionMs: Long): String {
        val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    internal fun parseDlnaTimeMs(raw: String?): Long {
        val clean = raw?.trim()?.substringBefore('.') ?: return 0L
        val parts = clean.split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        return ((h * 3600L) + (m * 60L) + s).coerceAtLeast(0L) * 1000L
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
) : ActiveCastTransport {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    @Volatile
    private var closed = false
    @Volatile
    private var lastKnownDurationMs = 0L

    private val avControlUrl: String = device.controlUrl ?: "/upnp/control/AVTransport1"
    private val avServiceType: String = device.serviceType ?: "urn:schemas-upnp-org:service:AVTransport:1"

    override suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                server.updateMedia(media)
                // Use local HTTP MP4 relay for Samsung/LG DLNA compatibility (supports HTTP Range + DLNA headers)
                val (mediaUrl, mimeType) = when {
                    media.isOfflineFile || !media.mp4Url.isNullOrBlank() ->
                        server.mp4RelayUrl() to "video/mp4"
                    !media.hlsUrl.isNullOrBlank() ->
                        server.hlsRelayUrl() to "application/vnd.apple.mpegurl"
                    else -> throw IOException("Nessuno stream disponibile per questa Smart TV DLNA.")
                }

                lastKnownDurationMs = media.durationMs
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
                )
                val setUriResp = soapAction(
                    path = avControlUrl,
                    serviceType = avServiceType,
                    action = "SetAVTransportURI",
                    innerXml = "<InstanceID>0</InstanceID>" +
                        "<CurrentURI>${DlnaDiscovery.xmlEscape(mediaUrl)}</CurrentURI>" +
                        "<CurrentURIMetaData>${DlnaDiscovery.xmlEscape(didl)}</CurrentURIMetaData>",
                )
                if (setUriResp.statusCode !in 200..299) {
                    throw IOException("Smart TV ha rifiutato lo stream (DLNA HTTP ${setUriResp.statusCode}).")
                }

                val playResp = soapAction(
                    path = avControlUrl,
                    serviceType = avServiceType,
                    action = "Play",
                    innerXml = "<InstanceID>0</InstanceID><Speed>1</Speed>",
                )
                if (playResp.statusCode !in 200..299) {
                    throw IOException("Impossibile avviare la riproduzione sulla TV (HTTP ${playResp.statusCode}).")
                }

                onStatusUpdate(CastPlaybackState.BUFFERING, media.startPositionMs, media.durationMs, null)

                if (media.startPositionMs >= 3_000L) {
                    scope.launch {
                        delay(1_200L)
                        if (!closed) {
                            seekTo(media.startPositionMs)
                        }
                    }
                }
                startPolling()
            }
        }

    override suspend fun play(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val r = soapAction(avControlUrl, avServiceType, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
            if (r.statusCode !in 200..299) throw IOException("DLNA Play HTTP ${r.statusCode}")
            Unit
        }
    }

    override suspend fun pause(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val r = soapAction(avControlUrl, avServiceType, "Pause", "<InstanceID>0</InstanceID>")
            if (r.statusCode !in 200..299) throw IOException("DLNA Pause HTTP ${r.statusCode}")
            Unit
        }
    }

    override suspend fun seekTo(positionMs: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = DlnaDiscovery.formatDlnaTime(positionMs)
            val r = soapAction(
                avControlUrl,
                avServiceType,
                "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$target</Target>",
            )
            if (r.statusCode !in 200..299) throw IOException("DLNA Seek HTTP ${r.statusCode}")
            Unit
        }
    }

    override suspend fun setVolume(volume01: Float): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val rcPath = device.renderingControlUrl ?: return@runCatching
            val volInt = (volume01.coerceIn(0f, 1f) * 100f).toInt()
            soapAction(
                path = rcPath,
                serviceType = "urn:schemas-upnp-org:service:RenderingControl:1",
                action = "SetVolume",
                innerXml = "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$volInt</DesiredVolume>",
            )
            Unit
        }
    }

    override suspend fun stopAndClose() {
        closed = true
        pollJob?.cancel()
        withContext(Dispatchers.IO) {
            runCatching {
                soapAction(avControlUrl, avServiceType, "Stop", "<InstanceID>0</InstanceID>")
            }
        }
        scope.cancel()
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var consecutiveErrors = 0
            while (isActive && !closed) {
                delay(1_400L)
                try {
                    val transportResp = soapAction(avControlUrl, avServiceType, "GetTransportInfo", "<InstanceID>0</InstanceID>")
                    val posResp = soapAction(avControlUrl, avServiceType, "GetPositionInfo", "<InstanceID>0</InstanceID>")
                    if (transportResp.statusCode in 200..299 && posResp.statusCode in 200..299) {
                        consecutiveErrors = 0
                        val stateStr = DlnaDiscovery.extractXmlTag(transportResp.body, "CurrentTransportState").orEmpty()
                        val relTime = DlnaDiscovery.parseDlnaTimeMs(DlnaDiscovery.extractXmlTag(posResp.body, "RelTime"))
                        val durTime = DlnaDiscovery.parseDlnaTimeMs(DlnaDiscovery.extractXmlTag(posResp.body, "TrackDuration"))
                            .takeIf { it > 0L } ?: lastKnownDurationMs
                        if (durTime > 0L) lastKnownDurationMs = durTime
                        val mapped = when (stateStr.uppercase(Locale.ROOT)) {
                            "PLAYING" -> CastPlaybackState.PLAYING
                            "PAUSED_PLAYBACK" -> CastPlaybackState.PAUSED
                            "TRANSITIONING" -> CastPlaybackState.BUFFERING
                            "STOPPED", "NO_MEDIA_PRESENT" -> {
                                if (durTime > 0L && relTime >= durTime - 5_000L) CastPlaybackState.ENDED
                                else CastPlaybackState.PAUSED
                            }
                            else -> CastPlaybackState.BUFFERING
                        }
                        onStatusUpdate(mapped, relTime, durTime, null)
                    } else {
                        consecutiveErrors++
                    }
                } catch (_: Exception) {
                    consecutiveErrors++
                }
                if (consecutiveErrors >= 5 && !closed) {
                    onDisconnected("Connessione DLNA con ${device.name} persa.")
                    break
                }
            }
        }
    }

    private fun soapAction(
        path: String,
        serviceType: String,
        action: String,
        innerXml: String,
    ): LanHttpResponse {
        val envelope = """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body><u:$action xmlns:u="$serviceType">$innerXml</u:$action></s:Body></s:Envelope>"""
        val bytes = envelope.toByteArray(StandardCharsets.UTF_8)
        return LanNetworkUtils.httpRequest(
            host = device.host,
            port = device.port,
            method = "POST",
            path = path,
            headers = mapOf(
                "Content-Type" to "text/xml; charset=\"utf-8\"",
                "SOAPACTION" to "\"$serviceType#$action\"",
            ),
            body = bytes,
            timeoutMs = 5_000,
        )
    }
}
