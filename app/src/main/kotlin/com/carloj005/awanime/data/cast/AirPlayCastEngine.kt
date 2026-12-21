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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

internal data class AirPlayWireMessage(
    val firstLine: String,
    val statusCode: Int,
    val method: String?,
    val path: String?,
    val protocol: String,
    val headers: Map<String, String>,
    val body: ByteArray,
)

/**
 * Persistent TCP connection supporting both plaintext HTTP/RTSP and HAP ChaCha20-Poly1305
 * framed encryption (AirPlay 2 Control & Event channels).
 */
internal class AirPlayWireConnection(
    private val socket: Socket,
) {
    private val rawInput = BufferedInputStream(socket.getInputStream())
    private val rawOutput: OutputStream = socket.getOutputStream()

    @Volatile
    private var cipher: HapFrameCipher? = null

    private var rxBuf = ByteArray(0)

    val localIp: String
        get() = socket.localAddress?.hostAddress
            ?.takeIf { LanNetworkUtils.isPrivateLanIpv4(it) }
            ?: LanNetworkUtils.findLocalLanIpv4Address()
            ?: "127.0.0.1"

    val isClosed: Boolean get() = socket.isClosed || !socket.isConnected

    fun setSoTimeout(timeoutMs: Int) {
        socket.soTimeout = timeoutMs
    }

    fun enableEncryption(outKey: ByteArray, inKey: ByteArray) {
        cipher = HapFrameCipher(outKey = outKey, inKey = inKey)
    }

    fun sendRequest(
        method: String,
        uri: String,
        protocol: String = "HTTP/1.1",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0),
    ): AirPlayWireMessage {
        writeRaw(formatRequestBytes(method, uri, protocol, headers, body))
        return readMessage()
    }

    fun sendResponse(
        protocol: String,
        statusCode: Int,
        reason: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0),
    ) {
        val sb = StringBuilder(256)
        sb.append("$protocol $statusCode $reason\r\n")
        for ((k, v) in headers) {
            sb.append("${sanitizeHeader(k)}: ${sanitizeHeader(v)}\r\n")
        }
        if (headers.keys.none { it.equals("Content-Length", ignoreCase = true) }) {
            sb.append("Content-Length: ${body.size}\r\n")
        }
        sb.append("\r\n")
        val headBytes = sb.toString().toByteArray(StandardCharsets.ISO_8859_1)
        val full = if (body.isEmpty()) headBytes else headBytes + body
        writeRaw(full)
    }

    fun writeRaw(bytes: ByteArray) {
        val activeCipher = cipher
        if (activeCipher != null) {
            activeCipher.writeEncrypted(rawOutput, bytes)
        } else {
            rawOutput.write(bytes)
            rawOutput.flush()
        }
    }

    fun readMessage(): AirPlayWireMessage {
        var headerEndIdx = indexOfCrLfCrLf(rxBuf)
        while (headerEndIdx < 0) {
            if (rxBuf.size > 65_536) {
                throw IOException("Header AirPlay troppo grande")
            }
            appendMoreBytes()
            headerEndIdx = indexOfCrLfCrLf(rxBuf)
        }

        val headerText = String(rxBuf, 0, headerEndIdx, StandardCharsets.ISO_8859_1)
        rxBuf = rxBuf.copyOfRange(headerEndIdx + 4, rxBuf.size)

        val lines = headerText.split("\r\n")
        val firstLine = lines.firstOrNull()?.trim().orEmpty()
        if (firstLine.isEmpty()) throw IOException("Messaggio AirPlay vuoto")

        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val sep = line.indexOf(':')
            if (sep > 0) {
                headers[line.substring(0, sep).trim().lowercase(Locale.ROOT)] =
                    line.substring(sep + 1).trim()
            }
        }

        val transferEnc = headers["transfer-encoding"].orEmpty().lowercase(Locale.ROOT)
        val contentLen = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 4 * 1024 * 1024) ?: 0
        val body = when {
            "chunked" in transferEnc -> readChunkedBody()
            contentLen > 0 -> readExactFromBuffer(contentLen)
            else -> ByteArray(0)
        }

        val parts = firstLine.split(' ')
        val isResponse = parts.firstOrNull()?.contains('/') == true && (parts.getOrNull(1)?.toIntOrNull() != null)
        return if (isResponse) {
            AirPlayWireMessage(
                firstLine = firstLine,
                statusCode = parts[1].toInt(),
                method = null,
                path = null,
                protocol = parts[0],
                headers = headers,
                body = body,
            )
        } else {
            AirPlayWireMessage(
                firstLine = firstLine,
                statusCode = 0,
                method = parts.getOrNull(0),
                path = parts.getOrNull(1),
                protocol = parts.getOrNull(2) ?: "HTTP/1.1",
                headers = headers,
                body = body,
            )
        }
    }

    fun close() {
        runCatching { socket.close() }
    }

    private fun readExactFromBuffer(count: Int): ByteArray {
        while (rxBuf.size < count) {
            appendMoreBytes()
        }
        val out = rxBuf.copyOfRange(0, count)
        rxBuf = rxBuf.copyOfRange(count, rxBuf.size)
        return out
    }

    private fun readChunkedBody(): ByteArray {
        val baos = ByteArrayOutputStream()
        while (baos.size() < 4 * 1024 * 1024) {
            val sizeLine = readCrLfLineFromBuffer().trim()
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize <= 0) {
                readCrLfLineFromBuffer() // trailing CRLF
                break
            }
            baos.write(readExactFromBuffer(chunkSize))
            readCrLfLineFromBuffer() // chunk terminator CRLF
        }
        return baos.toByteArray()
    }

    private fun readCrLfLineFromBuffer(): String {
        while (true) {
            for (i in 0 until rxBuf.size - 1) {
                if (rxBuf[i] == '\r'.code.toByte() && rxBuf[i + 1] == '\n'.code.toByte()) {
                    val line = String(rxBuf, 0, i, StandardCharsets.ISO_8859_1)
                    rxBuf = rxBuf.copyOfRange(i + 2, rxBuf.size)
                    return line
                }
            }
            appendMoreBytes()
        }
    }

    private fun appendMoreBytes() {
        val activeCipher = cipher
        val chunk = if (activeCipher != null) {
            activeCipher.readNextFrame(rawInput)
        } else {
            val tmp = ByteArray(8192)
            val n = rawInput.read(tmp)
            if (n < 0) throw EOFException("Connessione AirPlay chiusa dalla TV")
            tmp.copyOf(n)
        }
        if (chunk.isEmpty()) return
        val merged = ByteArray(rxBuf.size + chunk.size)
        System.arraycopy(rxBuf, 0, merged, 0, rxBuf.size)
        System.arraycopy(chunk, 0, merged, rxBuf.size, chunk.size)
        rxBuf = merged
    }

    companion object {
        fun connect(host: String, port: Int, timeoutMs: Int = 8_000): AirPlayWireConnection {
            if (!LanNetworkUtils.isPrivateLanIpv4(host)) {
                throw IOException("Host AirPlay LAN non valido: $host")
            }
            if (port !in 1..65535) {
                throw IOException("Porta AirPlay non valida: $port")
            }
            val sock = Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            sock.soTimeout = timeoutMs
            return AirPlayWireConnection(sock)
        }

        internal fun formatRequestBytes(
            method: String,
            uri: String,
            protocol: String,
            headers: Map<String, String>,
            body: ByteArray,
        ): ByteArray {
            val sb = StringBuilder(256)
            sb.append("$method $uri $protocol\r\n")
            for ((k, v) in headers) {
                sb.append("${sanitizeHeader(k)}: ${sanitizeHeader(v)}\r\n")
            }
            if (body.isNotEmpty() && headers.keys.none { it.equals("Content-Length", ignoreCase = true) }) {
                sb.append("Content-Length: ${body.size}\r\n")
            }
            sb.append("\r\n")
            val head = sb.toString().toByteArray(StandardCharsets.ISO_8859_1)
            return if (body.isEmpty()) head else head + body
        }

        private fun sanitizeHeader(raw: String): String =
            raw.replace("\r", "").replace("\n", "")

        private fun indexOfCrLfCrLf(buf: ByteArray): Int {
            for (i in 0..buf.size - 4) {
                if (buf[i] == '\r'.code.toByte() &&
                    buf[i + 1] == '\n'.code.toByte() &&
                    buf[i + 2] == '\r'.code.toByte() &&
                    buf[i + 3] == '\n'.code.toByte()
                ) {
                    return i
                }
            }
            return -1
        }
    }
}

