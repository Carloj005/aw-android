package com.carloj005.awanime

import com.carloj005.awanime.data.cast.AirPlayCastTransport
import com.carloj005.awanime.data.cast.AirPlayCredentialStore
import com.carloj005.awanime.data.cast.AirPlayPairedCredentials
import com.carloj005.awanime.data.cast.AirPlayWireConnection
import com.carloj005.awanime.data.cast.BinaryPlistCodec
import com.carloj005.awanime.data.cast.ChaCha20Poly1305
import com.carloj005.awanime.data.cast.Ed25519
import com.carloj005.awanime.data.cast.HapFrameCipher
import com.carloj005.awanime.data.cast.HapSrp6aClient
import com.carloj005.awanime.data.cast.HapTlv8
import com.carloj005.awanime.data.cast.HkdfSha512
import com.carloj005.awanime.data.cast.X25519
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class AirPlayV2CryptoAndProtocolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace("\n", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun `chacha20 poly1305 matches RFC 8439 section 2_8_2 official test vector and detects tampering`() {
        val key = hexToBytes(
            "808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f"
        )
        val nonce = hexToBytes("070000004041424344454647")
        val aad = hexToBytes("50515253c0c1c2c3c4c5c6c7")
        val plaintext = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it."
            .toByteArray(StandardCharsets.US_ASCII)

        val expectedCiphertext = hexToBytes(
            "d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6" +
                "3dbea45e8ca9671282fafb69da92728b1a71de0a9e060b2905d6a5b67ecd3b36" +
                "92ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc" +
                "3ff4def08e4b7a9de576d26586cec64b6116"
        )
        val expectedTag = hexToBytes("1ae10b594f09e26a7e902ecbd0600691")

        val sealed = ChaCha20Poly1305.encrypt(key, nonce, plaintext, aad)
        assertArrayEquals(expectedCiphertext + expectedTag, sealed)

        val opened = ChaCha20Poly1305.decrypt(key, nonce, sealed, aad)
        assertArrayEquals(plaintext, opened)

        // Flip 1 bit in tag -> must fail Poly1305 authentication
        val tampered = sealed.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
        try {
            ChaCha20Poly1305.decrypt(key, nonce, tampered, aad)
            fail("Tampered Poly1305 tag should throw IOException")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun `hap frame cipher encrypts and decrypts multi-frame payloads with monotonic nonces`() {
        val k1 = ByteArray(32) { (it + 1).toByte() }
        val k2 = ByteArray(32) { (it + 65).toByte() }
        val sender = HapFrameCipher(outKey = k1, inKey = k2)
        val receiver = HapFrameCipher(outKey = k2, inKey = k1)

        val payload = ByteArray(2500) { ((it * 31) and 0xFF).toByte() }
        val wire = sender.encrypt(payload)

        // 2500 bytes splits into 3 frames: 1024 + 1024 + 452, each adding 2-byte AAD + 16-byte tag
        assertEquals(2500 + 3 * 18, wire.size)

        val input = ByteArrayInputStream(wire)
        val reconstructed = receiver.readNextFrame(input) +
            receiver.readNextFrame(input) +
            receiver.readNextFrame(input)
        assertArrayEquals(payload, reconstructed)
    }

    @Test
    fun `hap tlv8 round-trips fragmented 384-byte SRP public key and control tags`() {
        val bigKey = ByteArray(384) { ((it * 7) and 0xFF).toByte() }
        val proof = ByteArray(64) { ((it * 13) and 0xFF).toByte() }
        val encoded = HapTlv8.encode(
            linkedMapOf(
                HapTlv8.TAG_SEQ_NO to byteArrayOf(0x03),
                HapTlv8.TAG_PUBLIC_KEY to bigKey,
                HapTlv8.TAG_PROOF to proof,
            )
        )
        // 384 bytes must be split into 255 + 129 byte fragments
        assertEquals(3 + (2 + 255) + (2 + 129) + (2 + 64), encoded.size)

        val decoded = HapTlv8.decode(encoded)
        assertArrayEquals(byteArrayOf(0x03), decoded[HapTlv8.TAG_SEQ_NO])
        assertArrayEquals(bigKey, decoded[HapTlv8.TAG_PUBLIC_KEY])
        assertArrayEquals(proof, decoded[HapTlv8.TAG_PROOF])
    }

    @Test
    fun `hap srp-6a 3072-bit sha512 and hkdf-sha512 match pyatv srptools reference vectors bit-for-bit`() {
        val salt = hexToBytes("00112233445566778899aabbccddeeff")
        val clientPriv = hexToBytes("11".repeat(32))
        val serverPubB = hexToBytes(
            "311b9a6d5af2b7763e90ae80fa0f4dbeb6dfa264f4b6c6eac7e0972cb30a51a5" +
                "b0bad79dbf451930e089fcc602036fc9f4e8021681b482279251f32b7fbe93d5" +
                "99d4b60a55a1fa37060d70b52c07981aad539780eac51ff9da2730a246c7b2c3" +
                "a9f8c5018fa8ab6ff0feb25e8b4e763c51344259da817c20453eb575bad9b9ae" +
                "e0332645a7775f18d631e4231aaebc99612c44510aeb2dd512b439965d197b0d" +
                "4ab7890d5212ef37808c2f36c3b5478805f53121380f4708ebc7c07f3ac5286f" +
                "17da755027214d77653bfa0b4fd991ab516f5c1dd507a14109f1a4f999ed2b2a" +
                "f1cccb48098811fce2e2f46787dbf415baf7c300eaa6eccac3289ded3a1196ec" +
                "44b209a498d58582b6ad9ebd3c4dea5fd995699cc8af9d5b50768ce4c5ebefe6" +
                "d83bb196cb27d7df969852d88c31dea2f73d88bb6686d08bb8bb2f8afc04b02b" +
                "c45ff7a553d49615b22f7c2a6e19795f872ca5f996b346a79eeaee0d9bbcad18" +
                "c7b99ddbc18fbf60ef1ca1e72448729b77dcc5e28d4a2f593680fdcab6741e20"
        )

        val expectedA =
            "c95341372ca4d0b469f87c0ae37bda635713223b577ef5e8d64a959a54e53957" +
                "22fea50e71bbd44306055760924a64885805ae13545fcfc7e65f4e7b75c765a1" +
                "12d267f79bffb8353d96ae81cfa64ca7eb687a5dba4cf223b21e1362489ca3e0" +
                "56254b25f610c00643490ea19944f6d3d0872bdcc5fc338bebc8936f30b69592" +
                "4e117f364a4cfc3898eeaa1a4bb98957df8eb046eba3cf42558138ca616a1dc7" +
                "991426292dd258693bbd4c11816e3064e4a7c536f7255ae61735db25e3cf0349" +
                "eb8b3e9848d0aa572b0f809d8983f1b280581aba96104422fcf088b698f8d899" +
                "115a5653cc473e87f5e45552a5a126c8b7fc273bd2cd12bfb15ff3501a572b17" +
                "608f16c33f6e971081f3af1be37a0a96748f60d204e935f6a5d2a71303aea434" +
                "b45bcb9ab6b4444208d3fdf7a00c07a3ba2a09b56b578170c78ba1573ca26924" +
                "06ba8d461e43bb3d160f0024a388d7234236537e29c3604f666c69d7244eae29" +
                "a0e8b9fa5ee490890e5892973fa535707fbe8f06e90dcbb99c7b39b5eb2b45fb"
        val expectedK =
            "aaefc2612a5e2c412233babf49db84ab4e1b6830749da3a301b1de768b5cd06c" +
                "3271c049850b5e7d3e53d38792a715a95d450033ac7f5a26f222074a912eaa4b"
        val expectedM1 =
            "645bf3b3685a05ecac013dd8a840451c77f52ac3ae78d3264c377a42b4fbad78" +
                "266b1075d107dbb1f387720282489224fd50cb22a4156d6a772a26f3cd46c8a6"
        val expectedM2 =
            "0d88c9ba5c7574e84edeff28b2515381fc4c8021b86f84fedc753290c5feafb6" +
                "220f6755685ff2df598f91ef59f77ccde954b42c70fb6fc0475a2403a29d68da"
        val expectedCtrlWriteKey =
            "58720801165380c32668f20ee1eba46255225253dcacee9a29a58856411093c6"

        val srp = HapSrp6aClient(username = "Pair-Setup", pin = "3939", privateKeyBytes = clientPriv)
        val bundle = srp.computeProof(serverPublicBytes = serverPubB, saltBytes = salt)

        assertEquals(expectedA, bytesToHex(bundle.clientPublicKey))
        assertEquals(expectedK, bytesToHex(bundle.sessionKey))
        assertEquals(expectedM1, bytesToHex(bundle.clientProof))
        assertEquals(expectedM2, bytesToHex(bundle.expectedServerProof))

        val ctrlWrite = HkdfSha512.derive32("Control-Salt", "Control-Write-Encryption-Key", bundle.sessionKey)
        assertEquals(expectedCtrlWriteKey, bytesToHex(ctrlWrite))
    }

    @Test
    fun `binary plist codec decodes Python plistlib fixture and round-trips AirPlay 2 SETUP and play payloads`() {
        // Fixture produced by Python 3 plistlib.dumps(..., fmt=FMT_BINARY)
        val pyBplist = hexToBytes(
            "62706c6973743030d60102030405060708090a0b0c586475726174696f6e5965" +
                "76656e74506f72745f1013706c61796261636b427566666572456d7074795870" +
                "6f736974696f6e54726174655b7265616479546f506c61792340968200000000" +
                "0011c35108234082320000000000233ff00000000000000908151e283e474c58" +
                "6164656e770000000000000101000000000000000d0000000000000000000000" +
                "0000000078"
        )
        assertTrue(BinaryPlistCodec.isBinaryPlist(pyBplist))
        val parsed = BinaryPlistCodec.decodeDict(pyBplist)
        assertEquals(1440.5, (parsed["duration"] as Number).toDouble(), 0.0001)
        assertEquals(582.25, (parsed["position"] as Number).toDouble(), 0.0001)
        assertEquals(1.0, (parsed["rate"] as Number).toDouble(), 0.0001)
        assertEquals(true, parsed["readyToPlay"])
        assertEquals(false, parsed["playbackBufferEmpty"])
        assertEquals(50001L, (parsed["eventPort"] as Number).toLong())

        // Round-trip AirPlay 2 /play payload including Unicode title & nested objects
        val playDict = linkedMapOf<String, Any>(
            "Content-Location" to "https://vixcloud.cc/playlist/804748?token=abc&h=1",
            "Start-Position-Seconds" to 325.75,
            "streamType" to 1,
            "mightSupportStorePastisKeyRequests" to true,
            "playbackRestrictions" to 0,
            "name" to "AW Anime — Episodio 12 進撃",
            "nested" to linkedMapOf("eventPort" to 52110, "ok" to false),
            "tags" to listOf("1080p", 60, true),
        )
        val encoded = BinaryPlistCodec.encode(playDict)
        assertTrue(BinaryPlistCodec.isBinaryPlist(encoded))
        val decoded = BinaryPlistCodec.decodeDict(encoded)
        assertEquals("https://vixcloud.cc/playlist/804748?token=abc&h=1", decoded["Content-Location"])
        assertEquals(325.75, (decoded["Start-Position-Seconds"] as Number).toDouble(), 0.0001)
        assertEquals(1L, (decoded["streamType"] as Number).toLong())
        assertEquals(true, decoded["mightSupportStorePastisKeyRequests"])
        assertEquals("AW Anime — Episodio 12 進撃", decoded["name"])
        @Suppress("UNCHECKED_CAST")
        val nested = decoded["nested"] as Map<String, Any?>
        assertEquals(52110L, (nested["eventPort"] as Number).toLong())
        assertEquals(false, nested["ok"])
    }

    @Test
    fun `airplay feature bit parser distinguishes AirPlay 2 Apple TV from legacy AirPlay 1`() {
        // Real AirPlay 2 devices (Apple TV 4K tvOS 13-18 / HomePod Mini from pyatv fixtures)
        val atv4kBits = AirPlayCastTransport.parseFeatureBits("0x4A7FFFF7,0x1C340")
        assertTrue(AirPlayCastTransport.isAirPlay2FeatureBits(atv4kBits))

        val homePodAirPlay2Bits = AirPlayCastTransport.parseFeatureBits("0x4A7FCA00,0xBC354BD0")
        assertTrue(AirPlayCastTransport.isAirPlay2FeatureBits(homePodAirPlay2Bits))

        // Legacy AirPlay 1 (Apple TV 3 from pyatv fixtures: upper bits 0xE lack bits 38/48/49)
        val atv3Bits = AirPlayCastTransport.parseFeatureBits("0x5A7FFFF7,0xE")
        assertFalse(AirPlayCastTransport.isAirPlay2FeatureBits(atv3Bits))

        val legacySingleBits = AirPlayCastTransport.parseFeatureBits("0x5A7FFFF7")
        assertFalse(AirPlayCastTransport.isAirPlay2FeatureBits(legacySingleBits))

        // Empty or malformed returns 0 (triggers /info probe fallback)
        assertEquals(0L, AirPlayCastTransport.parseFeatureBits(null))
        assertEquals(0L, AirPlayCastTransport.parseFeatureBits("invalid"))
    }

    @Test
    fun `airplay wire connection transitions cleanly from plaintext pairing to HAP encrypted RTSP and bplist`() {
        val clientOutKey = HkdfSha512.derive32("Control-Salt", "Control-Write-Encryption-Key", ByteArray(64) { 0x42 })
        val clientInKey = HkdfSha512.derive32("Control-Salt", "Control-Read-Encryption-Key", ByteArray(64) { 0x42 })

        val serverSock = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val executor = Executors.newSingleThreadExecutor()
        try {
            val serverFuture = executor.submit<Map<String, Any?>> {
                serverSock.accept().use { accepted ->
                    val srv = AirPlayWireConnection(accepted)
                    // 1. Plaintext /pair-pin-start
                    val req1 = srv.readMessage()
                    assertEquals("POST", req1.method)
                    assertEquals("/pair-pin-start", req1.path)
                    srv.sendResponse("HTTP/1.1", 200, "OK")

                    // 2. Enable HAP encryption (server out = client in, server in = client out)
                    srv.enableEncryption(outKey = clientInKey, inKey = clientOutKey)

                    // 3. Encrypted RTSP SETUP with bplist00 body
                    val req2 = srv.readMessage()
                    assertEquals("SETUP", req2.method)
                    val setupDict = BinaryPlistCodec.decodeDict(req2.body)
                    val replyBody = BinaryPlistCodec.encode(mapOf("eventPort" to 51234))
                    srv.sendResponse(
                        protocol = "RTSP/1.0",
                        statusCode = 200,
                        reason = "OK",
                        headers = mapOf(
                            "CSeq" to (req2.headers["cseq"] ?: "0"),
                            "Content-Type" to "application/x-apple-binary-plist",
                        ),
                        body = replyBody,
                    )
                    setupDict
                }
            }

            Socket("127.0.0.1", serverSock.localPort).use { clientSock ->
                val cli = AirPlayWireConnection(clientSock)
                val r1 = cli.sendRequest("POST", "/pair-pin-start", "HTTP/1.1")
                assertEquals(200, r1.statusCode)

                cli.enableEncryption(outKey = clientOutKey, inKey = clientInKey)
                val r2 = cli.sendRequest(
                    method = "SETUP",
                    uri = "rtsp://192.168.1.50/12345",
                    protocol = "RTSP/1.0",
                    headers = mapOf(
                        "CSeq" to "0",
                        "Content-Type" to "application/x-apple-binary-plist",
                    ),
                    body = BinaryPlistCodec.encode(mapOf("name" to "AW Anime", "timingPort" to 55555)),
                )
                assertEquals(200, r2.statusCode)
                val respDict = BinaryPlistCodec.decodeDict(r2.body)
                assertEquals(51234L, (respDict["eventPort"] as Number).toLong())
            }

            val receivedSetup = serverFuture.get()
            assertEquals("AW Anime", receivedSetup["name"])
            assertEquals(55555L, (receivedSetup["timingPort"] as Number).toLong())
        } finally {
            serverSock.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun `x25519 and ed25519 match RFC 7748 and RFC 8032 OpenSSL reference vectors bit-for-bit`() {
        // RFC 7748 Section 6.1 X25519 official test vector
        val aPriv = hexToBytes("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bPriv = hexToBytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val aPub = X25519.publicFromPrivate(aPriv)
        val bPub = X25519.publicFromPrivate(bPriv)
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", bytesToHex(aPub))
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", bytesToHex(bPub))
        val sharedAB = X25519.scalarMult(aPriv, bPub)
        val sharedBA = X25519.scalarMult(bPriv, aPub)
        assertEquals("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742", bytesToHex(sharedAB))
        assertArrayEquals(sharedAB, sharedBA)

        // RFC 8032 Section 7.1 Ed25519 seed + OpenSSL signature vector
        val seed = hexToBytes("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val pub = Ed25519.publicKeyFromSeed(seed)
        assertEquals("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", bytesToHex(pub))

        val msg = "AW-Anime-HAP-M5-Test-Message".toByteArray(StandardCharsets.UTF_8)
        val sig = Ed25519.sign(seed, msg)
        assertEquals(
            "30b42212e03f391331d3d814f76ebbdc86dccf8f2bf4bd437d02b930ab7220c6" +
                "98ad8795c0dd5f47e6160e2aa26c717634fbc7c0610e255d0adb0bba2b9bee0a",
            bytesToHex(sig),
        )
        assertTrue(Ed25519.verify(pub, msg, sig))
        val badSig = sig.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertFalse(Ed25519.verify(pub, msg, badSig))
        assertFalse(Ed25519.verify(pub, "other".toByteArray(StandardCharsets.UTF_8), sig))
    }

    @Test
    fun `hap opack name, message nonce padding, pair-verify crypto and credential store work end-to-end`() {
        val opack = HapTlv8.encodeOpackNameDict("AW Anime")
        assertEquals("e1446e616d6548415720416e696d65", bytesToHex(opack))
        assertEquals("0000000050532d4d73673035", bytesToHex(HapTlv8.padHapNonce8("PS-Msg05")))

        // Simulate full Pair-Verify M1-M4 mutual Ed25519 + X25519 + ChaCha20-Poly1305 verification
        val atvSeed = Ed25519.generateSeed()
        val atvPub = Ed25519.publicKeyFromSeed(atvSeed)
        val atvId = "AA:BB:CC:DD:EE:FF".toByteArray(StandardCharsets.UTF_8)
        val cliSeed = Ed25519.generateSeed()
        val cliPub = Ed25519.publicKeyFromSeed(cliSeed)
        val cliId = "aw-client-uuid".toByteArray(StandardCharsets.UTF_8)

        val storeDir = tempFolder.newFolder("airplay_creds")
        val store = AirPlayCredentialStore(storeDir)
        store.save(
            AirPlayPairedCredentials(
                deviceId = "airplay:test-atv",
                atvPublicKey = atvPub,
                clientPrivateKey = cliSeed,
                atvId = atvId,
                clientId = cliId,
            )
        )
        // Reload from disk in fresh instance
        val reloaded = AirPlayCredentialStore(storeDir).get("airplay:test-atv")
        assertNotNull(reloaded)
        assertArrayEquals(atvPub, reloaded!!.atvPublicKey)
        assertArrayEquals(cliSeed, reloaded.clientPrivateKey)

        // Ephemeral X25519 ECDH
        val cliEphPriv = X25519.generatePrivateKey()
        val cliEphPub = X25519.publicFromPrivate(cliEphPriv)
        val atvEphPriv = X25519.generatePrivateKey()
        val atvEphPub = X25519.publicFromPrivate(atvEphPriv)
        val shared = X25519.scalarMult(cliEphPriv, atvEphPub)
        assertArrayEquals(shared, X25519.scalarMult(atvEphPriv, cliEphPub))

        val sessionKey = HkdfSha512.derive32("Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info", shared)
        val atvSig = Ed25519.sign(atvSeed, atvEphPub + atvId + cliEphPub)
        val m2Enc = ChaCha20Poly1305.encrypt(
            sessionKey,
            HapTlv8.padHapNonce8("PV-Msg02"),
            HapTlv8.encode(linkedMapOf(HapTlv8.TAG_IDENTIFIER to atvId, HapTlv8.TAG_SIGNATURE to atvSig)),
        )
        val m2Dec = HapTlv8.decode(ChaCha20Poly1305.decrypt(sessionKey, HapTlv8.padHapNonce8("PV-Msg02"), m2Enc))
        assertTrue(Ed25519.verify(reloaded.atvPublicKey, atvEphPub + m2Dec[HapTlv8.TAG_IDENTIFIER]!! + cliEphPub, m2Dec[HapTlv8.TAG_SIGNATURE]!!))

        val cliSig = Ed25519.sign(reloaded.clientPrivateKey, cliEphPub + reloaded.clientId + atvEphPub)
        assertTrue(Ed25519.verify(cliPub, cliEphPub + reloaded.clientId + atvEphPub, cliSig))

        store.remove("airplay:test-atv")
        assertNull(AirPlayCredentialStore(storeDir).get("airplay:test-atv"))
    }

    @Test
    fun `tvos 26 PTP setup bplist (16+ keys), nested POST command envelope and EventChannel playbackState and FCUP decode cleanly`() {
        // 16-entry PTP SETUP dictionary (tests extended >=15 bplist00 dict length marker 0xDF 0x10 0x10)
        val peer = linkedMapOf<String, Any>(
            "ID" to "11111111-2222-3333-4444-555555555555",
            "Addresses" to listOf("192.168.1.42"),
            "DeviceType" to 0,
            "SupportsClockPortMatchingOverride" to true,
        )
        val ptpSetup = linkedMapOf<String, Any>(
            "timingProtocol" to "PTP",
            "timingPeerInfo" to peer,
            "timingPeerList" to listOf(peer),
            "sessionUUID" to "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
            "sessionCorrelationUUID" to "11111111-2222-3333-4444-555555555555",
            "updateSessionRequest" to false,
            "statsCollectionEnabled" to false,
            "isMultiSelectAirPlay" to false,
            "deviceID" to "02:AA:BB:CC:DD:EE",
            "macAddress" to "02:AA:BB:CC:DD:EE",
            "model" to "iPhone14,3",
            "name" to "AW Anime",
            "osName" to "iPhone OS",
            "osVersion" to "16.5",
            "osBuildVersion" to "20F66",
            "sourceVersion" to "690.7.1",
        )
        val ptpBytes = BinaryPlistCodec.encode(ptpSetup)
        val decodedPtp = BinaryPlistCodec.decodeDict(ptpBytes)
        assertEquals(16, decodedPtp.size)
        assertEquals("PTP", decodedPtp["timingProtocol"])
        @Suppress("UNCHECKED_CAST")
        val decodedPeerList = decodedPtp["timingPeerList"] as List<Map<String, Any?>>
        assertEquals(1, decodedPeerList.size)
        assertEquals(listOf("192.168.1.42"), decodedPeerList[0]["Addresses"])

        // Double-wrapped POST /command insertPlayQueueItem envelope (tvOS 18–27)
        val cmd = linkedMapOf<String, Any>(
            "type" to "insertPlayQueueItem",
            "item" to linkedMapOf<String, Any>(
                "uuid" to "ITEM-UUID-1",
                "Content-Location" to "https://vixcloud.cc/playlist/804748?token=abc&h=1",
                "mediaType" to "file",
                "IsTLSEnabled" to true,
                "playerLoggingID" to "P/AWA",
                "Start-Position" to linkedMapOf("flags" to 1, "value" to 120L, "epoch" to 0, "timescale" to 1),
            ),
        )
        val envelopeBytes = AirPlayCastTransport.buildCommandEnvelope(cmd)
        val decodedEvent = AirPlayCastTransport.decodeEventPayload(envelopeBytes)
        assertNotNull(decodedEvent)
        assertEquals("insertPlayQueueItem", decodedEvent!!["type"])
        @Suppress("UNCHECKED_CAST")
        val item = decodedEvent["item"] as Map<String, Any?>
        assertEquals("P/AWA", item["playerLoggingID"])
        assertTrue((item["playerLoggingID"] as String).length <= 6)
        assertEquals(true, item["IsTLSEnabled"])

        // EventChannel playbackState & FCUP unhandledURL decoding
        val playbackEventBytes = AirPlayCastTransport.buildCommandEnvelope(
            linkedMapOf(
                "type" to "playbackState",
                "name" to "playing",
                "position" to 42.5,
                "duration" to 1440.0,
            )
        )
        val pbDecoded = AirPlayCastTransport.decodeEventPayload(playbackEventBytes)!!
        assertEquals("playbackState", pbDecoded["type"])
        assertEquals("playing", pbDecoded["name"])
        assertEquals(42.5, (pbDecoded["position"] as Number).toDouble(), 0.001)

        val fcupEventBytes = AirPlayCastTransport.buildCommandEnvelope(
            linkedMapOf(
                "kind" to "request",
                "type" to "unhandledURL",
                "messageID" to "1",
                "request" to linkedMapOf(
                    "FCUP_Response_URL" to "https://vixcloud.cc/playlist/123",
                    "FCUP_Response_RequestID" to 7,
                ),
            )
        )
        val fcupDecoded = AirPlayCastTransport.decodeEventPayload(fcupEventBytes)!!
        assertEquals("unhandledURL", fcupDecoded["type"])
        assertEquals("request", fcupDecoded["kind"])
    }

    @Test
    fun `bplist00 decodes unsigned 32-bit and 16-byte uint64 streamID without turning negative`() {
        // Construct a minimal bplist00 dict {"streamID": <uint32 3184928172>} (0xBDDD9D2C > Int.MAX_VALUE)
        val u32StreamId = 3_184_928_172L
        val encoded = BinaryPlistCodec.encode(mapOf("streamID" to u32StreamId))
        val decoded = BinaryPlistCodec.decodeDict(encoded)
        assertEquals("3184928172", BinaryPlistCodec.formatUnsignedNumber(decoded["streamID"]))

        // Verify negative Long (bit 63 set as uint64) formats as positive unsigned decimal string
        assertEquals("18446744073709551615", BinaryPlistCodec.formatUnsignedNumber(-1L))

        // Verify clean 16-byte unsigned bplist00 int (marker 0x14 + 16 big-endian bytes)
        val u64Bytes = ByteArray(16).also {
            it[8] = 0x80.toByte()
            it[15] = 0x2A.toByte() // 9223372036854775850
        }
        val bplist = ByteArray(8 + 17 + 1 + 32) // 58 bytes: header(0..7), int(8..24), offsets(25), trailer(26..57)
        "bplist00".toByteArray(StandardCharsets.US_ASCII).copyInto(bplist, 0)
        bplist[8] = 0x14
        u64Bytes.copyInto(bplist, 9)
        bplist[25] = 8 // offset table entry[0] = 8
        bplist[26 + 6] = 1 // offsetIntSize = 1
        bplist[26 + 7] = 1 // refSize = 1
        bplist[26 + 15] = 1 // numObjects = 1
        bplist[26 + 23] = 0 // topObject = 0
        bplist[26 + 31] = 25 // offsetTableOffset = 25
        val decodedU64 = BinaryPlistCodec.decode(bplist)
        assertEquals("9223372036854775850", BinaryPlistCodec.formatUnsignedNumber(decodedU64))
    }

    @Test
    fun `ntp timing reply echoes originate timestamp and encodes valid 32-byte RTP-NTP header`() {
        val req = ByteArray(32)
        req[0] = 0x80.toByte()
        req[1] = 0xD2.toByte()
        req[2] = 0x00
        req[3] = 0x07
        // Client transmit timestamp at bytes 24..31
        val tx = byteArrayOf(0xE1.toByte(), 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08)
        tx.copyInto(req, 24)

        val nowMs = 1_760_000_000_500L
        val reply = AirPlayCastTransport.buildNtpTimingReply(req, nowMs)
        assertEquals(32, reply.size)
        assertEquals(0x80.toByte(), reply[0])
        assertEquals(0xD3.toByte(), reply[1])
        assertEquals(0x07.toByte(), reply[3])
        // Originate timestamp (8..15) matches client transmit timestamp (24..31)
        assertArrayEquals(tx, reply.copyOfRange(8, 16))
        // Receive & transmit NTP seconds equal unixSec + 2208988800
        val expectedSec = (nowMs / 1000L) + 2_208_988_800L
        val recvSec = ((reply[16].toLong() and 0xFFL) shl 24) or
            ((reply[17].toLong() and 0xFFL) shl 16) or
            ((reply[18].toLong() and 0xFFL) shl 8) or
            (reply[19].toLong() and 0xFFL)
        assertEquals(expectedSec, recvSec)
        assertArrayEquals(reply.copyOfRange(16, 24), reply.copyOfRange(24, 32))

        // Clean 4-key insertPlayQueueItem envelope round-trip
        val cleanCmd = linkedMapOf<String, Any>(
            "type" to "insertPlayQueueItem",
            "item" to linkedMapOf<String, Any>(
                "uuid" to "ITEM-UUID-4K",
                "mediaType" to "file",
                "Content-Location" to "http://192.168.1.10:45000/s/tok/master.m3u8",
                "Start-Position-Seconds" to 95.5,
            ),
        )
        val env = AirPlayCastTransport.decodeEventPayload(AirPlayCastTransport.buildCommandEnvelope(cleanCmd))!!
        assertEquals("insertPlayQueueItem", env["type"])
        @Suppress("UNCHECKED_CAST")
        val itemMap = env["item"] as Map<String, Any?>
        assertEquals(4, itemMap.size)
        assertEquals("file", itemMap["mediaType"])
        assertEquals("http://192.168.1.10:45000/s/tok/master.m3u8", itemMap["Content-Location"])
        assertEquals(95.5, (itemMap["Start-Position-Seconds"] as Number).toDouble(), 0.001)
    }

    @Test
    fun `bplist00 trailer satisfies Apple CFBinaryPList offsetIntSize invariant for nested POST command envelopes`() {
        fun assertAppleCfBinaryPlistTrailerValid(raw: ByteArray) {
            assertTrue("Missing bplist00 magic", BinaryPlistCodec.isBinaryPlist(raw))
            val trailerStart = raw.size - 32
            val offsetIntSize = raw[trailerStart + 6].toInt() and 0xFF
            val objectRefSize = raw[trailerStart + 7].toInt() and 0xFF
            var numObjects = 0L
            var topObject = 0L
            var offsetTableOffset = 0L
            for (i in 0 until 8) {
                numObjects = (numObjects shl 8) or (raw[trailerStart + 8 + i].toLong() and 0xFFL)
                topObject = (topObject shl 8) or (raw[trailerStart + 16 + i].toLong() and 0xFFL)
                offsetTableOffset = (offsetTableOffset shl 8) or (raw[trailerStart + 24 + i].toLong() and 0xFFL)
            }
            assertEquals(raw.size.toLong(), offsetTableOffset + numObjects * offsetIntSize + 32L)
            assertTrue("topObject out of range", topObject in 0 until numObjects)
            assertTrue("CFBinaryPList.c:786 refSize too small", (1L shl (8 * objectRefSize)) > numObjects)
            assertTrue(
                "CFBinaryPList.c:789 offsetIntSize=$offsetIntSize too small for offsetTableOffset=$offsetTableOffset",
                (1L shl (8 * offsetIntSize)) > offsetTableOffset,
            )
        }

        // Exact AirPlay 2 insertPlayQueueItem envelope: outer dict has only 5 objects (maxOffset=26),
        // while inner bplist pushes offsetTableOffset >= 256 -> offsetIntSize MUST be 2 (not 1!).
        val cmd = linkedMapOf<String, Any>(
            "type" to "insertPlayQueueItem",
            "item" to linkedMapOf<String, Any>(
                "uuid" to "11111111-2222-3333-4444-555555555555",
                "mediaType" to "file",
                "Content-Location" to "http://192.168.1.50:48321/s/abcdef123456/master.m3u8",
                "Start-Position-Seconds" to 0.0,
            ),
        )
        val outer = AirPlayCastTransport.buildCommandEnvelope(cmd)
        assertAppleCfBinaryPlistTrailerValid(outer)
        assertEquals(2, outer[outer.size - 32 + 6].toInt() and 0xFF)
        assertEquals(338, outer.size) // Byte-for-byte length match with Python plistlib.dumps

        // Large FCUP response (>65535 bytes) -> offsetIntSize MUST promote to 4 bytes
        val bigEnvelope = AirPlayCastTransport.buildCommandEnvelope(
            linkedMapOf("type" to "unhandledURL", "payload" to ByteArray(70_000) { 0x5A })
        )
        assertAppleCfBinaryPlistTrailerValid(bigEnvelope)
        assertEquals(4, bigEnvelope[bigEnvelope.size - 32 + 6].toInt() and 0xFF)
    }

    @Test
    fun `airplay 2 RCS seek and playbackInfo commands match hardware spec and extractTimeMs handles zero and CMTime`() {
        val seekCmd = AirPlayCastTransport.buildSeekCommand(
            itemUuid = "ITEM-UUID-SEEK-1",
            positionMs = 185_500L,
            messageId = 7,
        )
        val seekWire = AirPlayCastTransport.buildCommandEnvelope(seekCmd)
        val decodedSeek = AirPlayCastTransport.decodeEventPayload(seekWire)!!
        assertEquals("seek", decodedSeek["type"])
        assertEquals("request", decodedSeek["kind"])
        assertEquals(7L, (decodedSeek["messageID"] as Number).toLong())
        @Suppress("UNCHECKED_CAST")
        val seekItem = decodedSeek["item"] as Map<String, Any?>
        assertEquals("ITEM-UUID-SEEK-1", seekItem["uuid"])
        @Suppress("UNCHECKED_CAST")
        val seekTime = decodedSeek["time"] as Map<String, Any?>
        assertEquals(1L, (seekTime["flags"] as Number).toLong())
        assertEquals(185_500L, (seekTime["value"] as Number).toLong())
        assertEquals(0L, (seekTime["epoch"] as Number).toLong())
        assertEquals(1000L, (seekTime["timescale"] as Number).toLong())

        val infoCmd = AirPlayCastTransport.buildPlaybackInfoRequest(messageId = 12)
        val infoWire = AirPlayCastTransport.buildCommandEnvelope(infoCmd)
        val decodedInfo = AirPlayCastTransport.decodeEventPayload(infoWire)!!
        assertEquals("playbackInfo", decodedInfo["type"])
        assertEquals("request", decodedInfo["kind"])
        assertEquals(12L, (decodedInfo["messageID"] as Number).toLong())

        // Position 0.0 must be preserved when allowZero=true, while duration 0.0 is ignored when allowZero=false
        val zeroPosMap = mapOf("position" to 0.0, "duration" to 0.0)
        assertEquals(0L, AirPlayCastTransport.extractTimeMs(zeroPosMap, "position", allowZero = true))
        assertNull(AirPlayCastTransport.extractTimeMs(zeroPosMap, "duration", allowZero = false))

        // CMTime dict with timescale 1000 and timescale 1_000_000_000
        val cmMap = mapOf(
            "position" to mapOf("value" to 42_500L, "timescale" to 1000L),
            "duration" to mapOf("value" to 1_440_000_000_000L, "timescale" to 1_000_000_000L),
        )
        assertEquals(42_500L, AirPlayCastTransport.extractTimeMs(cmMap, "position", allowZero = true))
        assertEquals(1_440_000L, AirPlayCastTransport.extractTimeMs(cmMap, "duration", allowZero = false))
    }
}
