package com.carloj005.awanime.data.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Unified multi-protocol LAN TV Casting orchestrator supporting:
 * - Android TV / Google TV / Chromecast (Google Cast v2 over TLS — 0ms relay latency for online HLS)
 * - Samsung Smart TV (Tizen), LG webOS, Sony, Philips, Kodi (UPnP / DLNA AVTransport)
 * - Apple TV & AirPlay Smart TVs (AirPlay HTTP — 0ms relay latency for online HLS)
 * - Universal Smart TV Web Browser Receiver (`/tv/<code>` zero-transcode HTML5 receiver)
 */
class CastManager(
    context: Context,
    mediaHttpClient: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionMutex = Mutex()
    private val mediaServer = LocalCastMediaServer(mediaHttpClient)
    private val airPlayCredentialStore = AirPlayCredentialStore(appContext.filesDir)

    private val _state = MutableStateFlow(CastSessionUiState())
    val state: StateFlow<CastSessionUiState> = _state.asStateFlow()

    private val discoveredById = ConcurrentHashMap<String, CastDevice>()
    private var discoveryJob: Job? = null
    private var seekJob: Job? = null
    private var activeTransport: ActiveCastTransport? = null
    private var pendingPinTransport: AirPlayCastTransport? = null
    private var pendingPinMedia: CastMediaRequest? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val nsdExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var seekHoldUntilMs: Long = 0L
    @Volatile
    private var seekTargetMs: Long = -1L

    private val nsdManager: NsdManager? by lazy {
        runCatching { appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull()
    }

    private var activeNsdListeners: MutableList<NsdManager.DiscoveryListener> = mutableListOf()

    fun startDiscovery() {
        discoveryJob?.cancel()
        stopNsdListeners()
        _state.update { it.copy(isScanning = true, errorMessage = null) }

        discoveryJob = scope.launch {
            acquireMulticastLock()
            try {
                // Start mDNS discovery for Chromecast (_googlecast._tcp.) and Apple TV (_airplay._tcp.)
                startNsdServiceDiscovery("_googlecast._tcp.", CastProtocol.CHROMECAST)
                startNsdServiceDiscovery("_airplay._tcp.", CastProtocol.AIRPLAY)

                // Run SSDP discovery for Samsung/LG/Sony/Kodi DLNA renderers in parallel
                val dlnaDevices = DlnaDiscovery.discoverRenderers(timeoutMs = 2_600)
                for (dev in dlnaDevices) {
                    recordDiscoveredDevice(dev)
                }

                // Keep mDNS running briefly so slower TVs respond
                delay(2_800L)
            } finally {
                stopNsdListeners()
                releaseMulticastLock()
                _state.update { it.copy(isScanning = false) }
            }
        }
    }

    fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        stopNsdListeners()
        releaseMulticastLock()
        _state.update { it.copy(isScanning = false) }
    }

    fun prepareWebReceiverUrl(media: CastMediaRequest): String? {
        return runCatching {
            mediaServer.ensureStarted()
            mediaServer.updateMedia(media)
            val url = mediaServer.webReceiverUrl()
            _state.update { it.copy(webCastUrl = url, errorMessage = null) }
            url
        }.onFailure { err ->
            _state.update { it.copy(errorMessage = err.message ?: "Collega il telefono al Wi-Fi per il casting.") }
        }.getOrNull()
    }

    fun startWebReceiverSession(media: CastMediaRequest) {
        scope.launch {
            sessionMutex.withLock {
                disconnectInternal(keepServerRunning = true)
                val url = runCatching {
                    mediaServer.ensureStarted()
                    mediaServer.updateMedia(media)
                    mediaServer.webReceiverUrl()
                }.getOrElse { err ->
                    _state.update {
                        it.copy(
                            playbackState = CastPlaybackState.ERROR,
                            errorMessage = err.message ?: "Connessione Wi-Fi richiesta per avviare il ricevitore TV.",
                        )
                    }
                    return@withLock
                }

                val webDevice = CastDevice(
                    id = "web_receiver",
                    name = "Browser Smart TV",
                    model = url.removePrefix("http://"),
                    host = mediaServer.hostIp.orEmpty(),
                    port = mediaServer.port,
                    protocol = CastProtocol.WEB_RECEIVER,
                )
                val transport = WebReceiverCastTransport(
                    device = webDevice,
                    onStatusUpdate = ::onTransportStatus,
                )
                activeTransport = transport
                transport.load(media, mediaServer)
                _state.update {
                    it.copy(
                        activeDevice = webDevice,
                        playbackState = CastPlaybackState.BUFFERING,
                        positionMs = media.startPositionMs,
                        durationMs = media.durationMs,
                        webCastUrl = url,
                        statusHint = "Apri $url nel browser della TV",
                        errorMessage = null,
                    )
                }
            }
        }
    }

    fun connectAndCast(device: CastDevice, media: CastMediaRequest) {
        stopDiscovery()
        scope.launch {
            sessionMutex.withLock {
                disconnectInternal(keepServerRunning = false)
                _state.update {
                    it.copy(
                        activeDevice = device,
                        playbackState = CastPlaybackState.CONNECTING,
                        positionMs = media.startPositionMs,
                        durationMs = media.durationMs,
                        errorMessage = null,
                        statusHint = "Connessione a ${device.name}...",
                    )
                }

                val transport: ActiveCastTransport = when (device.protocol) {
                    CastProtocol.CHROMECAST -> ChromecastCastTransport(
                        device = device,
                        onStatusUpdate = ::onTransportStatus,
                        onDisconnected = ::onTransportErrorOrDisconnect,
                    )
                    CastProtocol.DLNA -> DlnaCastTransport(
                        device = device,
                        onStatusUpdate = ::onTransportStatus,
                        onDisconnected = ::onTransportErrorOrDisconnect,
                    )
                    CastProtocol.AIRPLAY -> AirPlayCastTransport(
                        device = device,
                        credentialStore = airPlayCredentialStore,
                        onStatusUpdate = ::onTransportStatus,
                        onDisconnected = ::onTransportErrorOrDisconnect,
                    )
                    CastProtocol.WEB_RECEIVER -> WebReceiverCastTransport(
                        device = device,
                        onStatusUpdate = ::onTransportStatus,
                    )
                }

                activeTransport = transport
                val loadRes = transport.load(media, mediaServer)
                loadRes.onSuccess {
                    val latencyHint = when {
                        device.protocol == CastProtocol.CHROMECAST && !media.isOfflineFile ->
                            "Stream diretto 1080p sulla TV (zero latenza)"
                        device.protocol == CastProtocol.AIRPLAY && !media.isOfflineFile ->
                            "AirPlay diretto 1080p su Apple TV"
                        device.protocol == CastProtocol.DLNA ->
                            "Stream DLNA diretto sulla Smart TV"
                        else -> "In riproduzione sulla TV"
                    }
                    _state.update {
                        it.copy(
                            statusHint = latencyHint,
                            errorMessage = null,
                            pendingPinDevice = null,
                            pendingPinPrompt = null,
                            isSubmittingPin = false,
                        )
                    }
                }.onFailure { err ->
                    if (err is AirPlayPinRequiredException && transport is AirPlayCastTransport) {
                        if (activeTransport === transport) activeTransport = null
                        pendingPinTransport = transport
                        pendingPinMedia = media
                        _state.update {
                            it.copy(
                                activeDevice = null,
                                playbackState = CastPlaybackState.IDLE,
                                statusHint = null,
                                errorMessage = null,
                                pendingPinDevice = device,
                                pendingPinPrompt = err.message,
                                pendingPinIsPassword = err.isPassword,
                                isSubmittingPin = false,
                            )
                        }
                    } else {
                        runCatching { transport.stopAndClose() }
                        if (activeTransport === transport) activeTransport = null
                        _state.update {
                            it.copy(
                                activeDevice = null,
                                playbackState = CastPlaybackState.ERROR,
                                errorMessage = err.message ?: "Impossibile avviare la riproduzione su ${device.name}.",
                                statusHint = null,
                                pendingPinDevice = null,
                                pendingPinPrompt = null,
                                isSubmittingPin = false,
                            )
                        }
                    }
                }
            }
        }
    }

    fun submitAirPlayPin(pinOrPassword: String) {
        scope.launch {
            sessionMutex.withLock {
                val transport = pendingPinTransport ?: return@withLock
                val media = pendingPinMedia ?: return@withLock
                val device = transport.device

                _state.update { it.copy(isSubmittingPin = true, errorMessage = null) }

                val res = transport.completePinPairingAndPlay(pinOrPassword, media, mediaServer)
                res.onSuccess {
                    pendingPinTransport = null
                    pendingPinMedia = null
                    activeTransport = transport
                    _state.update {
                        it.copy(
                            activeDevice = device,
                            playbackState = CastPlaybackState.BUFFERING,
                            positionMs = media.startPositionMs,
                            durationMs = media.durationMs,
                            statusHint = "AirPlay 2 attivo su ${device.name}",
                            errorMessage = null,
                            pendingPinDevice = null,
                            pendingPinPrompt = null,
                            isSubmittingPin = false,
                        )
                    }
                }.onFailure { err ->
                    if (err is AirPlayPinRequiredException) {
                        _state.update {
                            it.copy(
                                pendingPinPrompt = err.message,
                                pendingPinIsPassword = err.isPassword,
                                isSubmittingPin = false,
                            )
                        }
                    } else {
                        runCatching { transport.stopAndClose() }
                        pendingPinTransport = null
                        pendingPinMedia = null
                        _state.update {
                            it.copy(
                                activeDevice = null,
                                playbackState = CastPlaybackState.ERROR,
                                errorMessage = err.message ?: "Impossibile autenticare ${device.name}.",
                                pendingPinDevice = null,
                                pendingPinPrompt = null,
                                isSubmittingPin = false,
                            )
                        }
                    }
                }
            }
        }
    }

    fun cancelAirPlayPin() {
        scope.launch {
            sessionMutex.withLock {
                val pending = pendingPinTransport
                pendingPinTransport = null
                pendingPinMedia = null
                if (pending != null) {
                    runCatching { pending.stopAndClose() }
                }
                _state.update {
                    it.copy(
                        pendingPinDevice = null,
                        pendingPinPrompt = null,
                        pendingPinIsPassword = false,
                        isSubmittingPin = false,
                    )
                }
            }
        }
    }

    fun loadMediaOnActiveDevice(media: CastMediaRequest) {
        scope.launch {
            sessionMutex.withLock {
                val transport = activeTransport ?: return@withLock
                _state.update {
                    it.copy(
                        playbackState = CastPlaybackState.BUFFERING,
                        positionMs = media.startPositionMs,
                        durationMs = media.durationMs,
                        errorMessage = null,
                    )
                }
                transport.load(media, mediaServer).onFailure { err ->
                    _state.update {
                        it.copy(
                            errorMessage = err.message ?: "Errore cambio episodio sulla TV",
                        )
                    }
                }
            }
        }
    }

    fun togglePlayPause() {
        scope.launch {
            val transport = activeTransport ?: return@launch
            val curPlaying = _state.value.isPlaying
            val res = if (curPlaying) transport.pause() else transport.play()
            res.onSuccess {
                _state.update {
                    it.copy(playbackState = if (curPlaying) CastPlaybackState.PAUSED else CastPlaybackState.PLAYING)
                }
            }
        }
    }

    fun seekTo(positionMs: Long, debounceMs: Long = 0L) {
        val dur = _state.value.durationMs
        val maxPos = if (dur > 1_000L) dur - 1_000L else Long.MAX_VALUE
        val safeMs = positionMs.coerceIn(0L, maxPos)
        seekTargetMs = safeMs
        seekHoldUntilMs = System.currentTimeMillis() + 2_400L + debounceMs
        _state.update { it.copy(positionMs = safeMs) }

        seekJob?.cancel()
        seekJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val transport = activeTransport ?: return@launch
            transport.seekTo(safeMs)
        }
    }

    /**
     * Relative timeline skip (+/-10s, +85s) reading the atomic latest state so rapid consecutive
     * taps accumulate cleanly and coalesce into a single transport seek without flooding the TV.
     */
    fun seekBy(deltaMs: Long): Long {
        var computedTarget = 0L
        _state.update { cur ->
            val maxPos = if (cur.durationMs > 1_000L) cur.durationMs - 1_000L else Long.MAX_VALUE
            computedTarget = (cur.positionMs + deltaMs).coerceIn(0L, maxPos)
            cur.copy(positionMs = computedTarget)
        }
        seekTargetMs = computedTarget
        seekHoldUntilMs = System.currentTimeMillis() + 2_600L

        seekJob?.cancel()
        seekJob = scope.launch {
            delay(200L)
            val transport = activeTransport ?: return@launch
            transport.seekTo(computedTarget)
        }
        return computedTarget
    }

    fun setVolume(volume01: Float) {
        val clamped = volume01.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        scope.launch {
            activeTransport?.setVolume(clamped)
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun disconnect() {
        scope.launch {
            sessionMutex.withLock {
                disconnectInternal(keepServerRunning = false)
                _state.update {
                    it.copy(
                        activeDevice = null,
                        playbackState = CastPlaybackState.IDLE,
                        webCastUrl = null,
                        statusHint = null,
                        errorMessage = null,
                    )
                }
            }
        }
    }

    private suspend fun disconnectInternal(keepServerRunning: Boolean) {
        seekJob?.cancel()
        seekJob = null
        seekHoldUntilMs = 0L
        seekTargetMs = -1L
        val existing = activeTransport
        activeTransport = null
        if (existing != null) {
            runCatching { existing.stopAndClose() }
        }
        val pending = pendingPinTransport
        pendingPinTransport = null
        pendingPinMedia = null
        if (pending != null) {
            runCatching { pending.stopAndClose() }
        }
        if (!keepServerRunning) {
            mediaServer.stop()
        }
    }

    private fun onTransportStatus(
        playbackState: CastPlaybackState,
        positionMs: Long,
        durationMs: Long,
        volume: Float?,
    ) {
        val now = System.currentTimeMillis()
        val inSeekHold = now < seekHoldUntilMs
        val target = seekTargetMs
        val nearTarget = target >= 0L && kotlin.math.abs(positionMs - target) <= 3_500L
        if (inSeekHold && nearTarget) {
            seekHoldUntilMs = 0L
        }
        val acceptPos = !inSeekHold || nearTarget || playbackState == CastPlaybackState.ENDED
        _state.update { cur ->
            if (cur.activeDevice == null) cur
            else cur.copy(
                playbackState = playbackState,
                positionMs = if (acceptPos && (positionMs >= 0L || playbackState == CastPlaybackState.ENDED)) {
                    positionMs
                } else {
                    cur.positionMs
                },
                durationMs = if (durationMs > 0L) durationMs else cur.durationMs,
                volume = volume ?: cur.volume,
            )
        }
    }

    private fun onTransportErrorOrDisconnect(reason: String?) {
        scope.launch {
            sessionMutex.withLock {
                val existing = activeTransport
                activeTransport = null
                if (existing != null) {
                    runCatching { existing.stopAndClose() }
                }
                mediaServer.stop()
                _state.update {
                    it.copy(
                        activeDevice = null,
                        playbackState = if (reason != null) CastPlaybackState.ERROR else CastPlaybackState.IDLE,
                        errorMessage = reason,
                        statusHint = null,
                    )
                }
            }
        }
    }

    private fun recordDiscoveredDevice(device: CastDevice) {
        discoveredById[device.id] = device
        val sorted = discoveredById.values.sortedWith(
            compareBy<CastDevice> { it.protocol.ordinal }
                .thenBy { it.name.lowercase() }
        )
        _state.update { it.copy(discoveredDevices = sorted) }
    }

    @Suppress("DEPRECATION")
    private fun startNsdServiceDiscovery(serviceType: String, protocol: CastProtocol) {
        val mgr = nsdManager ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(sType: String?, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(sType: String?, errorCode: Int) = Unit
            override fun onDiscoveryStarted(sType: String?) = Unit
            override fun onDiscoveryStopped(sType: String?) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                val info = serviceInfo ?: return
                resolveNsdService(mgr, info, protocol)
            }
        }
        synchronized(activeNsdListeners) {
            activeNsdListeners.add(listener)
        }
        runCatching {
            mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNsdService(mgr: NsdManager, info: NsdServiceInfo, protocol: CastProtocol) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                mgr.registerServiceInfoCallback(
                    info,
                    nsdExecutor,
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                        override fun onServiceLost() = Unit
                        override fun onServiceInfoCallbackUnregistered() = Unit
                        override fun onServiceUpdated(updated: NsdServiceInfo) {
                            buildDeviceFromNsd(updated, protocol)?.let(::recordDiscoveredDevice)
                            runCatching { mgr.unregisterServiceInfoCallback(this) }
                        }
                    },
                )
            }
        } else {
            runCatching {
                mgr.resolveService(
                    info,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
                        override fun onServiceResolved(resolved: NsdServiceInfo?) {
                            resolved?.let { buildDeviceFromNsd(it, protocol) }?.let(::recordDiscoveredDevice)
                        }
                    },
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildDeviceFromNsd(info: NsdServiceInfo, protocol: CastProtocol): CastDevice? {
        val ipv4 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull { LanNetworkUtils.isPrivateLanIpv4(it) }?.hostAddress
        } else {
            info.host?.takeIf { LanNetworkUtils.isPrivateLanIpv4(it) }?.hostAddress
        } ?: return null

        val port = info.port.takeIf { it in 1..65535 } ?: return null
        val attrs = info.attributes.mapValues { (_, bytes) ->
            bytes?.toString(StandardCharsets.UTF_8).orEmpty()
        }

        if (protocol == CastProtocol.CHROMECAST) {
            // Filter out audio-only Google Home/Nest speakers (`ca` bit 0x01 = VIDEO_OUT)
            val caps = attrs["ca"]?.toIntOrNull()
            if (caps != null && (caps and 0x01) == 0) return null
            val friendly = attrs["fn"]?.takeIf { it.isNotBlank() } ?: info.serviceName.orEmpty()
            val model = attrs["md"]?.takeIf { it.isNotBlank() } ?: "Google Cast / Android TV"
            val id = "cast:${attrs["id"]?.takeIf { it.isNotBlank() } ?: "${ipv4}_$port"}"
            return CastDevice(
                id = id,
                name = friendly.ifBlank { "Android TV" },
                model = model,
                host = ipv4,
                port = port,
                protocol = CastProtocol.CHROMECAST,
            )
        }

        // AirPlay (_airplay._tcp.)
        val name = info.serviceName.orEmpty().ifBlank { "Apple TV" }
        val rawModel = attrs["model"]?.takeIf { it.isNotBlank() }.orEmpty()
        val model = when {
            rawModel.startsWith("AppleTV", ignoreCase = true) -> "Apple TV ($rawModel)"
            rawModel.isNotBlank() -> rawModel
            else -> "Apple TV / AirPlay"
        }
        val features = attrs["features"]?.takeIf { it.isNotBlank() }
            ?: attrs["ft"]?.takeIf { it.isNotBlank() }
        val flagsStr = attrs["flags"]?.takeIf { it.isNotBlank() }
            ?: attrs["sf"]?.takeIf { it.isNotBlank() }
            ?: "0"
        val flags = flagsStr.trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16) ?: 0
        val acl = attrs["acl"]?.trim()?.toIntOrNull() ?: 0
        val pw = attrs["pw"].equals("true", ignoreCase = true) ||
            attrs["pw"] == "1" ||
            (flags and 0x80) != 0
        return CastDevice(
            id = "airplay:${attrs["deviceid"]?.takeIf { it.isNotBlank() } ?: "${ipv4}_$port"}",
            name = name,
            model = model,
            host = ipv4,
            port = port,
            protocol = CastProtocol.AIRPLAY,
            requiresAuthHint = pw,
            airplayFeatures = features,
            airplayFlags = flags,
            airplayAcl = acl,
        )
    }

    private fun stopNsdListeners() {
        val mgr = nsdManager ?: return
        val copy = synchronized(activeNsdListeners) {
            val list = activeNsdListeners.toList()
            activeNsdListeners.clear()
            list
        }
        for (l in copy) {
            runCatching { mgr.stopServiceDiscovery(l) }
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            if (multicastLock == null) {
                multicastLock = wifi.createMulticastLock("aw_anime_cast_discovery").apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }
}

private class WebReceiverCastTransport(
    override val device: CastDevice,
    private val onStatusUpdate: (CastPlaybackState, Long, Long, Float?) -> Unit,
) : ActiveCastTransport {

    @Volatile
    private var serverRef: LocalCastMediaServer? = null

    override suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit> {
        serverRef = server
        server.ensureStarted()
        server.updateMedia(media)
        server.onWebPlayerStatusReport = { playing, posMs, durMs ->
            val st = when {
                playing -> CastPlaybackState.PLAYING
                durMs > 0L && posMs >= durMs - 4_000L -> CastPlaybackState.ENDED
                else -> CastPlaybackState.PAUSED
            }
            onStatusUpdate(st, posMs, durMs, null)
        }
        return Result.success(Unit)
    }

    override suspend fun play(): Result<Unit> {
        serverRef?.pushWebCommand("play")
        return Result.success(Unit)
    }

    override suspend fun pause(): Result<Unit> {
        serverRef?.pushWebCommand("pause")
        return Result.success(Unit)
    }

    override suspend fun seekTo(positionMs: Long): Result<Unit> {
        serverRef?.pushWebCommand("seek", positionMs.coerceAtLeast(0L))
        return Result.success(Unit)
    }

    override suspend fun setVolume(volume01: Float): Result<Unit> = Result.success(Unit)

    override suspend fun stopAndClose() {
        serverRef?.onWebPlayerStatusReport = null
        serverRef = null
    }
}
