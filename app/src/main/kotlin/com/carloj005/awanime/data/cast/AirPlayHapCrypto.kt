package com.carloj005.awanime.data.cast

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin RFC 8439 ChaCha20-Poly1305 AEAD implementation.
 * Works identically across Android API 26+ (minSdk 26 lacks JCE ChaCha20-Poly1305 on API 26-27)
 * and standard JVM unit tests without external crypto dependencies.
 */
internal object ChaCha20Poly1305 {

    private val POLY1305_P = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))
    private val MOD_2_128 = BigInteger.ONE.shiftLeft(128)

    fun encrypt(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(key.size == 32) { "ChaCha20 key must be 32 bytes" }
        require(nonce.size == 12) { "ChaCha20 nonce must be 12 bytes" }

        val otk = chacha20Block(key, 0, nonce).copyOf(32)
        val ciphertext = chacha20Xor(key, 1, nonce, plaintext)
        val tag = poly1305Tag(otk, aad, ciphertext)
        return ciphertext + tag
    }

    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertextAndTag: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(key.size == 32) { "ChaCha20 key must be 32 bytes" }
        require(nonce.size == 12) { "ChaCha20 nonce must be 12 bytes" }
        if (ciphertextAndTag.size < 16) {
            throw IOException("Frame HAP cifrato troppo corto (${ciphertextAndTag.size} byte)")
        }

        val ctLen = ciphertextAndTag.size - 16
        val ciphertext = ciphertextAndTag.copyOfRange(0, ctLen)
        val receivedTag = ciphertextAndTag.copyOfRange(ctLen, ciphertextAndTag.size)

        val otk = chacha20Block(key, 0, nonce).copyOf(32)
        val expectedTag = poly1305Tag(otk, aad, ciphertext)
        if (!MessageDigest.isEqual(expectedTag, receivedTag)) {
            throw IOException("Verifica tag Poly1305 HAP fallita")
        }
        return chacha20Xor(key, 1, nonce, ciphertext)
    }

    internal fun chacha20Xor(key: ByteArray, initialCounter: Int, nonce: ByteArray, input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        var counter = initialCounter
        var offset = 0
        while (offset < input.size) {
            val keystream = chacha20Block(key, counter++, nonce)
            val chunkLen = minOf(64, input.size - offset)
            for (i in 0 until chunkLen) {
                out[offset + i] = (input[offset + i].toInt() xor keystream[i].toInt()).toByte()
            }
            offset += chunkLen
        }
        return out
    }

    internal fun chacha20Block(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574
        for (i in 0 until 8) {
            state[4 + i] = loadLe32(key, i * 4)
        }
        state[12] = counter
        state[13] = loadLe32(nonce, 0)
        state[14] = loadLe32(nonce, 4)
        state[15] = loadLe32(nonce, 8)

        val working = state.copyOf()
        repeat(10) {
            quarterRound(working, 0, 4, 8, 12)
            quarterRound(working, 1, 5, 9, 13)
            quarterRound(working, 2, 6, 10, 14)
            quarterRound(working, 3, 7, 11, 15)

            quarterRound(working, 0, 5, 10, 15)
            quarterRound(working, 1, 6, 11, 12)
            quarterRound(working, 2, 7, 8, 13)
            quarterRound(working, 3, 4, 9, 14)
        }

        val out = ByteArray(64)
        for (i in 0 until 16) {
            storeLe32(out, i * 4, working[i] + state[i])
        }
        return out
    }

    private fun quarterRound(s: IntArray, a: Int, b: Int, c: Int, d: Int) {
        s[a] += s[b]; s[d] = (s[d] xor s[a]).rotateLeft(16)
        s[c] += s[d]; s[b] = (s[b] xor s[c]).rotateLeft(12)
        s[a] += s[b]; s[d] = (s[d] xor s[a]).rotateLeft(8)
        s[c] += s[d]; s[b] = (s[b] xor s[c]).rotateLeft(7)
    }

    private fun poly1305Tag(otk: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray {
        val rBytes = otk.copyOfRange(0, 16)
        rBytes[3] = (rBytes[3].toInt() and 0x0f).toByte()
        rBytes[7] = (rBytes[7].toInt() and 0x0f).toByte()
        rBytes[11] = (rBytes[11].toInt() and 0x0f).toByte()
        rBytes[15] = (rBytes[15].toInt() and 0x0f).toByte()
        rBytes[4] = (rBytes[4].toInt() and 0xfc).toByte()
        rBytes[8] = (rBytes[8].toInt() and 0xfc).toByte()
        rBytes[12] = (rBytes[12].toInt() and 0xfc).toByte()

        val r = leBytesToUnsignedBigInt(rBytes)
        val s = leBytesToUnsignedBigInt(otk.copyOfRange(16, 32))

        val macData = ByteArrayOutputStream(aad.size + ciphertext.size + 48)
        macData.write(aad)
        val aadPad = (16 - (aad.size % 16)) % 16
        repeat(aadPad) { macData.write(0) }
        macData.write(ciphertext)
        val ctPad = (16 - (ciphertext.size % 16)) % 16
        repeat(ctPad) { macData.write(0) }
        macData.write(le64(aad.size.toLong()))
        macData.write(le64(ciphertext.size.toLong()))

        val msg = macData.toByteArray()
        var acc = BigInteger.ZERO
        var offset = 0
        while (offset < msg.size) {
            val blockLen = minOf(16, msg.size - offset)
            val block = ByteArray(blockLen + 1)
            System.arraycopy(msg, offset, block, 0, blockLen)
            block[blockLen] = 0x01
            val n = leBytesToUnsignedBigInt(block)
            acc = acc.add(n).multiply(r).mod(POLY1305_P)
            offset += blockLen
        }

        val finalVal = acc.add(s).mod(MOD_2_128)
        return unsignedBigIntToLeBytes(finalVal, 16)
    }

    private fun loadLe32(buf: ByteArray, off: Int): Int {
        return (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or
            ((buf[off + 3].toInt() and 0xFF) shl 24)
    }

    private fun storeLe32(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun le64(v: Long): ByteArray {
        val out = ByteArray(8)
        for (i in 0 until 8) {
            out[i] = ((v ushr (i * 8)) and 0xFFL).toByte()
        }
        return out
    }

    private fun leBytesToUnsignedBigInt(le: ByteArray): BigInteger {
        val be = ByteArray(le.size)
        for (i in le.indices) {
            be[i] = le[le.size - 1 - i]
        }
        return BigInteger(1, be)
    }

    private fun unsignedBigIntToLeBytes(v: BigInteger, length: Int): ByteArray {
        val out = ByteArray(length)
        val be = v.toByteArray()
        var outIdx = 0
        for (i in be.size - 1 downTo 0) {
            if (outIdx >= length) break
            out[outIdx++] = be[i]
        }
        return out
    }
}

/**
 * HAP IP Session encryption layer: 1024-byte frames with 2-byte little-endian length prefix as AAD,
 * 12-byte nonce (`0x00000000` + 8-byte little-endian monotonic counter), and 16-byte Poly1305 tag.
 */
internal class HapFrameCipher(
    private val outKey: ByteArray,
    private val inKey: ByteArray,
) {
    companion object {
        const val MAX_FRAME_BYTES = 1024
        const val AUTH_TAG_BYTES = 16
    }

    private var outCounter = 0L
    private var inCounter = 0L

    fun encrypt(plaintext: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(plaintext.size + ((plaintext.size / MAX_FRAME_BYTES) + 1) * 18)
        var offset = 0
        while (offset < plaintext.size) {
            val len = minOf(MAX_FRAME_BYTES, plaintext.size - offset)
            val chunk = plaintext.copyOfRange(offset, offset + len)
            val aad = byteArrayOf((len and 0xFF).toByte(), ((len ushr 8) and 0xFF).toByte())
            val encrypted = ChaCha20Poly1305.encrypt(outKey, buildNonce(outCounter++), chunk, aad)
            out.write(aad)
            out.write(encrypted)
            offset += len
        }
        return out.toByteArray()
    }

    fun writeEncrypted(output: OutputStream, plaintext: ByteArray) {
        val wire = encrypt(plaintext)
        output.write(wire)
        output.flush()
    }

    fun readNextFrame(input: InputStream): ByteArray {
        val aad = readExact(input, 2)
        val plainLen = (aad[0].toInt() and 0xFF) or ((aad[1].toInt() and 0xFF) shl 8)
        if (plainLen <= 0 || plainLen > MAX_FRAME_BYTES) {
            throw IOException("Lunghezza frame HAP non valida: $plainLen")
        }
        val encrypted = readExact(input, plainLen + AUTH_TAG_BYTES)
        return ChaCha20Poly1305.decrypt(inKey, buildNonce(inCounter++), encrypted, aad)
    }

    private fun buildNonce(counter: Long): ByteArray {
        val nonce = ByteArray(12)
        for (i in 0 until 8) {
            nonce[4 + i] = ((counter ushr (i * 8)) and 0xFFL).toByte()
        }
        return nonce
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = input.read(buf, read, count - read)
            if (n < 0) throw EOFException("Stream HAP chiuso inaspettatamente")
            read += n
        }
        return buf
    }
}

/**
 * RFC 5869 HKDF-SHA512 key derivation (32-byte keys for AirPlay 2 Control & Event channels).
 */
internal object HkdfSha512 {
    fun derive32(salt: String, info: String, ikm: ByteArray): ByteArray {
        val saltBytes = salt.toByteArray(StandardCharsets.UTF_8)
        val infoBytes = info.toByteArray(StandardCharsets.UTF_8)
        val prk = hmacSha512(saltBytes, ikm)
        val t1Input = ByteArray(infoBytes.size + 1)
        System.arraycopy(infoBytes, 0, t1Input, 0, infoBytes.size)
        t1Input[infoBytes.size] = 0x01
        val t1 = hmacSha512(prk, t1Input)
        return t1.copyOf(32)
    }

    private fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(key, "HmacSHA512"))
        return mac.doFinal(data)
    }
}

