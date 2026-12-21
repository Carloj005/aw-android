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
import java.util.Locale
import java.util.UUID

/**
 * Pure-Kotlin AirPlay HTTP transport for Apple TV & AirPlay-compatible Smart TVs.
 * Streams direct HTTPS VixCloud 1080p HLS to Apple TV's native AVPlayer for 0ms phone-relay latency
 * (or serves offline downloaded MP4 episodes via `LocalCastMediaServer`).
 */
internal class AirPlayCastTransport(
    override val device: CastDevice,
    private val onStatusUpdate: (CastPlaybackState, Long, Long, Float?) -> Unit,
    private val onDisconnected: (String?) -> Unit,
) : ActiveCastTransport {

    companion object {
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
    }

    private val sessionId = UUID.randomUUID().toString()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    @Volatile
    private var closed = false
    @Volatile
    private var lastKnownDurationMs = 0L

    private fun commonHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        put("User-Agent", "MediaControl/1.0")
        put("X-Apple-Session-ID", sessionId)
        putAll(extra)
    }

    override suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetUrl = when {
                    media.isOfflineFile -> {
                        server.updateMedia(media)
                        server.mp4RelayUrl()
                    }
                    !media.hlsUrl.isNullOrBlank() -> media.hlsUrl // Direct HTTPS 1080p HLS -> 0ms relay latency!
                    !media.mp4Url.isNullOrBlank() -> media.mp4Url
                    else -> throw IOException("Nessuno stream disponibile per AirPlay.")
                }

                lastKnownDurationMs = media.durationMs
                val startFraction = if (media.durationMs > 0L && media.startPositionMs > 0L) {
                    (media.startPositionMs.toDouble() / media.durationMs.toDouble()).coerceIn(0.0, 0.98)
                } else {
                    0.0
                }
                val body = buildString {
                    append("Content-Location: $targetUrl\n")
                    append(String.format(Locale.US, "Start-Position: %.6f\n", startFraction))
                }.toByteArray(Charsets.UTF_8)

                val resp = LanNetworkUtils.httpRequest(
                    host = device.host,
                    port = device.port,
                    method = "POST",
                    path = "/play",
                    headers = commonHeaders(mapOf("Content-Type" to "text/parameters")),
                    body = body,
                    timeoutMs = 7_000,
                )

                when (resp.statusCode) {
                    in 200..299 -> {
                        onStatusUpdate(CastPlaybackState.BUFFERING, media.startPositionMs, media.durationMs, null)
                        if (media.startPositionMs >= 3_000L && media.durationMs <= 0L) {
                            scope.launch {
                                delay(1_500L)
                                if (!closed) seekTo(media.startPositionMs)
                            }
                        }
                        startPolling()
                    }
                    401, 403 -> {
                        throw IOException(
                            "${device.name} richiede autenticazione AirPlay 2 con codice PIN. " +
                                "Su Apple TV vai in Impostazioni → AirPlay → Consenti accesso: Tutti (senza codice), " +
                                "oppure usa la modalità Browser Smart TV qui sotto."
                        )
                    }
                    else -> {
                        throw IOException("AirPlay ha risposto con HTTP ${resp.statusCode}.")
                    }
                }
            }
        }

    override suspend fun play(): Result<Unit> = sendRate(1)

    override suspend fun pause(): Result<Unit> = sendRate(0)

    private suspend fun sendRate(rate: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val r = LanNetworkUtils.httpRequest(
                host = device.host,
                port = device.port,
                method = "POST",
                path = "/rate?value=$rate.000000",
                headers = commonHeaders(),
            )
            if (r.statusCode !in 200..299) throw IOException("AirPlay rate HTTP ${r.statusCode}")
            Unit
        }
    }

    override suspend fun seekTo(positionMs: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val sec = String.format(Locale.US, "%.3f", positionMs.coerceAtLeast(0L) / 1000.0)
            val r = LanNetworkUtils.httpRequest(
                host = device.host,
                port = device.port,
                method = "POST",
                path = "/scrub?position=$sec",
                headers = commonHeaders(),
            )
            if (r.statusCode !in 200..299) throw IOException("AirPlay scrub HTTP ${r.statusCode}")
            Unit
        }
    }

    override suspend fun setVolume(volume01: Float): Result<Unit> = Result.success(Unit)

    override suspend fun stopAndClose() {
        closed = true
        pollJob?.cancel()
        withContext(Dispatchers.IO) {
            runCatching {
                LanNetworkUtils.httpRequest(
                    host = device.host,
                    port = device.port,
                    method = "POST",
                    path = "/stop",
                    headers = commonHeaders(),
                    timeoutMs = 2_500,
                )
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
                    val scrubResp = LanNetworkUtils.httpRequest(
                        host = device.host,
                        port = device.port,
                        method = "GET",
                        path = "/scrub",
                        headers = commonHeaders(),
                        timeoutMs = 3_000,
                    )
                    if (scrubResp.statusCode in 200..299) {
                        consecutiveErrors = 0
                        val parsed = parseScrubResponse(scrubResp.body)
                        val posMs = parsed?.first ?: 0L
                        val durMs = parsed?.second?.takeIf { it > 0L } ?: lastKnownDurationMs
                        if (durMs > 0L) lastKnownDurationMs = durMs

                        val infoResp = runCatching {
                            LanNetworkUtils.httpRequest(
                                host = device.host,
                                port = device.port,
                                method = "GET",
                                path = "/playback-info",
                                headers = commonHeaders(),
                                timeoutMs = 2_500,
                            )
                        }.getOrNull()
                        val rate = infoResp?.takeIf { it.statusCode in 200..299 }
                            ?.let { parsePlaybackInfoRate(it.body) }
                        val state = when {
                            rate == null -> if (posMs > 0L) CastPlaybackState.PLAYING else CastPlaybackState.BUFFERING
                            rate > 0.1 -> CastPlaybackState.PLAYING
                            durMs > 0L && posMs >= durMs - 4_000L -> CastPlaybackState.ENDED
                            else -> CastPlaybackState.PAUSED
                        }
                        onStatusUpdate(state, posMs, durMs, null)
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
}
