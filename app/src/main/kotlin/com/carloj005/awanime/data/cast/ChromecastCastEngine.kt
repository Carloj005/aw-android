package com.carloj005.awanime.data.cast

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

data class CastV2Message(
    val sourceId: String,
    val destinationId: String,
    val namespace: String,
    val payloadUtf8: String,
)

/**
 * Pure-Kotlin protobuf wire codec for Google Cast v2 (`CASTV2_1_0`) messages.
 * Zero external dependencies and 100% immune to R8 reflection stripping.
 */
object CastV2MessageCodec {
    fun encode(msg: CastV2Message): ByteArray {
        val out = ByteArrayOutputStream(msg.payloadUtf8.length + 96)
        // field 1: protocol_version = 0 (CASTV2_1_0)
        writeVarintField(out, 1, 0)
        // field 2: source_id
        writeStringField(out, 2, msg.sourceId)
        // field 3: destination_id
        writeStringField(out, 3, msg.destinationId)
        // field 4: namespace
        writeStringField(out, 4, msg.namespace)
        // field 5: payload_type = 0 (STRING)
        writeVarintField(out, 5, 0)
        // field 6: payload_utf8
        writeStringField(out, 6, msg.payloadUtf8)
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): CastV2Message? {
        var idx = 0
        var sourceId = ""
        var destId = ""
        var namespace = ""
        var payloadUtf8 = ""

        while (idx < bytes.size) {
            val tagPair = readVarint(bytes, idx) ?: return null
            val tag = tagPair.first.toInt()
            idx = tagPair.second
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07

            when (wireType) {
                0 -> { // varint
                    val v = readVarint(bytes, idx) ?: return null
                    idx = v.second
                }
                2 -> { // length-delimited
                    val lenPair = readVarint(bytes, idx) ?: return null
                    val len = lenPair.first.toInt()
                    idx = lenPair.second
                    if (len < 0 || idx + len > bytes.size) return null
                    val slice = String(bytes, idx, len, StandardCharsets.UTF_8)
                    idx += len
                    when (fieldNum) {
                        2 -> sourceId = slice
                        3 -> destId = slice
                        4 -> namespace = slice
                        6 -> payloadUtf8 = slice
                    }
                }
                else -> return null
            }
        }
        if (namespace.isEmpty()) return null
        return CastV2Message(
            sourceId = sourceId,
            destinationId = destId,
            namespace = namespace,
            payloadUtf8 = payloadUtf8,
        )
    }

    private fun writeVarintField(out: ByteArrayOutputStream, fieldNum: Int, value: Long) {
        writeVarint(out, ((fieldNum shl 3) or 0).toLong())
        writeVarint(out, value)
    }

    private fun writeStringField(out: ByteArrayOutputStream, fieldNum: Int, value: String) {
        val data = value.toByteArray(StandardCharsets.UTF_8)
        writeVarint(out, ((fieldNum shl 3) or 2).toLong())
        writeVarint(out, data.size.toLong())
        out.write(data)
    }

    private fun writeVarint(out: ByteArrayOutputStream, raw: Long) {
        var v = raw
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
    }