/**
 * HomeKit Accessory Protocol (HAP) TLV8 encoder & decoder with automatic >255-byte fragmentation.
 */
internal object HapTlv8 {
    const val TAG_METHOD = 0x00
    const val TAG_IDENTIFIER = 0x01
    const val TAG_SALT = 0x02
    const val TAG_PUBLIC_KEY = 0x03
    const val TAG_PROOF = 0x04
    const val TAG_ENCRYPTED_DATA = 0x05
    const val TAG_SEQ_NO = 0x06
    const val TAG_ERROR = 0x07
    const val TAG_BACK_OFF = 0x08
    const val TAG_SIGNATURE = 0x0A
    const val TAG_NAME = 0x11
    const val TAG_FLAGS = 0x13

    fun padHapNonce8(label8: String): ByteArray {
        val raw = label8.toByteArray(StandardCharsets.US_ASCII)
        require(raw.size == 8) { "HAP message nonce label must be 8 ASCII bytes" }
        val nonce = ByteArray(12)
        System.arraycopy(raw, 0, nonce, 4, 8)
        return nonce
    }

    /**
     * Minimal Apple OPACK encoder for single-key dict `{"name": displayName}` used in HAP Pair-Setup M5.
     */
    fun encodeOpackNameDict(displayName: String): ByteArray {
        val nameBytes = displayName.toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream(16 + nameBytes.size)
        out.write(0xE1) // dict with 1 entry
        writeOpackString(out, "name".toByteArray(StandardCharsets.UTF_8))
        writeOpackString(out, nameBytes)
        return out.toByteArray()
    }

