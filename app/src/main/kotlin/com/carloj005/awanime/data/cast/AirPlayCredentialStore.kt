package com.carloj005.awanime.data.cast

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.nio.charset.StandardCharsets

internal data class AirPlayPairedCredentials(
    val deviceId: String,
    val atvPublicKey: ByteArray,
    val clientPrivateKey: ByteArray,
    val atvId: ByteArray,
    val clientId: ByteArray,
)

/**
 * Private on-device credential store for paired AirPlay 2 Apple TVs (`filesDir/airplay_credentials.json`).
 * Saves Ed25519 pairing credentials after the first 4-digit PIN entry so subsequent cast sessions
 * authenticate silently via `/pair-verify` with zero PIN prompts.
 * Uses manual `JsonObject` serialization (zero reflection — 100% immune to R8 Full Mode).
 */
internal class AirPlayCredentialStore(
    storageDir: File,
) {
    private val file = File(storageDir, "airplay_credentials.json")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Any()
    private var cache: MutableMap<String, AirPlayPairedCredentials>? = null

    fun get(deviceId: String): AirPlayPairedCredentials? = synchronized(lock) {
        loadLocked()[deviceId]
    }

    fun save(creds: AirPlayPairedCredentials) = synchronized(lock) {
        val map = loadLocked()
        map[creds.deviceId] = creds
        persistLocked(map)
    }

    fun remove(deviceId: String) = synchronized(lock) {
        val map = loadLocked()
        if (map.remove(deviceId) != null) {
            persistLocked(map)
        }
    }

    private fun loadLocked(): MutableMap<String, AirPlayPairedCredentials> {
        cache?.let { return it }
        val loaded = LinkedHashMap<String, AirPlayPairedCredentials>()
        if (file.exists() && file.isFile) {
            runCatching {
                val root = json.parseToJsonElement(file.readText(StandardCharsets.UTF_8)).jsonObject
                for ((devId, elem) in root) {
                    val obj = elem as? JsonObject ?: continue
                    val atvPub = hexToBytes(obj["atvPublicKey"]?.jsonPrimitive?.content.orEmpty())
                    val cliPriv = hexToBytes(obj["clientPrivateKey"]?.jsonPrimitive?.content.orEmpty())
                    val atvId = hexToBytes(obj["atvId"]?.jsonPrimitive?.content.orEmpty())
                    val cliId = hexToBytes(obj["clientId"]?.jsonPrimitive?.content.orEmpty())
                    if (atvPub.size == 32 && cliPriv.size == 32 && atvId.isNotEmpty() && cliId.isNotEmpty()) {
                        loaded[devId] = AirPlayPairedCredentials(
                            deviceId = devId,
                            atvPublicKey = atvPub,
                            clientPrivateKey = cliPriv,
                            atvId = atvId,
                            clientId = cliId,
                        )
                    }
                }
            }
        }
        cache = loaded
        return loaded
    }

    private fun persistLocked(map: Map<String, AirPlayPairedCredentials>) {
        runCatching {
            file.parentFile?.mkdirs()
            val payload = buildJsonObject {
                for ((devId, creds) in map) {
                    put(
                        devId,
                        buildJsonObject {
                            put("atvPublicKey", bytesToHex(creds.atvPublicKey))
                            put("clientPrivateKey", bytesToHex(creds.clientPrivateKey))
                            put("atvId", bytesToHex(creds.atvId))
                            put("clientId", bytesToHex(creds.clientId))
                        },
                    )
                }
            }.toString()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload, StandardCharsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload, StandardCharsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.isEmpty() || clean.length % 2 != 0) return ByteArray(0)
        return runCatching {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }.getOrDefault(ByteArray(0))
    }
}