    private fun readVarint(bytes: ByteArray, startIdx: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var idx = startIdx
        while (idx < bytes.size && shift < 64) {
            val b = bytes[idx++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to idx
            shift += 7
        }
        return null
    }
}

/**
 * Native Google Cast v2 transport for Android TV, Google TV, Chromecast, Sony/TCL/Philips TVs.
 * Sends direct HTTPS 1080p HLS streams to Default Media Receiver (`CC1AD845`) for 0ms phone-relay latency,
 * falling back to `LocalCastMediaServer` only for offline local MP4 downloads.
 */
internal class ChromecastCastTransport(
    override val device: CastDevice,
    private val onStatusUpdate: (CastPlaybackState, Long, Long, Float?) -> Unit,
    private val onDisconnected: (String?) -> Unit,
) : ActiveCastTransport {

    companion object {
        private const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        private const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
        private const val DEFAULT_MEDIA_RECEIVER_APP_ID = "CC1AD845"
        private const val SENDER_ID = "sender-awanime"
        private const val RECEIVER_ID = "receiver-0"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()
    private val reqIdGen = AtomicInteger(1)

    @Volatile
    private var socket: SSLSocket? = null
    @Volatile
    private var outStream: DataOutputStream? = null
    @Volatile
    private var transportId: String? = null
    @Volatile
    private var mediaSessionId: Long? = null
    @Volatile
    private var receiverVolume: Float = 0.7f
    @Volatile
    private var closed = false

    private var transportReadyDeferred: CompletableDeferred<String?>? = null
    private var readerJob: Job? = null
    private var heartbeatJob: Job? = null

    private fun createLanCastSslSocket(host: String, port: Int): SSLSocket {
        if (!LanNetworkUtils.isPrivateLanIpv4(host)) {
            throw IOException("Indirizzo Cast non valido (richiesta rete locale privata): $host")
        }
        // Cast devices on LAN port 8009 present self-signed hardware certificates; scoped strictly
        // to this private RFC1918 LAN socket without ever modifying global SSLContext.
        val lanCastTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslCtx = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(lanCastTrustManager), SecureRandom())
        }
        val sock = sslCtx.socketFactory.createSocket() as SSLSocket
        sock.connect(InetSocketAddress(host, port), 6_000)
        sock.soTimeout = 30_000
        sock.startHandshake()
        return sock
    }