    private fun writeOpackString(out: ByteArrayOutputStream, utf8: ByteArray) {
        val len = utf8.size
        when {
            len <= 0x20 -> out.write(0x40 + len)
            len <= 0xFF -> {
                out.write(0x61)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x62)
                out.write(len and 0xFF)
                out.write((len ushr 8) and 0xFF)
            }
        }
        out.write(utf8)
    }

    const val FLAG_TRANSIENT_PAIRING = 0x10

    const val ERROR_UNKNOWN = 0x01
    const val ERROR_AUTHENTICATION = 0x02
    const val ERROR_BACK_OFF = 0x03
    const val ERROR_MAX_PEERS = 0x04
    const val ERROR_MAX_TRIES = 0x05
    const val ERROR_UNAVAILABLE = 0x06
    const val ERROR_BUSY = 0x07

    fun encode(items: Map<Int, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream(512)
        for ((tag, value) in items) {
            if (value.isEmpty()) {
                out.write(tag and 0xFF)
                out.write(0)
                continue
            }
            var pos = 0
            while (pos < value.size) {
                val chunkLen = minOf(255, value.size - pos)
                out.write(tag and 0xFF)
                out.write(chunkLen and 0xFF)
                out.write(value, pos, chunkLen)
                pos += chunkLen
            }
        }
        return out.toByteArray()
    }

    fun decode(data: ByteArray): Map<Int, ByteArray> {
        val buffers = LinkedHashMap<Int, ByteArrayOutputStream>()
        var pos = 0
        while (pos + 2 <= data.size) {
            val tag = data[pos].toInt() and 0xFF
            val len = data[pos + 1].toInt() and 0xFF
            pos += 2
            val end = (pos + len).coerceAtMost(data.size)
            val baos = buffers.getOrPut(tag) { ByteArrayOutputStream(len) }
            if (end > pos) {
                baos.write(data, pos, end - pos)
            }
            pos = end
        }
        return buffers.mapValues { it.value.toByteArray() }
    }
}