/**
 * Pure-Kotlin AirPlay 2 + AirPlay 1 transport for Apple TV (tvOS 13–18+) & AirPlay Smart TVs.
 *
 * Supports all three Apple TV AirPlay 2 authentication modes automatically:
 * 1) Saved credentials -> silent `/pair-verify` (X25519 + Ed25519, `X-Apple-HKP: 3`) with 0 PIN prompts.
 * 2) Open Apple TV -> HAP Transient Pairing (M1–M4, `X-Apple-HKP: 4`, `Flags=0x10`, PIN `3939`).
 * 3) Code/PIN Apple TV -> Full HAP Pair-Setup (M1–M6, `X-Apple-HKP: 3`, no `Flags=0x10`) with
 *    interactive 4-digit PIN dialog -> persists Ed25519 credentials -> runs `/pair-verify`.
 *
 * After encryption is enabled (HKDF-SHA512 + ChaCha20-Poly1305 1024-byte HAP framing):
 * RTSP/1.0 SETUP (bplist00) -> encrypted EventChannel -> periodic /feedback -> RECORD ->
 * binary plist POST /play + POST /rate?value=1.000000 + live GET /playback-info polling.
 */
internal class AirPlayCastTransport(
    override val device: CastDevice,
    private val credentialStore: AirPlayCredentialStore? = null,
    private val onStatusUpdate: (CastPlaybackState, Long, Long, Float?) -> Unit,
    private val onDisconnected: (String?) -> Unit,
) : ActiveCastTransport {

    private data class PendingFullHapPairing(
        val conn: AirPlayWireConnection,
        val serverSalt: ByteArray,
        val serverPublicKey: ByteArray,
        val clientPrivateKey: ByteArray,
        val clientPublicKey: ByteArray,
        val clientId: ByteArray,
    )

    companion object {
        private const val BIT_UNIFIED_MEDIA_CONTROL = 1L shl 38
        private const val BIT_COREUTILS_PAIRING = 1L shl 48
        private const val BIT_AIRPLAY_VIDEO_V2 = 1L shl 49

        private const val FLAG_PIN_REQUIRED = 0x08
        private const val FLAG_PASSWORD_REQUIRED = 0x80
        private const val FLAG_LEGACY_PAIRING = 0x200

        private const val CONTROL_SALT = "Control-Salt"
        private const val CONTROL_WRITE_INFO = "Control-Write-Encryption-Key"
        private const val CONTROL_READ_INFO = "Control-Read-Encryption-Key"

        private const val EVENTS_SALT = "Events-Salt"
        private const val EVENTS_WRITE_INFO = "Events-Write-Encryption-Key"
        private const val EVENTS_READ_INFO = "Events-Read-Encryption-Key"

        private const val PAIR_UA = "AirPlay/320.20"
        private const val RTSP_UA = "AirPlay/550.10"
        private const val LEGACY_UA = "MediaControl/1.0"
        private const val BPLIST_CT = "application/x-apple-binary-plist"

        internal fun parseFeatureBits(features: String?): Long {
            val raw = features?.trim().orEmpty()
            if (raw.isEmpty()) return 0L
            val parts = raw.split(',').map { it.trim().removePrefix("0x").removePrefix("0X") }
            return when (parts.size) {
                1 -> parts[0].toLongOrNull(16) ?: 0L
                2 -> {
                    val lower = parts[0].toLongOrNull(16) ?: return 0L
                    val upper = parts[1].toLongOrNull(16) ?: return lower
                    (upper shl 32) or (lower and 0xFFFF_FFFFL)
                }
                else -> 0L
            }
        }

        internal fun isAirPlay2FeatureBits(featureBits: Long): Boolean {
            return (featureBits and BIT_UNIFIED_MEDIA_CONTROL) != 0L ||
                (featureBits and BIT_COREUTILS_PAIRING) != 0L ||
                (featureBits and BIT_AIRPLAY_VIDEO_V2) != 0L
        }

        internal fun parseScrubResponse(body: String): Pair<Long, Long>? {
            var durationSec: Double? = null
            var positionSec: Double? = null
            for (line in body.lines()) {
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("duration:", ignoreCase = true) ->
                        durationSec = trimmed.substringAfter(':').trim().toDoubleOrNull()
                    trimmed.startsWith("position:", ignoreCase = true) ->
                        positionSec = trimmed.substringAfter(':').trim().toDoubleOrNull()
                }
            }
            if (durationSec == null && positionSec == null) return null
            val posMs = ((positionSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            val durMs = ((durationSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            return posMs to durMs
        }

        internal fun parsePlaybackInfoRate(xml: String): Double? {
            val regex = Regex("""<key>\s*rate\s*</key>\s*<(?:real|integer)>([0-9.+-]+)</(?:real|integer)>""", RegexOption.IGNORE_CASE)
            return regex.find(xml)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        }

        internal fun parseXmlNumberKey(xml: String, key: String): Double? {
            val escaped = Regex.escape(key)
            val regex = Regex("""<key>\s*$escaped\s*</key>\s*<(?:real|integer)>([0-9.+-]+)</(?:real|integer)>""", RegexOption.IGNORE_CASE)
            return regex.find(xml)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioMutex = Mutex()
    private val cseqCounter = AtomicInteger(0)

    private val playSessionId = UUID.randomUUID().toString().lowercase(Locale.ROOT)
    private val playUuid = UUID.randomUUID().toString()
    private val setupSessionUuid = UUID.randomUUID().toString().uppercase(Locale.ROOT)
    private val rtspSessionId = (SecureRandom().nextInt() and 0x7FFF_FFFF).coerceAtLeast(10_000)
    private val dacpId = "%016X".format(Locale.US, SecureRandom().nextLong())
    private val activeRemote = (SecureRandom().nextInt() and 0x7FFF_FFFF).coerceAtLeast(1000)
    private val clientMac = generateLocalClientMac()

    @Volatile
    private var controlConn: AirPlayWireConnection? = null
    @Volatile
    private var eventConn: AirPlayWireConnection? = null
    @Volatile
    private var timingSocket: DatagramSocket? = null
    @Volatile
    private var isAirPlay2Session = false
    @Volatile
    private var closed = false
    @Volatile
    private var lastKnownDurationMs = 0L
    @Volatile
    private var usedDirectUrlForCurrentLoad = false
    @Volatile
    private var currentMedia: CastMediaRequest? = null
    @Volatile
    private var currentServer: LocalCastMediaServer? = null
    @Volatile
    private var pendingFullPairing: PendingFullHapPairing? = null

    private var eventJob: Job? = null
    private var feedbackJob: Job? = null
    private var pollJob: Job? = null

    override suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                currentMedia = media
                currentServer = server
                lastKnownDurationMs = media.durationMs

                if (device.airplayAcl == 1) {
                    throw IOException(
                        "${device.name} consente l'accesso AirPlay solo ai membri della Casa HomeKit. " +
                            "Su Apple TV apri Impostazioni → AirPlay e HomeKit → Consenti accesso → " +
                            "Tutti sulla stessa rete, poi riprova."
                    )
                }

                // If we already have an established live session, just send the new /play URL
                if (controlConn != null && controlConn?.isClosed == false) {
                    if (isAirPlay2Session) {
                        sendAirPlay2Play(media, server)
                    } else {
                        sendAirPlay1Play(media, server)
                    }
                    return@runCatching
                }

                val useV2 = detectAirPlay2()
                if (useV2) {
                    connectAirPlay2(media = media, server = server)
                } else {
                    connectAirPlay1(media = media, server = server)
                }
            }
        }

    /**
     * Completes an active Full HAP Pair-Setup (M3–M6) with the 4-digit code shown on Apple TV,
     * saves the long-term Ed25519 credentials for future PIN-less connects, then verifies and plays.
     */
    suspend fun completePinPairingAndPlay(
        pinOrPassword: String,
        media: CastMediaRequest,
        server: LocalCastMediaServer,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val isPwd = isPasswordModeHint()
            val trimmed = pinOrPassword.trim()
            if (trimmed.isEmpty()) {
                throw AirPlayPinRequiredException(
                    isPassword = isPwd,
                    message = "Inserisci il codice mostrato sulla tua ${device.name}.",
                )
            }
            val cleanPin = if (!isPwd && trimmed.all { it.isDigit() } && trimmed.length <= 4) {
                trimmed.padStart(4, '0')
            } else {
                trimmed
            }

            currentMedia = media
            currentServer = server
            lastKnownDurationMs = media.durationMs

            val existing = pendingFullPairing
            pendingFullPairing = null

            val pairSession = if (existing != null && !existing.conn.isClosed) {
                existing
            } else {
                existing?.conn?.close()
                // Socket expired while user typed -> pop up a fresh code and ask user to re-enter
                openFullHapPairSetupM1M2(existingConn = null)
                throw AirPlayPinRequiredException(
                    isPassword = isPwd,
                    message = "Il codice precedente è scaduto. Inserisci il nuovo codice a 4 cifre mostrato su ${device.name}.",
                )
            }

            val conn = pairSession.conn
            val srp = HapSrp6aClient(
                username = "Pair-Setup",
                pin = cleanPin,
                privateKeyBytes = pairSession.clientPrivateKey,
            )
            val proofBundle = srp.computeProof(
                serverPublicBytes = pairSession.serverPublicKey,
                saltBytes = pairSession.serverSalt,
            )

            // M3: SRP client public key + proof (X-Apple-HKP: 3)
            val m3Body = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_SEQ_NO to byteArrayOf(0x03),
                    HapTlv8.TAG_PUBLIC_KEY to proofBundle.clientPublicKey,
                    HapTlv8.TAG_PROOF to proofBundle.clientProof,
                )
            )
            val m4Resp = try {
                conn.setSoTimeout(12_000)
                conn.sendRequest(
                    method = "POST",
                    uri = "/pair-setup",
                    protocol = "HTTP/1.1",
                    headers = pairHeaders(hkpVersion = 3),
                    body = m3Body,
                )
            } catch (ex: Exception) {
                conn.close()
                throw IOException("Errore verifica codice su ${device.name}: ${ex.message}", ex)
            }

            val m4Tlv = if (m4Resp.body.isNotEmpty()) HapTlv8.decode(m4Resp.body) else emptyMap()
            val m4Err = m4Tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)
            if (m4Resp.statusCode in listOf(401, 403, 470) ||
                m4Err == HapTlv8.ERROR_AUTHENTICATION ||
                m4Err == HapTlv8.ERROR_UNKNOWN
            ) {
                conn.close()
                delay(150L)
                runCatching { openFullHapPairSetupM1M2(existingConn = null) }
                val retryPrompt = if (isPwd) {
                    "Password AirPlay errata. Riprova su ${device.name}."
                } else {
                    "Codice errato. Controlla il nuovo codice a 4 cifre su ${device.name} e riprova."
                }
                throw AirPlayPinRequiredException(isPassword = isPwd, message = retryPrompt)
            }
            if (m4Err != null || m4Resp.statusCode !in 200..299) {
                conn.close()
                throw IOException("Pairing AirPlay 2 M4 fallito (HTTP ${m4Resp.statusCode}, HAP ${m4Err ?: 0}).")
            }

            // M5: Exchange signed Ed25519 long-term identity encrypted under Pair-Setup-Encrypt key
            val srpKey = proofBundle.sessionKey
            val iosDeviceX = HkdfSha512.derive32(
                salt = "Pair-Setup-Controller-Sign-Salt",
                info = "Pair-Setup-Controller-Sign-Info",
                ikm = srpKey,
            )
            val pairEncryptKey = HkdfSha512.derive32(
                salt = "Pair-Setup-Encrypt-Salt",
                info = "Pair-Setup-Encrypt-Info",
                ikm = srpKey,
            )
            val deviceInfo = iosDeviceX + pairSession.clientId + pairSession.clientPublicKey
            val deviceSignature = Ed25519.sign(pairSession.clientPrivateKey, deviceInfo)

            val innerM5 = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_IDENTIFIER to pairSession.clientId,
                    HapTlv8.TAG_PUBLIC_KEY to pairSession.clientPublicKey,
                    HapTlv8.TAG_SIGNATURE to deviceSignature,
                    HapTlv8.TAG_NAME to HapTlv8.encodeOpackNameDict("AW Anime"),
                )
            )
            val encryptedM5 = ChaCha20Poly1305.encrypt(
                key = pairEncryptKey,
                nonce = HapTlv8.padHapNonce8("PS-Msg05"),
                plaintext = innerM5,
            )
            val m5Body = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_SEQ_NO to byteArrayOf(0x05),
                    HapTlv8.TAG_ENCRYPTED_DATA to encryptedM5,
                )
            )
            val m6Resp = try {
                conn.sendRequest(
                    method = "POST",
                    uri = "/pair-setup",
                    protocol = "HTTP/1.1",
                    headers = pairHeaders(hkpVersion = 3),
                    body = m5Body,
                )
            } catch (ex: Exception) {
                conn.close()
                throw IOException("Errore completamento pairing M5 su ${device.name}: ${ex.message}", ex)
            }
            conn.close()

            val m6Tlv = if (m6Resp.body.isNotEmpty()) HapTlv8.decode(m6Resp.body) else emptyMap()
            val m6Err = m6Tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)
            if (m6Resp.statusCode !in 200..299 || m6Err != null) {
                throw IOException("Pairing AirPlay 2 M6 rifiutato (HTTP ${m6Resp.statusCode}, HAP ${m6Err ?: 0}).")
            }
            val encryptedM6 = m6Tlv[HapTlv8.TAG_ENCRYPTED_DATA]
                ?: throw IOException("Risposta AirPlay 2 M6 priva di dati cifrati.")

            val decryptedM6 = ChaCha20Poly1305.decrypt(
                key = pairEncryptKey,
                nonce = HapTlv8.padHapNonce8("PS-Msg06"),
                ciphertextAndTag = encryptedM6,
            )
            val m6Inner = HapTlv8.decode(decryptedM6)
            val atvId = m6Inner[HapTlv8.TAG_IDENTIFIER]
                ?: throw IOException("Risposta AirPlay 2 M6 priva di Identifier.")
            val atvPubKey = m6Inner[HapTlv8.TAG_PUBLIC_KEY]
                ?: throw IOException("Risposta AirPlay 2 M6 priva di PublicKey.")

            val savedCreds = AirPlayPairedCredentials(
                deviceId = device.id,
                atvPublicKey = atvPubKey,
                clientPrivateKey = pairSession.clientPrivateKey,
                atvId = atvId,
                clientId = pairSession.clientId,
            )
            credentialStore?.save(savedCreds)

            // Immediately connect via /pair-verify using our newly paired credentials!
            val verified = tryConnectViaPairVerify(savedCreds, media, server)
            if (!verified) {
                throw IOException("Abbinamento salvato, ma verifica sessione su ${device.name} non riuscita. Riprova.")
            }
        }
    }

    private fun isPasswordModeHint(): Boolean {
        val flagPwd = device.requiresAuthHint || (device.airplayFlags and FLAG_PASSWORD_REQUIRED) != 0
        val flagPin = (device.airplayFlags and FLAG_PIN_REQUIRED) != 0
        return flagPwd && !flagPin
    }

    private fun detectAirPlay2(): Boolean {
        val txtBits = parseFeatureBits(device.airplayFeatures)
        if (txtBits != 0L) {
            return isAirPlay2FeatureBits(txtBits)
        }
        return runCatching {
            val probe = AirPlayWireConnection.connect(device.host, device.port, timeoutMs = 4_000)
            try {
                val resp = probe.sendRequest(
                    method = "GET",
                    uri = "/info",
                    protocol = "HTTP/1.1",
                    headers = mapOf(
                        "User-Agent" to RTSP_UA,
                        "Connection" to "close",
                    ),
                )
                if (resp.statusCode in 200..299 && BinaryPlistCodec.isBinaryPlist(resp.body)) {
                    val dict = BinaryPlistCodec.decodeDict(resp.body)
                    val rawFeat = (dict["features"] as? Number)?.toLong() ?: 0L
                    if (rawFeat != 0L) return@runCatching isAirPlay2FeatureBits(rawFeat)
                }
                device.model.contains("AppleTV", ignoreCase = true) ||
                    device.name.contains("Apple TV", ignoreCase = true)
            } finally {
                probe.close()
            }
        }.getOrElse {
            device.model.contains("AppleTV", ignoreCase = true) ||
                device.name.contains("Apple TV", ignoreCase = true)
        }
    }

    private suspend fun connectAirPlay2(media: CastMediaRequest, server: LocalCastMediaServer) {
        // Path A: Try saved Ed25519 credentials via silent /pair-verify first!
        val existingCreds = credentialStore?.get(device.id)
        if (existingCreds != null) {
            val verifiedOk = runCatching { tryConnectViaPairVerify(existingCreds, media, server) }.getOrDefault(false)
            if (verifiedOk) return
            // Saved pairing rejected (e.g., user reset pairings on Apple TV) -> clear and re-pair
            credentialStore.remove(device.id)
        }

        // Path C directly if mDNS already advertises PIN/Legacy pairing mandatory
        val requiresExplicitPairing = (device.airplayFlags and (FLAG_PIN_REQUIRED or FLAG_LEGACY_PAIRING)) != 0
        if (requiresExplicitPairing) {
            triggerFullHapPinDialog(existingConn = null)
            return
        }

        // Path B: Try HAP Transient Pairing (X-Apple-HKP: 4, Flags=0x10, PIN 3939)
        val conn = AirPlayWireConnection.connect(device.host, device.port, timeoutMs = 8_000)
        conn.setSoTimeout(10_000)
        try {
            runCatching {
                conn.sendRequest(
                    method = "POST",
                    uri = "/pair-pin-start",
                    protocol = "HTTP/1.1",
                    headers = pairHeaders(hkpVersion = 4),
                )
            }

            val m1Transient = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_METHOD to byteArrayOf(0x00),
                    HapTlv8.TAG_SEQ_NO to byteArrayOf(0x01),
                    HapTlv8.TAG_FLAGS to byteArrayOf(HapTlv8.FLAG_TRANSIENT_PAIRING.toByte()),
                )
            )
            val m2Resp = conn.sendRequest(
                method = "POST",
                uri = "/pair-setup",
                protocol = "HTTP/1.1",
                headers = pairHeaders(hkpVersion = 4),
                body = m1Transient,
            )
            val m2Tlv = if (m2Resp.body.isNotEmpty()) HapTlv8.decode(m2Resp.body) else emptyMap()
            val m2Err = m2Tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)

            if (m2Resp.statusCode in listOf(401, 403, 470) || m2Err != null) {
                // Apple TV requires full HAP pairing (and likely already displayed the 4-digit PIN
                // after /pair-pin-start!) -> switch seamlessly to Full HAP M1-M2 (X-Apple-HKP: 3, no Flags=0x10)!
                triggerFullHapPinDialog(existingConn = conn)
                return
            }

            val salt = m2Tlv[HapTlv8.TAG_SALT]
            val serverPub = m2Tlv[HapTlv8.TAG_PUBLIC_KEY]
            if (m2Resp.statusCode !in 200..299 || salt == null || serverPub == null) {
                conn.close()
                throw IOException("AirPlay 2 pair-setup M2 non valido (HTTP ${m2Resp.statusCode}).")
            }

            val srp = HapSrp6aClient(username = "Pair-Setup", pin = "3939")
            val proofBundle = srp.computeProof(serverPublicBytes = serverPub, saltBytes = salt)
            val m3Body = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_SEQ_NO to byteArrayOf(0x03),
                    HapTlv8.TAG_PUBLIC_KEY to proofBundle.clientPublicKey,
                    HapTlv8.TAG_PROOF to proofBundle.clientProof,
                )
            )
            val m4Resp = conn.sendRequest(
                method = "POST",
                uri = "/pair-setup",
                protocol = "HTTP/1.1",
                headers = pairHeaders(hkpVersion = 4),
                body = m3Body,
            )
            val m4Tlv = if (m4Resp.body.isNotEmpty()) HapTlv8.decode(m4Resp.body) else emptyMap()
            val m4Err = m4Tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)

            if (m4Resp.statusCode in listOf(401, 403, 470) ||
                m4Err == HapTlv8.ERROR_AUTHENTICATION ||
                m4Err == HapTlv8.ERROR_UNKNOWN
            ) {
                conn.close()
                delay(150L)
                triggerFullHapPinDialog(existingConn = null)
                return
            }
            if (m4Err != null || m4Resp.statusCode !in 200..299) {
                conn.close()
                throw IOException("AirPlay 2 transient pairing M4 rifiutato (HTTP ${m4Resp.statusCode}, HAP ${m4Err ?: 0}).")
            }

            setupAirPlay2SessionAndPlay(conn = conn, sharedKey = proofBundle.sessionKey, media = media, server = server)
        } catch (ex: AirPlayPinRequiredException) {
            throw ex
        } catch (ex: Exception) {
            conn.close()
            throw ex
        }
    }

    private suspend fun triggerFullHapPinDialog(existingConn: AirPlayWireConnection?) {
        openFullHapPairSetupM1M2(existingConn)
        val isPwd = isPasswordModeHint()
        val prompt = if (isPwd) {
            "${device.name} richiede la password AirPlay. Inseriscila per abbinare AW Anime."
        } else {
            "Inserisci il codice AirPlay a 4 cifre mostrato sullo schermo di ${device.name}. Ti verrà chiesto solo questa volta!"
        }
        throw AirPlayPinRequiredException(isPassword = isPwd, message = prompt)
    }

    /**
     * Starts Full HAP Pair-Setup M1–M2 (`X-Apple-HKP: 3`, NO `Flags=0x10`).
     * Reuses an already-open socket after a 470 transient rejection when possible so the 4-digit PIN
     * already shown on Apple TV remains valid without flickering; otherwise opens a fresh connection.
     */
    private suspend fun openFullHapPairSetupM1M2(existingConn: AirPlayWireConnection?) {
        pendingFullPairing?.conn?.close()
        pendingFullPairing = null

        val clientPriv = Ed25519.generateSeed()
        val clientPub = Ed25519.publicKeyFromSeed(clientPriv)
        val clientId = UUID.randomUUID().toString().toByteArray(StandardCharsets.UTF_8)

        val m1Full = HapTlv8.encode(
            linkedMapOf(
                HapTlv8.TAG_METHOD to byteArrayOf(0x00),
                HapTlv8.TAG_SEQ_NO to byteArrayOf(0x01),
            )
        )

        // Attempt 1: If we already sent /pair-pin-start on existingConn, try M1 (no Flags) directly on it
        // so the exact 4-digit PIN already visible on Apple TV stays valid!
        if (existingConn != null && !existingConn.isClosed) {
            val reused = runCatching {
                existingConn.setSoTimeout(90_000)
                val resp = existingConn.sendRequest(
                    method = "POST",
                    uri = "/pair-setup",
                    protocol = "HTTP/1.1",
                    headers = pairHeaders(hkpVersion = 3),
                    body = m1Full,
                )
                val tlv = if (resp.body.isNotEmpty()) HapTlv8.decode(resp.body) else emptyMap()
                val err = tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)
                val salt = tlv[HapTlv8.TAG_SALT]
                val pub = tlv[HapTlv8.TAG_PUBLIC_KEY]
                if (resp.statusCode in 200..299 && err == null && salt != null && pub != null) {
                    PendingFullHapPairing(
                        conn = existingConn,
                        serverSalt = salt,
                        serverPublicKey = pub,
                        clientPrivateKey = clientPriv,
                        clientPublicKey = clientPub,
                        clientId = clientId,
                    )
                } else {
                    null
                }
            }.getOrNull()
            if (reused != null) {
                pendingFullPairing = reused
                return
            }
            existingConn.close()
            delay(150L)
        }

        // Attempt 2: Fresh TCP connection with /pair-pin-start + M1 (X-Apple-HKP: 3, no Flags)
        val freshConn = AirPlayWireConnection.connect(device.host, device.port, timeoutMs = 8_000)
        freshConn.setSoTimeout(90_000)
        try {
            runCatching {
                freshConn.sendRequest(
                    method = "POST",
                    uri = "/pair-pin-start",
                    protocol = "HTTP/1.1",
                    headers = pairHeaders(hkpVersion = 3),
                )
            }
            val resp = freshConn.sendRequest(
                method = "POST",
                uri = "/pair-setup",
                protocol = "HTTP/1.1",
                headers = pairHeaders(hkpVersion = 3),
                body = m1Full,
            )
            val tlv = if (resp.body.isNotEmpty()) HapTlv8.decode(resp.body) else emptyMap()
            val err = tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)
            if (resp.statusCode !in 200..299 || err != null) {
                throw IOException(
                    "${device.name} non consente il pairing AirPlay 2 (HTTP ${resp.statusCode}, HAP ${err ?: 0}). " +
                        "Su Apple TV verifica Impostazioni → AirPlay e HomeKit → Consenti accesso: Tutti sulla stessa rete."
                )
            }
            val salt = tlv[HapTlv8.TAG_SALT]
                ?: throw IOException("Risposta AirPlay 2 M2 priva di Salt.")
            val pub = tlv[HapTlv8.TAG_PUBLIC_KEY]
                ?: throw IOException("Risposta AirPlay 2 M2 priva di PublicKey.")

            pendingFullPairing = PendingFullHapPairing(
                conn = freshConn,
                serverSalt = salt,
                serverPublicKey = pub,
                clientPrivateKey = clientPriv,
                clientPublicKey = clientPub,
                clientId = clientId,
            )
        } catch (ex: Exception) {
            freshConn.close()
            throw ex
        }
    }

    /**
     * Performs HAP `/pair-verify` (M1–M4) using persisted Ed25519 credentials and ephemeral X25519 ECDH,
     * then transitions straight into the encrypted RTSP AirPlay 2 session without any PIN prompt.
     */
    private suspend fun tryConnectViaPairVerify(
        creds: AirPlayPairedCredentials,
        media: CastMediaRequest,
        server: LocalCastMediaServer,
    ): Boolean {
        val conn = AirPlayWireConnection.connect(device.host, device.port, timeoutMs = 8_000)
        conn.setSoTimeout(10_000)
        try {
            val verifyPriv = X25519.generatePrivateKey()
            val verifyPub = X25519.publicFromPrivate(verifyPriv)

            val m1Body = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_SEQ_NO to byteArrayOf(0x01),
                    HapTlv8.TAG_PUBLIC_KEY to verifyPub,
                )
            )
            val m2Resp = conn.sendRequest(
                method = "POST",
                uri = "/pair-verify",
                protocol = "HTTP/1.1",
                headers = pairHeaders(hkpVersion = 3),
                body = m1Body,
            )
            val m2Tlv = if (m2Resp.body.isNotEmpty()) HapTlv8.decode(m2Resp.body) else emptyMap()
            val m2Err = m2Tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)
            if (m2Resp.statusCode !in 200..299 || m2Err != null) {
                conn.close()
                return false
            }

            val serverSessionPub = m2Tlv[HapTlv8.TAG_PUBLIC_KEY] ?: run { conn.close(); return false }
            val encryptedM2 = m2Tlv[HapTlv8.TAG_ENCRYPTED_DATA] ?: run { conn.close(); return false }

            val sharedSecret = X25519.scalarMult(verifyPriv, serverSessionPub)
            val verifySessionKey = HkdfSha512.derive32(
                salt = "Pair-Verify-Encrypt-Salt",
                info = "Pair-Verify-Encrypt-Info",
                ikm = sharedSecret,
            )
            val decryptedM2 = ChaCha20Poly1305.decrypt(
                key = verifySessionKey,
                nonce = HapTlv8.padHapNonce8("PV-Msg02"),
                ciphertextAndTag = encryptedM2,
            )
            val m2Inner = HapTlv8.decode(decryptedM2)
            val atvIdentifier = m2Inner[HapTlv8.TAG_IDENTIFIER] ?: run { conn.close(); return false }
            val atvSignature = m2Inner[HapTlv8.TAG_SIGNATURE] ?: run { conn.close(); return false }

            if (!atvIdentifier.contentEquals(creds.atvId)) {
                conn.close()
                return false
            }
            val verifyInfo = serverSessionPub + atvIdentifier + verifyPub
            if (!Ed25519.verify(creds.atvPublicKey, verifyInfo, atvSignature)) {
                conn.close()
                return false
            }

            // M3: Sign client challenge and send encrypted TLV
            val clientInfo = verifyPub + creds.clientId + serverSessionPub
            val clientSig = Ed25519.sign(creds.clientPrivateKey, clientInfo)
            val innerM3 = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_IDENTIFIER to creds.clientId,
                    HapTlv8.TAG_SIGNATURE to clientSig,
                )
            )
            val encryptedM3 = ChaCha20Poly1305.encrypt(
                key = verifySessionKey,
                nonce = HapTlv8.padHapNonce8("PV-Msg03"),
                plaintext = innerM3,
            )
            val m3Body = HapTlv8.encode(
                linkedMapOf(
                    HapTlv8.TAG_SEQ_NO to byteArrayOf(0x03),
                    HapTlv8.TAG_ENCRYPTED_DATA to encryptedM3,
                )
            )
            val m4Resp = conn.sendRequest(
                method = "POST",
                uri = "/pair-verify",
                protocol = "HTTP/1.1",
                headers = pairHeaders(hkpVersion = 3),
                body = m3Body,
            )
            val m4Tlv = if (m4Resp.body.isNotEmpty()) HapTlv8.decode(m4Resp.body) else emptyMap()
            val m4Err = m4Tlv[HapTlv8.TAG_ERROR]?.firstOrNull()?.toInt()?.and(0xFF)
            if (m4Resp.statusCode !in 200..299 || m4Err != null) {
                conn.close()
                return false
            }

            setupAirPlay2SessionAndPlay(conn = conn, sharedKey = sharedSecret, media = media, server = server)
            return true
        } catch (ex: Exception) {
            conn.close()
            if (isAirPlay2Session) throw ex
            return false
        }
    }

    private suspend fun setupAirPlay2SessionAndPlay(
        conn: AirPlayWireConnection,
        sharedKey: ByteArray,
        media: CastMediaRequest,
        server: LocalCastMediaServer,
    ) {
        val ctrlOutKey = HkdfSha512.derive32(CONTROL_SALT, CONTROL_WRITE_INFO, sharedKey)
        val ctrlInKey = HkdfSha512.derive32(CONTROL_SALT, CONTROL_READ_INFO, sharedKey)

        conn.setSoTimeout(15_000)
        conn.enableEncryption(outKey = ctrlOutKey, inKey = ctrlInKey)
        controlConn = conn
        isAirPlay2Session = true

        // Bind local UDP timing port for RTSP SETUP
        val udpTiming = DatagramSocket(0)
        timingSocket = udpTiming
        val timingPort = udpTiming.localPort

        // RTSP SETUP (bplist00)
        val setupPayload = linkedMapOf<String, Any>(
            "deviceID" to clientMac,
            "sessionUUID" to setupSessionUuid,
            "timingPort" to timingPort,
            "timingProtocol" to "NTP",
            "isMultiSelectAirPlay" to true,
            "groupContainsGroupLeader" to false,
            "macAddress" to clientMac,
            "model" to "iPhone14,3",
            "name" to "AW Anime",
            "osBuildVersion" to "20F66",
            "osName" to "iPhone OS",
            "osVersion" to "16.5",
            "senderSupportsRelay" to false,
            "sourceVersion" to "690.7.1",
            "statsCollectionEnabled" to false,
        )
        val setupResp = ioMutex.withLock {
            sendRtspLocked(
                conn = conn,
                method = "SETUP",
                uri = rtspUri(conn.localIp),
                bplistBody = setupPayload,
            )
        }
        if (setupResp.statusCode !in 200..299) {
            throw IOException("AirPlay 2 SETUP fallito (HTTP ${setupResp.statusCode}).")
        }

        val setupDict = if (BinaryPlistCodec.isBinaryPlist(setupResp.body)) {
            BinaryPlistCodec.decodeDict(setupResp.body)
        } else {
            emptyMap()
        }
        val eventPort = (setupDict["eventPort"] as? Number)?.toInt() ?: 0

        // Open encrypted AirPlay 2 EventChannel (client encrypts with Read info, decrypts with Write info)
        if (eventPort in 1..65535) {
            val evtOutKey = HkdfSha512.derive32(EVENTS_SALT, EVENTS_READ_INFO, sharedKey)
            val evtInKey = HkdfSha512.derive32(EVENTS_SALT, EVENTS_WRITE_INFO, sharedKey)
            var connectedEvent: AirPlayWireConnection? = null
            for (attempt in 0 until 5) {
                try {
                    val ec = AirPlayWireConnection.connect(device.host, eventPort, timeoutMs = 4_000)
                    ec.setSoTimeout(0)
                    ec.enableEncryption(outKey = evtOutKey, inKey = evtInKey)
                    connectedEvent = ec
                    break
                } catch (_: Exception) {
                    if (attempt < 4) delay(300L)
                }
            }
            if (connectedEvent != null) {
                eventConn = connectedEvent
                startEventChannelLoop(connectedEvent)
            }
        }

        startFeedbackLoop()

        // RTSP RECORD (best-effort)
        runCatching {
            ioMutex.withLock {
                sendRtspLocked(conn = conn, method = "RECORD", uri = rtspUri(conn.localIp))
            }
        }

        sendAirPlay2Play(media = media, server = server)
    }

    private suspend fun sendAirPlay2Play(
        media: CastMediaRequest,
        server: LocalCastMediaServer,
        forceRelay: Boolean = false,
    ) {
        val conn = controlConn ?: throw IOException("Connessione AirPlay 2 non attiva.")
        val (targetUrl, isDirect) = resolveStreamUrl(media, server, forceRelay)
        usedDirectUrlForCurrentLoad = isDirect

        val startSeconds = (media.startPositionMs.coerceAtLeast(0L) / 1000.0)
        val playDict = linkedMapOf<String, Any>(
            "Content-Location" to targetUrl,
            "Start-Position-Seconds" to startSeconds,
            "uuid" to playUuid,
            "streamType" to 1,
            "mediaType" to "file",
            "mightSupportStorePastisKeyRequests" to true,
            "playbackRestrictions" to 0,
            "referenceRestrictions" to 3,
            "volume" to 1.0,
            "rate" to 1.0,
            "SenderMACAddress" to clientMac,
            "model" to "iPhone14,3",
            "clientBundleID" to "com.carloj005.awanime",
            "clientProcName" to "AWA",
            "osBuildVersion" to "20G1116",
        )
        val playBytes = BinaryPlistCodec.encode(playDict)

        var lastStatus = 0
        for (attempt in 0 until 3) {
            val resp = ioMutex.withLock {
                conn.sendRequest(
                    method = "POST",
                    uri = "/play",
                    protocol = "HTTP/1.1",
                    headers = linkedMapOf(
                        "User-Agent" to RTSP_UA,
                        "Content-Type" to BPLIST_CT,
                        "X-Apple-ProtocolVersion" to "1",
                        "X-Apple-Session-ID" to playSessionId,
                        "X-Apple-Stream-ID" to "1",
                    ),
                    body = playBytes,
                )
            }
            lastStatus = resp.statusCode
            if (resp.statusCode in 200..299) {
                break
            }
            if (resp.statusCode == 500 && attempt < 2) {
                delay(700L)
                continue
            }
            throw IOException("AirPlay 2 /play ha risposto con HTTP ${resp.statusCode}.")
        }
        if (lastStatus !in 200..299) {
            throw IOException("AirPlay 2 /play fallito (HTTP $lastStatus).")
        }

        // Essential AirPlay 2 follow-up commands: without /rate?value=1.000000 tvOS stays paused!
        ioMutex.withLock {
            runCatching {
                sendRtspLocked(
                    conn = conn,
                    method = "PUT",
                    uri = "/setProperty?isInterestedInDateRange",
                    bplistBody = mapOf("value" to true),
                )
            }
            runCatching {
                sendRtspLocked(
                    conn = conn,
                    method = "PUT",
                    uri = "/setProperty?actionAtItemEnd",
                    bplistBody = mapOf("value" to 0),
                )
            }
            runCatching {
                sendRtspLocked(
                    conn = conn,
                    method = "POST",
                    uri = "/rate?value=1.000000",
                )
            }
        }

        onStatusUpdate(CastPlaybackState.BUFFERING, media.startPositionMs, media.durationMs, null)
        startPolling(isV2 = true)
    }

    private suspend fun connectAirPlay1(media: CastMediaRequest, server: LocalCastMediaServer) {
        val conn = AirPlayWireConnection.connect(device.host, device.port, timeoutMs = 8_000)
        conn.setSoTimeout(15_000)
        controlConn = conn
        isAirPlay2Session = false

        runCatching {
            val rev = AirPlayWireConnection.connect(device.host, device.port, timeoutMs = 4_000)
            rev.setSoTimeout(0)
            val revResp = rev.sendRequest(
                method = "POST",
                uri = "/reverse",
                protocol = "HTTP/1.1",
                headers = linkedMapOf(
                    "User-Agent" to LEGACY_UA,
                    "Upgrade" to "PTTH/1.0",
                    "Connection" to "Upgrade",
                    "X-Apple-Purpose" to "event",
                    "X-Apple-Session-ID" to playSessionId,
                ),
            )
            if (revResp.statusCode == 101 || revResp.statusCode in 200..299) {
                eventConn = rev
                startEventChannelLoop(rev)
            } else {
                rev.close()
            }
        }

        sendAirPlay1Play(media, server)
    }

    private suspend fun sendAirPlay1Play(
        media: CastMediaRequest,
        server: LocalCastMediaServer,
        forceRelay: Boolean = false,
    ) {
        val conn = controlConn ?: throw IOException("Connessione AirPlay 1 non attiva.")
        val (targetUrl, isDirect) = resolveStreamUrl(media, server, forceRelay)
        usedDirectUrlForCurrentLoad = isDirect

        val startFraction = if (media.durationMs > 0L && media.startPositionMs > 0L) {
            (media.startPositionMs.toDouble() / media.durationMs.toDouble()).coerceIn(0.0, 0.98)
        } else {
            0.0
        }

        val bplistBody = BinaryPlistCodec.encode(
            linkedMapOf(
                "Content-Location" to targetUrl,
                "Start-Position" to startFraction,
                "X-Apple-Session-ID" to playSessionId,
            )
        )

        var resp = ioMutex.withLock {
            conn.sendRequest(
                method = "POST",
                uri = "/play",
                protocol = "HTTP/1.1",
                headers = linkedMapOf(
                    "User-Agent" to LEGACY_UA,
                    "Connection" to "keep-alive",
                    "Content-Type" to BPLIST_CT,
                    "X-Apple-Session-ID" to playSessionId,
                ),
                body = bplistBody,
            )
        }

        if (resp.statusCode == 400 || resp.statusCode == 415) {
            val textBody = buildString {
                append("Content-Location: $targetUrl\n")
                append(String.format(Locale.US, "Start-Position: %.6f\n", startFraction))
            }.toByteArray(StandardCharsets.UTF_8)
            resp = ioMutex.withLock {
                conn.sendRequest(
                    method = "POST",
                    uri = "/play",
                    protocol = "HTTP/1.1",
                    headers = linkedMapOf(
                        "User-Agent" to LEGACY_UA,
                        "Connection" to "keep-alive",
                        "Content-Type" to "text/parameters",
                        "X-Apple-Session-ID" to playSessionId,
                    ),
                    body = textBody,
                )
            }
        }

        when (resp.statusCode) {
            in 200..299 -> {
                onStatusUpdate(CastPlaybackState.BUFFERING, media.startPositionMs, media.durationMs, null)
                if (media.startPositionMs >= 3_000L && media.durationMs <= 0L) {
                    scope.launch {
                        delay(1_500L)
                        if (!closed) seekTo(media.startPositionMs)
                    }
                }
                startPolling(isV2 = false)
            }
            401, 403, 470 -> {
                conn.close()
                controlConn = null
                connectAirPlay2(media = media, server = server)
            }
            else -> throw IOException("AirPlay ha risposto con HTTP ${resp.statusCode}.")
        }
    }

    private fun resolveStreamUrl(
        media: CastMediaRequest,
        server: LocalCastMediaServer,
        forceRelay: Boolean,
    ): Pair<String, Boolean> {
        if (media.isOfflineFile) {
            server.ensureStarted()
            server.updateMedia(media)
            return server.mp4RelayUrl() to false
        }
        val hls = media.hlsUrl?.takeIf { it.isNotBlank() }
        if (hls != null) {
            if (!forceRelay && server.isDirectUrlAccessibleWithoutReferer(hls)) {
                return hls to true
            }
            server.ensureStarted()
            server.updateMedia(media)
            return server.hlsRelayUrl() to false
        }
        val mp4 = media.mp4Url?.takeIf { it.isNotBlank() }
        if (mp4 != null) {
            if (!forceRelay && server.isDirectUrlAccessibleWithoutReferer(mp4)) {
                return mp4 to true
            }
            server.ensureStarted()
            server.updateMedia(media)
            return server.mp4RelayUrl() to false
        }
        throw IOException("Nessuno stream disponibile per AirPlay.")
    }

    override suspend fun play(): Result<Unit> = sendRate(1)

    override suspend fun pause(): Result<Unit> = sendRate(0)

    private suspend fun sendRate(rate: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = controlConn ?: throw IOException("AirPlay non connesso.")
            val resp = ioMutex.withLock {
                if (isAirPlay2Session) {
                    sendRtspLocked(conn, method = "POST", uri = "/rate?value=$rate.000000")
                } else {
                    conn.sendRequest(
                        method = "POST",
                        uri = "/rate?value=$rate.000000",
                        protocol = "HTTP/1.1",
                        headers = linkedMapOf(
                            "User-Agent" to LEGACY_UA,
                            "Connection" to "keep-alive",
                            "X-Apple-Session-ID" to playSessionId,
                        ),
                    )
                }
            }
            if (resp.statusCode !in 200..299) {
                throw IOException("AirPlay rate HTTP ${resp.statusCode}")
            }
            Unit
        }
    }

    override suspend fun seekTo(positionMs: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = controlConn ?: throw IOException("AirPlay non connesso.")
            val sec = String.format(Locale.US, "%.3f", positionMs.coerceAtLeast(0L) / 1000.0)
            val resp = ioMutex.withLock {
                if (isAirPlay2Session) {
                    conn.sendRequest(
                        method = "POST",
                        uri = "/scrub?position=$sec",
                        protocol = "HTTP/1.1",
                        headers = linkedMapOf(
                            "User-Agent" to RTSP_UA,
                            "X-Apple-Session-ID" to playSessionId,
                            "X-Apple-ProtocolVersion" to "1",
                        ),
                    )
                } else {
                    conn.sendRequest(
                        method = "POST",
                        uri = "/scrub?position=$sec",
                        protocol = "HTTP/1.1",
                        headers = linkedMapOf(
                            "User-Agent" to LEGACY_UA,
                            "Connection" to "keep-alive",
                            "X-Apple-Session-ID" to playSessionId,
                        ),
                    )
                }
            }
            if (resp.statusCode !in 200..299) {
                throw IOException("AirPlay scrub HTTP ${resp.statusCode}")
            }
            Unit
        }
    }

    override suspend fun setVolume(volume01: Float): Result<Unit> = Result.success(Unit)

    override suspend fun stopAndClose() {
        closed = true
        pollJob?.cancel()
        feedbackJob?.cancel()
        eventJob?.cancel()
        pendingFullPairing?.conn?.close()
        pendingFullPairing = null

        withContext(Dispatchers.IO) {
            val conn = controlConn
            controlConn = null
            if (conn != null && !conn.isClosed) {
                runCatching {
                    ioMutex.withLock {
                        conn.setSoTimeout(2_000)
                        conn.sendRequest(
                            method = "POST",
                            uri = "/stop",
                            protocol = "HTTP/1.1",
                            headers = linkedMapOf(
                                "User-Agent" to if (isAirPlay2Session) RTSP_UA else LEGACY_UA,
                                "X-Apple-Session-ID" to playSessionId,
                            ),
                        )
                        if (isAirPlay2Session) {
                            runCatching {
                                sendRtspLocked(
                                    conn = conn,
                                    method = "TEARDOWN",
                                    uri = rtspUri(conn.localIp),
                                )
                            }
                        }
                    }
                }
                conn.close()
            }
            eventConn?.close()
            eventConn = null
            runCatching { timingSocket?.close() }
            timingSocket = null
        }
        scope.cancel()
    }

    private fun startEventChannelLoop(evtConn: AirPlayWireConnection) {
        eventJob?.cancel()
        eventJob = scope.launch {
            while (isActive && !closed && !evtConn.isClosed) {
                try {
                    val req = evtConn.readMessage()
                    val replyHeaders = LinkedHashMap<String, String>()
                    replyHeaders["Content-Length"] = "0"
                    replyHeaders["Audio-Latency"] = "0"
                    req.headers["server"]?.let { replyHeaders["Server"] = it }
                    req.headers["cseq"]?.let { replyHeaders["CSeq"] = it }
                    evtConn.sendResponse(
                        protocol = req.protocol,
                        statusCode = 200,
                        reason = "OK",
                        headers = replyHeaders,
                    )
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    private fun startFeedbackLoop() {
        feedbackJob?.cancel()
        feedbackJob = scope.launch {
            while (isActive && !closed) {
                delay(2_200L)
                val conn = controlConn ?: break
                if (conn.isClosed) break
                runCatching {
                    ioMutex.withLock {
                        sendRtspLocked(conn = conn, method = "POST", uri = "/feedback")
                    }
                }
            }
        }
    }

    private fun startPolling(isV2: Boolean) {
        pollJob?.cancel()
        pollJob = scope.launch {
            var consecutiveErrors = 0
            var didRelayFallback = false
            var sawDuration = false
            var noDurationPolls = 0

            while (isActive && !closed) {
                delay(1_400L)
                val conn = controlConn ?: break
                if (conn.isClosed) {
                    if (!closed) onDisconnected("Connessione AirPlay con ${device.name} chiusa.")
                    break
                }
                try {
                    val infoResp = ioMutex.withLock {
                        conn.sendRequest(
                            method = "GET",
                            uri = "/playback-info",
                            protocol = "HTTP/1.1",
                            headers = linkedMapOf(
                                "User-Agent" to if (isV2) RTSP_UA else LEGACY_UA,
                                "Connection" to "keep-alive",
                                "X-Apple-Session-ID" to playSessionId,
                            ),
                        )
                    }

                    if (infoResp.statusCode in 200..299 && infoResp.body.isNotEmpty()) {
                        consecutiveErrors = 0
                        val info = parsePlaybackInfo(infoResp.body)

                        // If Apple TV AVPlayer reports an error on direct CDN URL, hot-fallback once to LAN relay
                        if (info.hasError && usedDirectUrlForCurrentLoad && !didRelayFallback) {
                            val m = currentMedia
                            val srv = currentServer
                            if (m != null && srv != null) {
                                didRelayFallback = true
                                runCatching {
                                    if (isV2) sendAirPlay2Play(m, srv, forceRelay = true)
                                    else sendAirPlay1Play(m, srv, forceRelay = true)
                                }
                                continue
                            }
                        }

                        if (info.hasError && !closed) {
                            onDisconnected("Apple TV non riesce ad aprire lo stream (${info.errorDetail ?: "errore AVPlayer"}). Prova Browser Smart TV.")
                            break
                        }

                        val durMs = info.durationMs.takeIf { it > 0L } ?: lastKnownDurationMs
                        if (durMs > 0L) {
                            lastKnownDurationMs = durMs
                            sawDuration = true
                            noDurationPolls = 0
                        } else {
                            noDurationPolls++
                        }

                        val posMs = info.positionMs
                        val state = when {
                            info.rate != null && info.rate > 0.1 -> CastPlaybackState.PLAYING
                            durMs > 0L && posMs >= durMs - 4_000L && (info.rate ?: 0.0) <= 0.1 -> CastPlaybackState.ENDED
                            sawDuration && info.rate != null && info.rate <= 0.1 -> CastPlaybackState.PAUSED
                            else -> CastPlaybackState.BUFFERING
                        }
                        onStatusUpdate(state, posMs, durMs, null)

                        if (sawDuration && info.durationMs <= 0L && noDurationPolls >= 6) {
                            onStatusUpdate(CastPlaybackState.ENDED, lastKnownDurationMs, lastKnownDurationMs, null)
                        }
                    } else if (!isV2) {
                        val scrubResp = ioMutex.withLock {
                            conn.sendRequest(
                                method = "GET",
                                uri = "/scrub",
                                protocol = "HTTP/1.1",
                                headers = linkedMapOf(
                                    "User-Agent" to LEGACY_UA,
                                    "Connection" to "keep-alive",
                                    "X-Apple-Session-ID" to playSessionId,
                                ),
                            )
                        }
                        if (scrubResp.statusCode in 200..299) {
                            consecutiveErrors = 0
                            val parsed = parseScrubResponse(scrubResp.body.toString(StandardCharsets.UTF_8))
                            val posMs = parsed?.first ?: 0L
                            val durMs = parsed?.second?.takeIf { it > 0L } ?: lastKnownDurationMs
                            if (durMs > 0L) lastKnownDurationMs = durMs
                            onStatusUpdate(
                                if (posMs > 0L) CastPlaybackState.PLAYING else CastPlaybackState.BUFFERING,
                                posMs,
                                durMs,
                                null,
                            )
                        } else {
                            consecutiveErrors++
                        }
                    } else {
                        consecutiveErrors++
                    }
                } catch (_: Exception) {
                    consecutiveErrors++
                }
                if (consecutiveErrors >= 5 && !closed) {
                    onDisconnected("Connessione AirPlay con ${device.name} persa.")
                    break
                }
            }
        }
    }

    private data class PlaybackInfoSnapshot(
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val rate: Double? = null,
        val hasError: Boolean = false,
        val errorDetail: String? = null,
    )

    private fun parsePlaybackInfo(body: ByteArray): PlaybackInfoSnapshot {
        if (BinaryPlistCodec.isBinaryPlist(body)) {
            val dict = runCatching { BinaryPlistCodec.decodeDict(body) }.getOrDefault(emptyMap())
            val posSec = (dict["position"] as? Number)?.toDouble() ?: 0.0
            val durSec = (dict["duration"] as? Number)?.toDouble() ?: 0.0
            val rate = (dict["rate"] as? Number)?.toDouble()
            val errObj = dict["error"] as? Map<*, *>
            val errDetail = errObj?.let { "${it["domain"] ?: ""} ${it["code"] ?: ""}".trim() }?.ifBlank { null }
            return PlaybackInfoSnapshot(
                positionMs = (posSec * 1000.0).toLong().coerceAtLeast(0L),
                durationMs = (durSec * 1000.0).toLong().coerceAtLeast(0L),
                rate = rate,
                hasError = errObj != null,
                errorDetail = errDetail,
            )
        }
        val xml = body.toString(StandardCharsets.UTF_8)
        val posSec = parseXmlNumberKey(xml, "position") ?: 0.0
        val durSec = parseXmlNumberKey(xml, "duration") ?: 0.0
        val rate = parsePlaybackInfoRate(xml)
        return PlaybackInfoSnapshot(
            positionMs = (posSec * 1000.0).toLong().coerceAtLeast(0L),
            durationMs = (durSec * 1000.0).toLong().coerceAtLeast(0L),
            rate = rate,
        )
    }

    private fun sendRtspLocked(
        conn: AirPlayWireConnection,
        method: String,
        uri: String,
        bplistBody: Map<String, Any>? = null,
    ): AirPlayWireMessage {
        val cseq = cseqCounter.getAndIncrement()
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = RTSP_UA
        headers["CSeq"] = cseq.toString()
        headers["DACP-ID"] = dacpId
        headers["Active-Remote"] = activeRemote.toString()
        headers["Client-Instance"] = dacpId
        val bodyBytes = if (bplistBody != null) {
            headers["Content-Type"] = BPLIST_CT
            BinaryPlistCodec.encode(bplistBody)
        } else {
            ByteArray(0)
        }
        return conn.sendRequest(
            method = method,
            uri = uri,
            protocol = "RTSP/1.0",
            headers = headers,
            body = bodyBytes,
        )
    }

    private fun rtspUri(localIp: String): String = "rtsp://$localIp/$rtspSessionId"

    private fun pairHeaders(hkpVersion: Int): Map<String, String> = linkedMapOf(
        "User-Agent" to PAIR_UA,
        "Connection" to "keep-alive",
        "X-Apple-HKP" to hkpVersion.toString(),
        "Content-Type" to "application/octet-stream",
    )

    private fun generateLocalClientMac(): String {
        val bytes = ByteArray(6)
        SecureRandom().nextBytes(bytes)
        bytes[0] = ((bytes[0].toInt() and 0xFE) or 0x02).toByte()
        return bytes.joinToString(":") { "%02X".format(Locale.US, it) }
    }
}
