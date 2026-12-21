package com.carloj005.awanime.data.cast

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Locale

data class LanHttpResponse(
    val statusCode: Int,
    val headers: Map<String, String>,
    val body: String,
)

/**
 * Security-strict LAN networking helpers for local TV casting (Chromecast, DLNA, AirPlay).
 * All outbound sockets are restricted exclusively to RFC1918 private LAN IPv4 addresses,
 * preventing SSRF while keeping the app's global `cleartextTrafficPermitted="false"` intact.
 */
object LanNetworkUtils {

    private val IPV4_LITERAL_REGEX = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

    fun isPrivateLanIpv4(rawHost: String?): Boolean {
        val host = rawHost?.trim().orEmpty()
        if (!IPV4_LITERAL_REGEX.matches(host)) return false
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val b0 = octets[0]
        val b1 = octets[1]
        return when {
            b0 == 10 -> true
            b0 == 172 && b1 in 16..31 -> true
            b0 == 192 && b1 == 168 -> true
            else -> false
        }
    }

    fun isPrivateLanIpv4(addr: InetAddress?): Boolean {
        if (addr !is Inet4Address) return false
        return isPrivateLanIpv4(addr.hostAddress)
    }

    /**
     * Returns the device's active private LAN IPv4 address (preferring Wi-Fi/Ethernet interfaces).
     */
    fun findLocalLanIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            var fallback: String? = null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase(Locale.ROOT)
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") || name.startsWith("ccmni")) {
                    continue
                }
                val preferred = name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en") || name.startsWith("ap")
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && isPrivateLanIpv4(addr)) {
                        val ip = addr.hostAddress ?: continue
                        if (preferred) return@runCatching ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback
        }.getOrNull()
    }

    /**
     * Performs a raw TCP HTTP/1.1 request strictly against a validated private LAN IPv4 host.
     * Bypasses Android's cleartext-HTTP framework block for local TVs without loosening global TLS policy.
     */
    fun httpRequest(
        host: String,
        port: Int,
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0),
        timeoutMs: Int = 5_000,
    ): LanHttpResponse {
        if (!isPrivateLanIpv4(host)) {
            throw IOException("Host LAN non valido o non privato: $host")
        }
        if (port !in 1..65535) {
            throw IOException("Porta LAN non valida: $port")
        }
        val cleanPath = if (path.startsWith("/")) path else "/$path"

        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val reqHead = buildString {
                append("$method $cleanPath HTTP/1.1\r\n")
                append("Host: $host:$port\r\n")
                append("Connection: close\r\n")
                if (body.isNotEmpty() && headers.keys.none { it.equals("Content-Length", ignoreCase = true) }) {
                    append("Content-Length: ${body.size}\r\n")
                }
                for ((k, v) in headers) {
                    val safeK = k.replace("\r", "").replace("\n", "")
                    val safeV = v.replace("\r", "").replace("\n", "")
                    append("$safeK: $safeV\r\n")
                }
                append("\r\n")
            }
            out.write(reqHead.toByteArray(StandardCharsets.ISO_8859_1))
            if (body.isNotEmpty()) {
                out.write(body)
            }
            out.flush()

            return readHttpResponse(BufferedInputStream(socket.getInputStream()))
        }
    }

    fun readHttpResponse(input: BufferedInputStream): LanHttpResponse {
        val statusLine = readLineCrLf(input) ?: throw IOException("Risposta HTTP LAN vuota")
        val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLineCrLf(input) ?: break
            if (line.isEmpty()) break
            val sep = line.indexOf(':')
            if (sep > 0) {
                headers[line.substring(0, sep).trim().lowercase(Locale.ROOT)] =
                    line.substring(sep + 1).trim()
            }
        }

        val transferEnc = headers["transfer-encoding"].orEmpty().lowercase(Locale.ROOT)
        val contentLen = headers["content-length"]?.toIntOrNull()
        val bodyBytes = when {
            "chunked" in transferEnc -> readChunkedBody(input)
            contentLen != null && contentLen >= 0 -> readFixedBytes(input, contentLen.coerceAtMost(2 * 1024 * 1024))
            else -> readUntilEof(input, maxBytes = 2 * 1024 * 1024)
        }
        return LanHttpResponse(
            statusCode = statusCode,
            headers = headers,
            body = bodyBytes.toString(StandardCharsets.UTF_8),
        )
    }

    private fun readLineCrLf(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var sawAny = false
        while (true) {
            val b = input.read()
            if (b == -1) return if (sawAny) baos.toString(StandardCharsets.ISO_8859_1.name()) else null
            sawAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 16_384) break
        }
        return baos.toString(StandardCharsets.ISO_8859_1.name())
    }

    private fun readFixedBytes(input: BufferedInputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(out, read, length - read)
            if (n <= 0) break
            read += n
        }
        return if (read == length) out else out.copyOf(read)
    }

    private fun readUntilEof(input: BufferedInputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (baos.size() < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - baos.size()))
            if (n <= 0) break
            baos.write(buf, 0, n)
        }
        return baos.toByteArray()
    }

    private fun readChunkedBody(input: BufferedInputStream): ByteArray {
        val baos = ByteArrayOutputStream()
        while (baos.size() < 2 * 1024 * 1024) {
            val sizeLine = readLineCrLf(input)?.trim() ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize <= 0) break
            val chunk = readFixedBytes(input, chunkSize)
            baos.write(chunk)
            readLineCrLf(input) // trailing CRLF
        }
        return baos.toByteArray()
    }
}