/**
 * RFC 5054 3072-bit SHA-512 SRP-6a client compatible with Apple HAP AirPlay 2 transient & PIN pairing.
 * Matches `srptools` + Apple TV HAP parameter padding and proof formulas byte-for-byte.
 */
internal class HapSrp6aClient(
    private val username: String = "Pair-Setup",
    private val pin: String = "3939",
    privateKeyBytes: ByteArray? = null,
) {
    data class ProofBundle(
        val clientPublicKey: ByteArray,
        val clientProof: ByteArray,
        val expectedServerProof: ByteArray,
        val sessionKey: ByteArray,
    )

    companion object {
        // RFC 5054 Appendix A — 3072-bit safe prime N and generator g = 5
        private const val PRIME_3072_HEX =
            "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA6" +
                "3B139B22514A08798E3404DDEF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245" +
                "E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F2411" +
                "7C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F" +
                "83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08" +
                "CA18217C32905E462E36CE3BE39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9" +
                "DE2BCBF6955817183995497CEA956AE515D2261898FA051015728E5A8AAAC42DAD33170D" +
                "04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7DB3970F85A6E1E4C7" +
                "ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6BF12FFA06D98A0864D8760273" +
                "3EC86A64521F2B18177B200CBBE117577A615D6C770988C0BAD946E208E24FA074E5AB31" +
                "43DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF"

        internal val N = BigInteger(PRIME_3072_HEX, 16)
        internal val G = BigInteger.valueOf(5L)
        internal const val PRIME_BYTE_LEN = 384

        internal fun toUnsignedBytes(value: BigInteger): ByteArray {
            val raw = value.toByteArray()
            if (raw.size > 1 && raw[0] == 0.toByte()) {
                return raw.copyOfRange(1, raw.size)
            }
            return raw
        }

        internal fun padPrime(value: BigInteger): ByteArray {
            val raw = toUnsignedBytes(value)
            if (raw.size >= PRIME_BYTE_LEN) return raw.copyOfRange(raw.size - PRIME_BYTE_LEN, raw.size)
            val out = ByteArray(PRIME_BYTE_LEN)
            System.arraycopy(raw, 0, out, PRIME_BYTE_LEN - raw.size, raw.size)
            return out
        }

        internal fun sha512(vararg parts: ByteArray): ByteArray {
            val md = MessageDigest.getInstance("SHA-512")
            for (p in parts) md.update(p)
            return md.digest()
        }

        internal fun computeMultiplierK(): BigInteger {
            val digest = sha512(toUnsignedBytes(N), padPrime(G))
            return BigInteger(1, digest)
        }
    }

    private val a: BigInteger = run {
        val bytes = privateKeyBytes ?: ByteArray(32).also { SecureRandom().nextBytes(it) }
        val candidate = BigInteger(1, bytes)
        if (candidate == BigInteger.ZERO) BigInteger.ONE else candidate
    }

    private val clientPublicA: BigInteger = G.modPow(a, N)

    fun computeProof(serverPublicBytes: ByteArray, saltBytes: ByteArray): ProofBundle {
        val serverPublicB = BigInteger(1, serverPublicBytes)
        if (serverPublicB.mod(N) == BigInteger.ZERO) {
            throw IOException("Chiave pubblica SRP server non valida (B mod N == 0)")
        }

        val k = computeMultiplierK()
        val u = BigInteger(1, sha512(padPrime(clientPublicA), padPrime(serverPublicB)))
        if (u == BigInteger.ZERO) {
            throw IOException("Parametro SRP u == 0")
        }

        // x = H(s | H(I || ":" || P))
        val innerUserPass = sha512("$username:$pin".toByteArray(StandardCharsets.UTF_8))
        val x = BigInteger(1, sha512(saltBytes, innerUserPass))

        // v = g^x % N
        val v = G.modPow(x, N)

        // S = (B - k*v) ^ (a + u*x) % N
        val kv = k.multiply(v).mod(N)
        val base = serverPublicB.subtract(kv).mod(N)
        val exponent = a.add(u.multiply(x))
        val s = base.modPow(exponent, N)

        // K = H(S)
        val sessionKey = sha512(toUnsignedBytes(s))

        // M1 = H( (H(N) XOR H(g)) | H(I) | s | A | B | K )
        val hN = BigInteger(1, sha512(toUnsignedBytes(N)))
        val hG = BigInteger(1, sha512(toUnsignedBytes(G)))
        val hNxorG = toUnsignedBytes(hN.xor(hG))
        val hUser = toUnsignedBytes(BigInteger(1, sha512(username.toByteArray(StandardCharsets.UTF_8))))
        val pubABytes = toUnsignedBytes(clientPublicA)
        val pubBBytes = toUnsignedBytes(serverPublicB)

        val m1 = sha512(hNxorG, hUser, saltBytes, pubABytes, pubBBytes, sessionKey)
        // M2 = H(A | M1 | K)
        val m2 = sha512(pubABytes, m1, sessionKey)

        return ProofBundle(
            clientPublicKey = pubABytes,
            clientProof = m1,
            expectedServerProof = m2,
            sessionKey = sessionKey,
        )
    }
}