    private suspend fun ensureConnected(): String = withContext(Dispatchers.IO) {
        val existingTransport = transportId
        if (socket?.isConnected == true && socket?.isClosed == false && !existingTransport.isNullOrBlank()) {
            return@withContext existingTransport
        }

        val sock = createLanCastSslSocket(device.host, device.port)
        socket = sock
        outStream = DataOutputStream(sock.outputStream)
        val inStream = DataInputStream(sock.inputStream)

        readerJob?.cancel()
        readerJob = scope.launch { readLoop(inStream) }

        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && !closed) {
                delay(5_000L)
                runCatching { sendJson(RECEIVER_ID, NS_HEARTBEAT, """{"type":"PING"}""") }
                val tid = transportId
                if (!tid.isNullOrBlank()) {
                    runCatching {
                        val rid = reqIdGen.getAndIncrement()
                        sendJson(tid, NS_MEDIA, """{"type":"GET_STATUS","requestId":$rid}""")
                    }
                }
            }
        }

        sendJson(RECEIVER_ID, NS_CONNECTION, """{"type":"CONNECT"}""")

        val deferred = CompletableDeferred<String?>()
        transportReadyDeferred = deferred
        val launchReqId = reqIdGen.getAndIncrement()
        sendJson(
            RECEIVER_ID,
            NS_RECEIVER,
            """{"type":"LAUNCH","appId":"$DEFAULT_MEDIA_RECEIVER_APP_ID","requestId":$launchReqId}""",
        )

        val resolvedTid = withTimeoutOrNull(10_000L) { deferred.await() }
            ?: throw IOException("La TV non ha avviato il ricevitore Google Cast in tempo.")
        transportId = resolvedTid
        sendJson(resolvedTid, NS_CONNECTION, """{"type":"CONNECT"}""")
        resolvedTid
    }

    override suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tid = ensureConnected()
                val contentUrl: String
                val contentType: String
                val isHls: Boolean

                if (media.isOfflineFile) {
                    server.updateMedia(media)
                    contentUrl = server.mp4RelayUrl()
                    contentType = "video/mp4"
                    isHls = false
                } else if (!media.hlsUrl.isNullOrBlank()) {
                    // Direct HTTPS VixCloud HLS -> 0ms phone relay latency!
                    contentUrl = media.hlsUrl
                    contentType = "application/x-mpegURL"
                    isHls = true
                } else if (!media.mp4Url.isNullOrBlank()) {
                    contentUrl = media.mp4Url
                    contentType = "video/mp4"
                    isHls = false
                } else {
                    throw IOException("Nessuno stream compatibile disponibile per Chromecast.")
                }

                val rid = reqIdGen.getAndIncrement()
                val payload = buildJsonObject {
                    put("type", "LOAD")
                    put("requestId", rid)
                    put("autoplay", true)
                    put("currentTime", media.startPositionMs.coerceAtLeast(0L) / 1000.0)
                    put(
                        "media",
                        buildJsonObject {
                            put("contentId", contentUrl)
                            put("contentType", contentType)
                            put("streamType", "BUFFERED")
                            if (isHls) {
                                put("hlsSegmentFormat", "ts")
                            }
                            put(
                                "metadata",
                                buildJsonObject {
                                    put("metadataType", 0)
                                    put("title", media.title)
                                    put("subtitle", media.subtitle)
                                    if (!media.posterUrl.isNullOrBlank()) {
                                        put(
                                            "images",
                                            buildJsonArray {
                                                add(buildJsonObject { put("url", media.posterUrl) })
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    )
                }.toString()

                mediaSessionId = null
                onStatusUpdate(CastPlaybackState.BUFFERING, media.startPositionMs, media.durationMs, receiverVolume)
                sendJson(tid, NS_MEDIA, payload)
            }
        }

    override suspend fun play(): Result<Unit> = sendMediaCommand("PLAY")

    override suspend fun pause(): Result<Unit> = sendMediaCommand("PAUSE")

    override suspend fun seekTo(positionMs: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tid = transportId ?: throw IOException("Sessione Cast non attiva")
            val msid = mediaSessionId ?: throw IOException("Media Cast non pronto")
            val rid = reqIdGen.getAndIncrement()
            val sec = positionMs.coerceAtLeast(0L) / 1000.0
            sendJson(tid, NS_MEDIA, """{"type":"SEEK","requestId":$rid,"mediaSessionId":$msid,"currentTime":$sec}""")
        }
    }

    override suspend fun setVolume(volume01: Float): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clamped = volume01.coerceIn(0f, 1f)
            receiverVolume = clamped
            val rid = reqIdGen.getAndIncrement()
            sendJson(RECEIVER_ID, NS_RECEIVER, """{"type":"SET_VOLUME","requestId":$rid,"volume":{"level":$clamped}}""")
        }
    }

    private suspend fun sendMediaCommand(type: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tid = transportId ?: throw IOException("Sessione Cast non attiva")
            val msid = mediaSessionId ?: throw IOException("Media Cast non pronto")
            val rid = reqIdGen.getAndIncrement()
            sendJson(tid, NS_MEDIA, """{"type":"$type","requestId":$rid,"mediaSessionId":$msid}""")
        }
    }

    override suspend fun stopAndClose() {
        closed = true
        withContext(Dispatchers.IO) {
            runCatching {
                val tid = transportId
                val msid = mediaSessionId
                if (!tid.isNullOrBlank() && msid != null) {
                    val rid = reqIdGen.getAndIncrement()
                    sendJson(tid, NS_MEDIA, """{"type":"STOP","requestId":$rid,"mediaSessionId":$msid}""")
                }
                if (!tid.isNullOrBlank()) {
                    sendJson(tid, NS_CONNECTION, """{"type":"CLOSE"}""")
                }
                sendJson(RECEIVER_ID, NS_CONNECTION, """{"type":"CLOSE"}""")
            }
            heartbeatJob?.cancel()
            readerJob?.cancel()
            runCatching { socket?.close() }
            socket = null
            outStream = null
            transportId = null
            mediaSessionId = null
        }
        scope.cancel()
    }

    private fun sendJson(destId: String, namespace: String, payloadJson: String) {
        val wire = CastV2MessageCodec.encode(
            CastV2Message(
                sourceId = SENDER_ID,
                destinationId = destId,
                namespace = namespace,
                payloadUtf8 = payloadJson,
            )
        )
        synchronized(writeLock) {
            val out = outStream ?: throw IOException("Socket Cast chiuso")
            out.writeInt(wire.size)
            out.write(wire)
            out.flush()
        }
    }

    private fun readLoop(input: DataInputStream) {
        var consecutiveTimeouts = 0
        try {
            while (!closed) {
                val len = try {
                    input.readInt().also { consecutiveTimeouts = 0 }
                } catch (_: java.net.SocketTimeoutException) {
                    consecutiveTimeouts++
                    if (consecutiveTimeouts >= 2) break
                    continue
                }
                if (len <= 0 || len > 512 * 1024) break
                val buf = ByteArray(len)
                input.readFully(buf)
                val msg = CastV2MessageCodec.decode(buf) ?: continue
                handleIncoming(msg)
            }
        } catch (_: Exception) {
            if (!closed) {
                onDisconnected("Connessione con ${device.name} interrotta.")
            }
        }
    }

    private fun handleIncoming(msg: CastV2Message) {
        val obj = runCatching { json.parseToJsonElement(msg.payloadUtf8).jsonObject }.getOrNull() ?: return
        val type = obj["type"]?.jsonPrimitive?.content.orEmpty()
        when (msg.namespace) {
            NS_HEARTBEAT -> {
                if (type == "PING") {
                    runCatching { sendJson(msg.sourceId, NS_HEARTBEAT, """{"type":"PONG"}""") }
                }
            }
            NS_RECEIVER -> {
                if (type == "RECEIVER_STATUS") {
                    val status = obj["status"] as? JsonObject ?: return
                    val vol = (status["volume"] as? JsonObject)?.get("level")?.jsonPrimitive?.doubleOrNull?.toFloat()
                    if (vol != null) receiverVolume = vol.coerceIn(0f, 1f)
                    val apps = status["applications"] as? JsonArray ?: return
                    val receiverApp = apps
                        .mapNotNull { it as? JsonObject }
                        .firstOrNull { it["appId"]?.jsonPrimitive?.content == DEFAULT_MEDIA_RECEIVER_APP_ID }
                        ?: apps.firstOrNull() as? JsonObject
                    val tid = receiverApp?.get("transportId")?.jsonPrimitive?.content
                    if (!tid.isNullOrBlank()) {
                        transportId = tid
                        transportReadyDeferred?.complete(tid)
                    }
                }
            }
            NS_MEDIA -> {
                if (type == "MEDIA_STATUS") {
                    val statuses = obj["status"] as? JsonArray ?: return
                    val st = statuses.firstOrNull() as? JsonObject ?: return
                    st["mediaSessionId"]?.jsonPrimitive?.longOrNull?.let { mediaSessionId = it }
                    val playerStateStr = st["playerState"]?.jsonPrimitive?.content.orEmpty()
                    val idleReason = st["idleReason"]?.jsonPrimitive?.content.orEmpty()
                    val curSec = st["currentTime"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val durSec = (st["media"] as? JsonObject)?.get("duration")?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val mapped = when (playerStateStr) {
                        "PLAYING" -> CastPlaybackState.PLAYING
                        "PAUSED" -> CastPlaybackState.PAUSED
                        "BUFFERING" -> CastPlaybackState.BUFFERING
                        "IDLE" -> if (idleReason == "FINISHED") CastPlaybackState.ENDED else CastPlaybackState.PAUSED
                        else -> CastPlaybackState.BUFFERING
                    }
                    onStatusUpdate(
                        mapped,
                        (curSec * 1000.0).toLong().coerceAtLeast(0L),
                        (durSec * 1000.0).toLong().coerceAtLeast(0L),
                        receiverVolume,
                    )
                } else if (type == "LOAD_FAILED" || type == "INVALID_REQUEST") {
                    val reason = obj["detailedErrorCode"]?.jsonPrimitive?.intOrNull?.let { "codice $it" } ?: type
                    onDisconnected("La TV non riesce a riprodurre lo stream ($reason).")
                }
            }
            NS_CONNECTION -> {
                if (type == "CLOSE" && msg.sourceId == transportId) {
                    transportId = null
                    mediaSessionId = null
                    if (!closed) onDisconnected("Sessione Cast terminata dalla TV.")
                }
            }
        }
    }
}
