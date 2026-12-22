package com.carloj005.awanime.data.cast

enum class CastProtocol(val label: String, val badge: String) {
    CHROMECAST("Android TV / Chromecast", "Cast"),
    DLNA("Smart TV (Samsung / LG / DLNA)", "DLNA"),
    AIRPLAY("Apple TV / AirPlay", "AirPlay"),
    WEB_RECEIVER("Browser Smart TV", "Web TV"),
}

data class CastDevice(
    val id: String,
    val name: String,
    val model: String = "",
    val host: String,
    val port: Int,
    val protocol: CastProtocol,
    val controlUrl: String? = null,
    val renderingControlUrl: String? = null,
    val serviceType: String? = null,
    val renderingControlServiceType: String? = null,
    val requiresAuthHint: Boolean = false,
    val airplayFeatures: String? = null,
    val airplayFlags: Int = 0,
    val airplayAcl: Int = 0,
) {
    val supportsRemoteVolume: Boolean
        get() = protocol == CastProtocol.CHROMECAST ||
            (protocol == CastProtocol.DLNA && !renderingControlUrl.isNullOrBlank())
}

data class CastMediaRequest(
    val title: String,
    val subtitle: String,
    val posterUrl: String? = null,
    val hlsUrl: String? = null,
    val mp4Url: String? = null,
    val localFilePath: String? = null,
    val referer: String = "https://vixcloud.cc/",
    val mp4Referer: String? = null,
    val startPositionMs: Long = 0L,
    val durationMs: Long = 0L,
) {
    val isOfflineFile: Boolean get() = !localFilePath.isNullOrBlank()
}

enum class CastPlaybackState {
    IDLE,
    CONNECTING,
    BUFFERING,
    PLAYING,
    PAUSED,
    ENDED,
    ERROR,
}

data class CastSessionUiState(
    val isScanning: Boolean = false,
    val discoveredDevices: List<CastDevice> = emptyList(),
    val activeDevice: CastDevice? = null,
    val playbackState: CastPlaybackState = CastPlaybackState.IDLE,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.7f,
    val webCastUrl: String? = null,
    val statusHint: String? = null,
    val commandFeedback: String? = null,
    val errorMessage: String? = null,
    val pendingPinDevice: CastDevice? = null,
    val pendingPinPrompt: String? = null,
    val pendingPinIsPassword: Boolean = false,
    val isSubmittingPin: Boolean = false,
) {
    val isConnected: Boolean
        get() = activeDevice != null && playbackState != CastPlaybackState.IDLE && playbackState != CastPlaybackState.ERROR
    val isConnecting: Boolean
        get() = activeDevice != null && playbackState == CastPlaybackState.CONNECTING
    val isPlaying: Boolean
        get() = playbackState == CastPlaybackState.PLAYING
}

internal class AirPlayPinRequiredException(
    val isPassword: Boolean,
    message: String,
) : Exception(message)

internal interface ActiveCastTransport {
    val device: CastDevice
    suspend fun load(media: CastMediaRequest, server: LocalCastMediaServer): Result<Unit>
    suspend fun play(): Result<Unit>
    suspend fun pause(): Result<Unit>
    suspend fun seekTo(positionMs: Long): Result<Unit>
    suspend fun setVolume(volume01: Float): Result<Unit>
    suspend fun stopAndClose()
}