/**
 * Pure-Kotlin RFC 7748 X25519 Diffie-Hellman key exchange over Curve25519 (mod 2^255 - 19).
 * Works identically on Android API 26–36 and JVM unit tests with zero external dependencies.
 */
internal object X25519 {
    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val P_MINUS_2 = P.subtract(BigInteger.valueOf(2L))
    private val A24 = BigInteger.valueOf(121665)
    private val BASE_POINT = ByteArray(32).apply { this[0] = 9 }

    fun generatePrivateKey(): ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }

    fun publicFromPrivate(privateKey: ByteArray): ByteArray = scalarMult(privateKey, BASE_POINT)

    fun scalarMult(scalarBytes: ByteArray, uBytes: ByteArray): ByteArray {
        require(scalarBytes.size == 32) { "X25519 scalar must be 32 bytes" }
        require(uBytes.size == 32) { "X25519 u-coordinate must be 32 bytes" }

        val kClamped = scalarBytes.copyOf()
        kClamped[0] = (kClamped[0].toInt() and 248).toByte()
        kClamped[31] = (kClamped[31].toInt() and 127).toByte()
        kClamped[31] = (kClamped[31].toInt() or 64).toByte()

        val uClamped = uBytes.copyOf()
        uClamped[31] = (uClamped[31].toInt() and 127).toByte()

        val k = leToBigInt(kClamped)
        val x1 = leToBigInt(uClamped).mod(P)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap != 0) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)

            val sum = da.add(cb).mod(P)
            val diff = da.subtract(cb).mod(P)
            x3 = sum.multiply(sum).mod(P)
            z3 = x1.multiply(diff.multiply(diff).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }

        if (swap != 0) {
            x2 = x3
            z2 = z3
        }

        val res = x2.multiply(z2.modPow(P_MINUS_2, P)).mod(P)
        return bigIntToLe32(res)
    }

    internal fun leToBigInt(le: ByteArray): BigInteger {
        val be = ByteArray(le.size)
        for (i in le.indices) be[i] = le[le.size - 1 - i]
        return BigInteger(1, be)
    }

    internal fun bigIntToLe32(v: BigInteger): ByteArray {
        val out = ByteArray(32)
        val be = v.toByteArray()
        var idx = 0
        for (i in be.size - 1 downTo 0) {
            if (idx >= 32) break
            out[idx++] = be[i]
        }
        return out
    }
}

/**
 * Pure-Kotlin RFC 8032 Ed25519 digital signatures (keypair, sign, verify) over Twisted Edwards Curve25519.
 * Works identically on Android API 26–36 and JVM unit tests with zero external crypto dependencies.
 */
internal object Ed25519 {
    private data class ExtPoint(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger,
    )

    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
    private val D = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P))
        .mod(P)
    private val TWO_D = D.shiftLeft(1).mod(P)
    private val SQRT_M1 = BigInteger.valueOf(2L).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
    private val P_PLUS_3_DIV_8 = P.add(BigInteger.valueOf(3)).shiftRight(3)
    private val IDENTITY = ExtPoint(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    private val BASE: ExtPoint = run {
        val by = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        val bx = recoverX(by, signBit = 0) ?: error("Invalid Ed25519 base point")
        ExtPoint(bx, by, BigInteger.ONE, bx.multiply(by).mod(P))
    }

    fun generateSeed(): ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }

    fun publicKeyFromSeed(seed: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        val h = sha512(seed)
        val s = clampScalar(h.copyOfRange(0, 32))
        return encodePoint(scalarMult(BASE, s))
    }

    fun sign(seed: ByteArray, message: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        val h = sha512(seed)
        val s = clampScalar(h.copyOfRange(0, 32))
        val prefix = h.copyOfRange(32, 64)
        val pubA = encodePoint(scalarMult(BASE, s))

        val r = X25519.leToBigInt(sha512(prefix, message)).mod(L)
        val capR = encodePoint(scalarMult(BASE, r))
        val k = X25519.leToBigInt(sha512(capR, pubA, message)).mod(L)
        val capS = r.add(k.multiply(s)).mod(L)
        return capR + X25519.bigIntToLe32(capS)
    }

    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != 32 || signature.size != 64) return false
        val pointR = decodePoint(signature.copyOfRange(0, 32)) ?: return false
        val pointA = decodePoint(publicKey) ?: return false
        val capS = X25519.leToBigInt(signature.copyOfRange(32, 64))
        if (capS >= L) return false

        val k = X25519.leToBigInt(sha512(signature.copyOfRange(0, 32), publicKey, message)).mod(L)
        val lhs = encodePoint(scalarMult(BASE, capS))
        val rhs = encodePoint(pointAdd(pointR, scalarMult(pointA, k)))
        return MessageDigest.isEqual(lhs, rhs)
    }

    private fun clampScalar(bytes32: ByteArray): BigInteger {
        val c = bytes32.copyOf()
        c[0] = (c[0].toInt() and 248).toByte()
        c[31] = (c[31].toInt() and 127).toByte()
        c[31] = (c[31].toInt() or 64).toByte()
        return X25519.leToBigInt(c)
    }

    private fun pointAdd(p1: ExtPoint, p2: ExtPoint): ExtPoint {
        val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(P)
        val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(P)
        val c = TWO_D.multiply(p1.t).mod(P).multiply(p2.t).mod(P)
        val d = p1.z.multiply(p2.z).shiftLeft(1).mod(P)
        val e = b.subtract(a).mod(P)
        val f = d.subtract(c).mod(P)
        val g = d.add(c).mod(P)
        val h = b.add(a).mod(P)
        return ExtPoint(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P),
        )
    }

    private fun scalarMult(point: ExtPoint, scalar: BigInteger): ExtPoint {
        var result = IDENTITY
        var addend = point
        var k = scalar
        while (k.signum() > 0) {
            if (k.testBit(0)) {
                result = pointAdd(result, addend)
            }
            addend = pointAdd(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    private fun encodePoint(pt: ExtPoint): ByteArray {
        val zInv = pt.z.modInverse(P)
        val x = pt.x.multiply(zInv).mod(P)
        val y = pt.y.multiply(zInv).mod(P)
        val out = X25519.bigIntToLe32(y)
        if (x.testBit(0)) {
            out[31] = (out[31].toInt() or 0x80).toByte()
        }
        return out
    }

    private fun decodePoint(encoded: ByteArray): ExtPoint? {
        if (encoded.size != 32) return null
        val signBit = (encoded[31].toInt() ushr 7) and 1
        val yBytes = encoded.copyOf()
        yBytes[31] = (yBytes[31].toInt() and 0x7F).toByte()
        val y = X25519.leToBigInt(yBytes)
        if (y >= P) return null
        val x = recoverX(y, signBit) ?: return null
        return ExtPoint(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun recoverX(y: BigInteger, signBit: Int): BigInteger? {
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val x2 = u.multiply(v.modInverse(P)).mod(P)
        if (x2 == BigInteger.ZERO) {
            return if (signBit == 1) null else BigInteger.ZERO
        }
        var x = x2.modPow(P_PLUS_3_DIV_8, P)
        if (x.multiply(x).mod(P) != x2) {
            x = x.multiply(SQRT_M1).mod(P)
        }
        if (x.multiply(x).mod(P) != x2) return null
        val xParity = if (x.testBit(0)) 1 else 0
        if (xParity != signBit) {
            x = P.subtract(x)
        }
        return x
    }

    private fun sha512(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-512")
        for (p in parts) md.update(p)
        return md.digest()
    }
}
