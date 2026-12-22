package com.carloj005.awanime.ui

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import java.util.Locale
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.carloj005.awanime.AppContainer
import com.carloj005.awanime.AwAnimeApp
import com.carloj005.awanime.BuildConfig
import com.carloj005.awanime.data.integrations.AnimeUnityDeepLinkParser
import com.carloj005.awanime.data.integrations.ArmSeasonMapping
import com.carloj005.awanime.data.integrations.BugReportHelper
import com.carloj005.awanime.data.integrations.BugReportSubmitResult
import com.carloj005.awanime.data.integrations.ProfileCardShareHelper
import com.carloj005.awanime.data.integrations.ReportKind
import com.carloj005.awanime.data.integrations.ResolvedSuiteTvTarget
import com.carloj005.awanime.data.integrations.SuiteTvImportedShow
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AnimeStatus
import com.carloj005.awanime.data.model.AppBackupData
import com.carloj005.awanime.data.model.AppSettings
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.CalendarDayGroup
import com.carloj005.awanime.data.model.DiscoveredSequel
import com.carloj005.awanime.data.model.DownloadEntry
import com.carloj005.awanime.data.model.DownloadStatus
import com.carloj005.awanime.data.model.EpisodeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.GenreItem
import com.carloj005.awanime.data.model.LatestFilter
import com.carloj005.awanime.data.model.ProfileExtendedStats
import com.carloj005.awanime.data.model.SearchFilter
import com.carloj005.awanime.data.model.SearchSortOrder
import com.carloj005.awanime.data.model.SearchTypeFilter
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.TrackerStats
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.UpdateInfo
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.resolveResumeTarget
import com.carloj005.awanime.data.network.AniListScheduleClient
import com.carloj005.awanime.data.network.AniListScheduleInfo
import com.carloj005.awanime.data.network.AnimeUnityClient
import com.carloj005.awanime.data.network.NetworkMonitor
import com.carloj005.awanime.data.network.OfflineException
import com.carloj005.awanime.data.network.RateLimitedException
import com.carloj005.awanime.data.network.SearchUtils
import com.carloj005.awanime.data.notifications.FavoriteEpisodeNotificationManager
import com.carloj005.awanime.data.notifications.SequelTracker
import com.carloj005.awanime.data.storage.DownloadRepository
import com.carloj005.awanime.data.storage.FavoritesRepository
import com.carloj005.awanime.data.storage.HistoryRepository
import com.carloj005.awanime.data.storage.ProfileRepository
import com.carloj005.awanime.data.storage.SettingsRepository
import com.carloj005.awanime.data.storage.TrackedNotificationsRepository
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.data.sync.CloudSyncManager
import com.carloj005.awanime.data.sync.SyncMetadataRepository
import com.carloj005.awanime.data.update.AppUpdater
import com.carloj005.awanime.ui.screens.SettingsEvent
import com.carloj005.awanime.util.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CalendarFilter(val label: String) {
    MY_ANIME("I miei"),
    ALL("Tutti"),
    SUB("SUB"),
    DUB("ITA"),
}

data class HomeUiState(
    val selectedFilter: LatestFilter = LatestFilter.ALL,
    val heroCarousel: List<AnimeItem> = emptyList(),
    val items: List<AnimeItem> = emptyList(),
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val activeDomain: String = "animeunity.cv",
)

data class CalendarUiState(
    val days: List<CalendarDayGroup> = emptyList(),
    val selectedDayIndex: Int = 0,
    val filter: CalendarFilter = CalendarFilter.MY_ANIME,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasLoaded: Boolean = false,
    val error: String? = null,
)

data class SearchUiState(
    val query: String = "",
    val expandedAliasHint: String? = null,
    val filter: SearchFilter = SearchFilter.ALL,
    val typeFilter: SearchTypeFilter = SearchTypeFilter.ALL,
    val sortOrder: SearchSortOrder = SearchSortOrder.CHRONOLOGICAL,
    val genres: List<GenreItem> = emptyList(),
    val selectedGenreId: Int? = null,
    val isLoadingGenres: Boolean = false,
    val results: List<AnimeItem> = emptyList(),
    val isLoading: Boolean = false,
    val hasSearched: Boolean = false,
    val error: String? = null,
    val recentQueries: List<String> = emptyList(),
)

data class DetailUiState(
    val anime: AnimeItem? = null,
    val episodes: List<EpisodeItem> = emptyList(),
    val relatedAnimes: List<AnimeItem> = emptyList(),
    val nextSeason: AnimeItem? = null,
    val aniListSchedule: AniListScheduleInfo? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
)

data class RandomAnimeUiState(
    val isLoading: Boolean = false,
    val anime: AnimeItem? = null,
    val error: String? = null,
    val showDialog: Boolean = false,
)

data class PlayerLaunchRequest(
    val anime: AnimeItem,
    val episodes: List<EpisodeItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val launchId: Long = System.nanoTime(),
)

data class UpdateUiState(
    val availableUpdate: UpdateInfo? = null,
    val showDialog: Boolean = false,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val statusMessage: String? = null,
    val needsInstallPermission: Boolean = false,
    val pendingApkFile: File? = null,
)

class AppViewModel(
    private val client: AnimeUnityClient,
    private val thirdPartyHttpClient: OkHttpClient,
    private val historyRepo: HistoryRepository,
    private val favoritesRepo: FavoritesRepository,
    private val trackedRepo: TrackedNotificationsRepository,
    private val downloadRepo: DownloadRepository,
    private val settingsRepo: SettingsRepository,
    private val profileRepo: ProfileRepository,
    private val syncMetaRepo: SyncMetadataRepository,
    private val cloudSyncManager: CloudSyncManager,
    private val networkMonitor: NetworkMonitor,
    private val notificationManager: FavoriteEpisodeNotificationManager,
    private val updater: AppUpdater,
    private val cacheDir: File,
    private val savedStateHandle: SavedStateHandle,
    private val aniListScheduleClient: AniListScheduleClient? = null,
) : ViewModel() {

    companion object {
        private const val KEY_SAVED_DETAIL_ID = "saved_detail_id"
        private const val KEY_SAVED_DETAIL_TITLE = "saved_detail_title"
        private const val KEY_SAVED_DETAIL_DUB = "saved_detail_dub"
        private const val MAX_RECENT_QUERIES = 10
        private const val SEARCH_DEBOUNCE_MS = 450L
        private const val MAX_BACKUP_IMPORT_BYTES = 10 * 1024 * 1024 // 10 MB anti-OOM/ANR cap
        private const val MAX_SUITETV_IMPORT_BYTES = 20 * 1024 * 1024 // 20 MB cap for Suite TV .zip archives
        private const val MAX_SUITETV_IMPORT_GROUPS = 2500
        private const val MAX_SUITETV_ANIME_LOOKUPS = 800
        private const val HOME_STALE_REFRESH_MS = 15L * 60_000L
        private const val MAX_ONGOING_CAUGHT_UP_PROBES = 5
        private const val ONGOING_PROBE_DELAY_MS = 300L
        private const val CLOUD_SYNC_DEBOUNCE_MS = 2_500L
        private const val FOREGROUND_SYNC_COOLDOWN_MS = 90_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as AwAnimeApp
                val container: AppContainer = app.container
                AppViewModel(
                    client = container.animeUnityClient,
                    thirdPartyHttpClient = container.httpClients.externalClient,
                    historyRepo = container.historyRepository,
                    favoritesRepo = container.favoritesRepository,
                    trackedRepo = container.trackedNotificationsRepository,
                    downloadRepo = container.downloadRepository,
                    settingsRepo = container.settingsRepository,
                    profileRepo = container.profileRepository,
                    syncMetaRepo = container.syncMetadataRepository,
                    cloudSyncManager = container.cloudSyncManager,
                    networkMonitor = container.networkMonitor,
                    notificationManager = container.favoriteNotificationManager,
                    updater = container.appUpdater,
                    cacheDir = container.cacheDir,
                    savedStateHandle = createSavedStateHandle(),
                    aniListScheduleClient = container.aniListScheduleClient,
                )
            }
        }
    }

    val history: StateFlow<List<WatchHistoryEntry>> = historyRepo.history
    val favorites: StateFlow<List<AnimeItem>> = favoritesRepo.favorites
    val trackedNotificationPrefs: StateFlow<TrackedNotificationPrefs> = trackedRepo.prefs
    val downloads: StateFlow<List<DownloadEntry>> = downloadRepo.downloads
    val settings: StateFlow<AppSettings> = settingsRepo.settings
    val userProfile: StateFlow<UserProfile> = profileRepo.profile
    val isProfileLoaded: StateFlow<Boolean> = profileRepo.isLoaded
    val cloudAccountState: StateFlow<CloudAccountUiState> = cloudSyncManager.state
    val aniListSchedules: StateFlow<Map<Int, AniListScheduleInfo>> =
        aniListScheduleClient?.schedules ?: MutableStateFlow(emptyMap())

    val shareBaseUrl: String get() = client.baseUrl

    private val backupJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val homeCache = mutableMapOf<LatestFilter, List<AnimeItem>>()
    private var homeJob: Job? = null
    private var calendarJob: Job? = null
    private var searchJob: Job? = null
    private var searchDebounceJob: Job? = null
    private var genresJob: Job? = null
    private var detailJob: Job? = null
    private var detailScheduleJob: Job? = null
    private var libraryScheduleJob: Job? = null
    private var lastLibrarySchedulePrefetchMs: Long = 0L
    private var randomJob: Job? = null
    private var playbackLaunchJob: Job? = null
    private var updateJob: Job? = null
    private var favoriteCheckJob: Job? = null
    private var ongoingProbeJob: Job? = null
    private var cloudAutoSyncJob: Job? = null
    private var lastHomeSyncAtMs: Long = 0L
    private var lastForegroundCloudSyncMs: Long = 0L
    private var hasProbedOngoingThisSession: Boolean = false

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _calendarState = MutableStateFlow(CalendarUiState())
    val calendarState: StateFlow<CalendarUiState> = _calendarState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _detailState = MutableStateFlow(DetailUiState())
    val detailState: StateFlow<DetailUiState> = _detailState.asStateFlow()

    private val _randomAnimeState = MutableStateFlow(RandomAnimeUiState())
    val randomAnimeState: StateFlow<RandomAnimeUiState> = _randomAnimeState.asStateFlow()

    private val _discoveredSequels = MutableStateFlow<List<DiscoveredSequel>>(emptyList())
    val discoveredSequels: StateFlow<List<DiscoveredSequel>> = _discoveredSequels.asStateFlow()

    private val _activePlayer = MutableStateFlow<PlayerLaunchRequest?>(null)
    val activePlayer: StateFlow<PlayerLaunchRequest?> = _activePlayer.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _settingsFeedback = MutableStateFlow<String?>(null)
    val settingsFeedback: StateFlow<String?> = _settingsFeedback.asStateFlow()

    private val _isCheckingFavorites = MutableStateFlow(false)
    val isCheckingFavorites: StateFlow<Boolean> = _isCheckingFavorites.asStateFlow()

    private val _isImportingSuiteTv = MutableStateFlow(false)
    val isImportingSuiteTv: StateFlow<Boolean> = _isImportingSuiteTv.asStateFlow()

    private val _isExportingSuiteTv = MutableStateFlow(false)
    val isExportingSuiteTv: StateFlow<Boolean> = _isExportingSuiteTv.asStateFlow()

    private val _suiteTvSyncProgress = MutableStateFlow<String?>(null)
    val suiteTvSyncProgress: StateFlow<String?> = _suiteTvSyncProgress.asStateFlow()

    private val _isSubmittingBugReport = MutableStateFlow(false)
    val isSubmittingBugReport: StateFlow<Boolean> = _isSubmittingBugReport.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    init {
        loadHome(LatestFilter.ALL)
        restoreDetailIfNeeded()
        viewModelScope.launch {
            profileRepo.awaitLoaded()
            historyRepo.awaitLoaded()
            val healedRemoved = historyRepo.healLibraryDiscrepancies()
            for (removedKey in healedRemoved) {
                syncMetaRepo.recordTrackerRemoved(removedKey)
            }
            val loadedSettings = settingsRepo.awaitLoaded()
            _searchState.update { it.copy(recentQueries = loadedSettings.recentQueries) }
            notificationManager.syncPeriodicSchedule(
                enabled = loadedSettings.notifyFavoriteEpisodes,
                intervalHours = loadedSettings.notifyCheckIntervalHours,
            )
            if (loadedSettings.autoCheckUpdates) {
                checkForUpdates(manual = false)
            }
            cloudSyncManager.hydrateLastSyncTimestamp()
            if (loadedSettings.cloudAutoSyncEnabled && cloudSyncManager.isSignedIn) {
                lastForegroundCloudSyncMs = System.currentTimeMillis()
                cloudSyncManager.syncNow(manual = false)
            }
        }
    }

    fun onAppForegrounded() {
        val now = System.currentTimeMillis()
        if (!settings.value.cloudAutoSyncEnabled || !cloudSyncManager.isSignedIn) return
        if (!networkMonitor.isOnline()) return
        if (now - lastForegroundCloudSyncMs < FOREGROUND_SYNC_COOLDOWN_MS) return
        lastForegroundCloudSyncMs = now
        viewModelScope.launch {
            cloudSyncManager.syncNow(manual = false)
        }
    }

    private fun scheduleAutoCloudSync() {
        if (!settings.value.cloudAutoSyncEnabled || !cloudSyncManager.isSignedIn) return
        cloudAutoSyncJob?.cancel()
        cloudAutoSyncJob = viewModelScope.launch {
            delay(CLOUD_SYNC_DEBOUNCE_MS)
            if (settings.value.cloudAutoSyncEnabled && cloudSyncManager.isSignedIn && networkMonitor.isOnline()) {
                cloudSyncManager.syncNow(manual = false)
            }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        viewModelScope.launch {
            cloudSyncManager.signInWithGoogle(activityContext)
                .onSuccess { user ->
                    val name = user.displayName ?: user.email ?: "Account Google"
                    _settingsFeedback.value = "Accesso effettuato come $name. Sincronizzazione completata!"
                }
        }
    }

    fun signInWithEmail(email: String, password: String) {
        viewModelScope.launch {
            cloudSyncManager.signInWithEmail(email, password)
                .onSuccess { user ->
                    _settingsFeedback.value = "Accesso effettuato come ${user.email ?: "utente"}. Dati sincronizzati!"
                }
        }
    }

    fun signUpWithEmail(email: String, password: String, displayName: String) {
        viewModelScope.launch {
            cloudSyncManager.signUpWithEmail(email, password, displayName)
                .onSuccess {
                    _settingsFeedback.value = "Account creato e libreria sincronizzata sul cloud!"
                }
        }
    }

    fun sendPasswordReset(email: String) {
        viewModelScope.launch {
            cloudSyncManager.sendPasswordReset(email)
                .onSuccess {
                    _settingsFeedback.value = "Email di recupero password inviata a ${email.trim()}."
                }
                .onFailure { err ->
                    _settingsFeedback.value = err.message ?: "Impossibile inviare il recupero password."
                }
        }
    }

    fun syncCloudNow() {
        viewModelScope.launch {
            cloudSyncManager.syncNow(manual = true)
                .onSuccess { summary ->
                    _settingsFeedback.value = "$summary."
                }
        }
    }

    fun toggleCloudAutoSync(enabled: Boolean) {
        settingsRepo.update { it.copy(cloudAutoSyncEnabled = enabled) }
        if (enabled && cloudSyncManager.isSignedIn) {
            scheduleAutoCloudSync()
        }
    }

    fun signOutCloud() {
        cloudAutoSyncJob?.cancel()
        cloudSyncManager.signOut()
        _settingsFeedback.value = "Disconnesso dall'account. I tuoi dati locali restano intatti sul dispositivo."
    }

    fun deleteCloudDataOnly() {
        cloudAutoSyncJob?.cancel()
        viewModelScope.launch {
            cloudSyncManager.deleteCloudDataOnly()
                .onSuccess {
                    _settingsFeedback.value = "Dati eliminati dal Cloud. La libreria locale è rimasta intatta."
                }
        }
    }

    fun deleteAccountAndCloudData() {
        cloudAutoSyncJob?.cancel()
        viewModelScope.launch {
            cloudSyncManager.deleteAccountAndCloudData()
                .onSuccess {
                    _settingsFeedback.value = "Account Firebase e dati cloud eliminati. I dati locali restano sul dispositivo."
                }
        }
    }

    fun clearCloudError() = cloudSyncManager.clearError()

    fun scheduleCloudSyncFromPlayer() {
        scheduleAutoCloudSync()
    }

    fun completeLocalOnboarding(
        displayName: String,
        avatarPreset: AvatarPreset,
        pendingAvatarUri: Uri? = null,
        contentResolver: ContentResolver? = null,
    ) {
        viewModelScope.launch {
            val importedAvatar = if (pendingAvatarUri != null && contentResolver != null) {
                profileRepo.importCustomAvatarFromUri(contentResolver, pendingAvatarUri).getOrNull()
            } else {
                null
            }
            profileRepo.completeOnboarding(
                displayName = displayName,
                avatarPreset = avatarPreset,
                avatarUrl = importedAvatar,
            )
            profileRepo.flush()
        }
    }

    fun saveUserProfile(
        displayName: String,
        username: String,
        bio: String,
        avatarPreset: AvatarPreset,
        avatarUrl: String?,
        bannerUrl: String?,
        favoriteCharacter: FavoriteCharacterInfo?,
    ) {
        profileRepo.updateProfile(
            displayName = displayName,
            username = username,
            bio = bio,
            avatarPreset = avatarPreset,
            avatarUrl = avatarUrl,
            bannerUrl = bannerUrl,
            favoriteCharacter = favoriteCharacter,
        )
        if (displayName.isNotBlank() && cloudSyncManager.isSignedIn) {
            viewModelScope.launch {
                cloudSyncManager.updateCloudDisplayName(displayName)
            }
        }
        scheduleAutoCloudSync()
    }

    fun importCustomAvatar(
        contentResolver: ContentResolver,
        uri: Uri,
        onResult: (String?) -> Unit = {},
    ) {
        viewModelScope.launch {
            val result = profileRepo.importCustomAvatarFromUri(contentResolver, uri)
            result.onSuccess { path ->
                onResult(path)
            }.onFailure { err ->
                _settingsFeedback.value = "Impossibile importare l'immagine: ${err.message}"
                onResult(null)
            }
        }
    }

    fun setShowcaseAnimeKeys(keys: List<String>) {
        profileRepo.setShowcaseAnimeKeys(keys)
        scheduleAutoCloudSync()
    }

    fun shareProfileCard(
        context: Context,
        stats: TrackerStats,
        extendedStats: ProfileExtendedStats,
    ) {
        viewModelScope.launch {
            ProfileCardShareHelper.shareProfileCard(
                context = context,
                profile = userProfile.value,
                stats = stats,
                extendedStats = extendedStats,
            ).onFailure { err ->
                _settingsFeedback.value = "Impossibile condividere la card profilo: ${err.message}"
            }
        }
    }

    private fun restoreDetailIfNeeded() {
        val savedId = savedStateHandle.get<String>(KEY_SAVED_DETAIL_ID)?.takeIf { it.isNotBlank() } ?: return
        val savedTitle = savedStateHandle.get<String>(KEY_SAVED_DETAIL_TITLE).orEmpty().ifBlank { "Anime" }
        val savedDub = savedStateHandle.get<Boolean>(KEY_SAVED_DETAIL_DUB) ?: false
        openAnimeById(savedId, savedTitle, savedDub)
    }

    fun openAnimeById(animeId: String, title: String, isDub: Boolean, slug: String = "") {
        if (animeId.isBlank()) return
        val resolvedTitle = title.ifBlank { AnimeUnityDeepLinkParser.slugToDisplayTitle(slug) }
        openAnimeDetail(
            AnimeItem(
                id = animeId,
                slug = slug,
                title = resolvedTitle,
                isDub = isDub,
                audioLabel = if (isDub) "Italiano" else "Giapponese",
            )
        )
    }

    /**
     * Resolves an incoming AnimeUnity direct episode link (`/anime/<id>-<slug>/<videoId>`):
     * shows the detail screen immediately while fetching episodes, matches `videoId` across both
     * SUB and ITA variants if needed, and starts playback directly on the linked episode.
     */
    fun openEpisodeFromDeepLink(
        animeId: String,
        slug: String,
        videoId: String,
        isDubHint: Boolean,
    ) {
        if (animeId.isBlank()) return
        detailJob?.cancel()
        playbackLaunchJob?.cancel()

        val placeholder = AnimeItem(
            id = animeId,
            slug = slug,
            title = AnimeUnityDeepLinkParser.slugToDisplayTitle(slug),
            isDub = isDubHint,
            audioLabel = if (isDubHint) "Italiano" else "Giapponese",
        )
        savedStateHandle[KEY_SAVED_DETAIL_ID] = animeId
        savedStateHandle[KEY_SAVED_DETAIL_TITLE] = placeholder.title
        savedStateHandle[KEY_SAVED_DETAIL_DUB] = isDubHint
        _detailState.value = DetailUiState(anime = placeholder, episodes = emptyList(), isLoading = true, error = null)

        detailJob = viewModelScope.launch {
            runCatchingCancellable {
                val primaryResult = runCatchingCancellable { client.getAnimeDetailsWithRelated(animeId, isDubHint) }.getOrNull()
                val primaryAnime = primaryResult?.anime ?: placeholder
                val primaryRelated = primaryResult?.relatedAnimes.orEmpty()
                val primaryEps = client.getEpisodes(primaryAnime.id, primaryAnime.isDub)
                val primaryIdx = primaryEps.indexOfFirst { it.videoId == videoId }
                if (primaryIdx >= 0) {
                    return@runCatchingCancellable Triple(primaryAnime to primaryRelated, primaryEps, primaryIdx)
                }

                // Shared episode link may belong to the alternate language variant (SUB vs ITA)
                val altDub = !isDubHint
                val hasAltVariant = if (altDub) primaryAnime.hasDubVariant else primaryAnime.hasSubVariant
                if (hasAltVariant) {
                    val altResult = runCatchingCancellable { client.getAnimeDetailsWithRelated(primaryAnime.id, altDub) }.getOrNull()
                    val altAnime = altResult?.anime
                        ?: primaryAnime.copy(isDub = altDub, audioLabel = if (altDub) "Italiano" else "Giapponese")
                    val altRelated = altResult?.relatedAnimes ?: primaryRelated
                    val altEps = runCatchingCancellable { client.getEpisodes(altAnime.id, altDub) }
                        .getOrDefault(emptyList())
                    val altIdx = altEps.indexOfFirst { it.videoId == videoId }
                    if (altIdx >= 0) {
                        return@runCatchingCancellable Triple(altAnime to altRelated, altEps, altIdx)
                    }
                }
                Triple(primaryAnime to primaryRelated, primaryEps, -1)
            }.onSuccess { (animeAndRelated, eps, matchedIdx) ->
                val (resolvedAnime, related) = animeAndRelated
                val nextSeason = SequelTracker.findNextSeason(resolvedAnime, related)
                savedStateHandle[KEY_SAVED_DETAIL_TITLE] = resolvedAnime.title
                savedStateHandle[KEY_SAVED_DETAIL_DUB] = resolvedAnime.isDub
                historyRepo.awaitLoaded()
                historyRepo.syncKnownEpisodeAvailability(
                    uniqueKey = resolvedAnime.uniqueKey,
                    availableEpisodes = eps.size,
                    lastEpisodeNum = eps.lastOrNull()?.number,
                    authoritative = true,
                    hasEpisodeZero = eps.any { it.number.trim() == "0" },
                )
                _detailState.value = DetailUiState(
                    anime = resolvedAnime,
                    episodes = eps,
                    relatedAnimes = related,
                    nextSeason = nextSeason,
                    isLoading = false,
                    error = null,
                )
                if (matchedIdx >= 0) {
                    startPlayback(resolvedAnime, eps, matchedIdx, resumeFromHistory = true)
                }
            }.onFailure { err ->
                _detailState.value = DetailUiState(
                    anime = placeholder,
                    episodes = emptyList(),
                    isLoading = false,
                    error = err.message ?: "Impossibile aprire il link episodio AnimeUnity",
                )
            }
        }
    }

    fun loadHome(
        filter: LatestFilter = _homeState.value.selectedFilter,
        forceRefresh: Boolean = false,
        silent: Boolean = false,
    ) {
        homeJob?.cancel()
        val cached = if (!forceRefresh) homeCache[filter] else null
        if (cached != null) {
            _homeState.update {
                it.copy(
                    selectedFilter = filter,
                    items = cached,
                    isLoading = false,
                    isRefreshing = false,
                    error = null,
                    activeDomain = client.baseUrl.removePrefix("https://"),
                )
            }
            return
        }

        if (!silent) {
            _homeState.update {
                it.copy(
                    selectedFilter = filter,
                    isLoading = it.items.isEmpty() || !forceRefresh,
                    isRefreshing = forceRefresh && it.items.isNotEmpty(),
                    error = null,
                )
            }
        }
        val shouldFetchCalendar = forceRefresh || !_calendarState.value.hasLoaded
        homeJob = viewModelScope.launch {
            runCatchingCancellable {
                coroutineScope {
                    val latestDeferred = async { client.getLatestEpisodes(filter) }
                    val carouselDeferred = async {
                        runCatchingCancellable { client.getHomeCarousel(forceRefresh = forceRefresh) }
                            .getOrDefault(emptyList())
                    }
                    val calendarDeferred = async {
                        if (shouldFetchCalendar) {
                            runCatchingCancellable { client.getWeeklyCalendar() }
                                .getOrDefault(emptyList())
                        } else {
                            emptyList()
                        }
                    }
                    Triple(
                        latestDeferred.await(),
                        carouselDeferred.await(),
                        calendarDeferred.await(),
                    )
                }
            }.onSuccess { (list, carousel, calendarDays) ->
                homeCache[filter] = list
                lastHomeSyncAtMs = System.currentTimeMillis()
                historyRepo.awaitLoaded()
                val effectiveCalendarDays = calendarDays.ifEmpty { _calendarState.value.days }
                val seenKeys = historyRepo.syncAvailabilityFromFeeds(
                    animeItems = list + carousel,
                    calendarDays = effectiveCalendarDays,
                )
                if (calendarDays.isNotEmpty()) {
                    val defaultDayIdx = calendarDays.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0
                    _calendarState.update { st ->
                        st.copy(
                            days = calendarDays,
                            selectedDayIndex = if (st.hasLoaded) {
                                st.selectedDayIndex.coerceIn(0, (calendarDays.size - 1).coerceAtLeast(0))
                            } else {
                                defaultDayIdx
                            },
                            isLoading = false,
                            isRefreshing = false,
                            hasLoaded = true,
                            error = null,
                        )
                    }
                }
                val calendarAnimes = effectiveCalendarDays.flatMap { day -> day.entries.map { it.anime } }
                scanFeedForNewSeasons(list + carousel + calendarAnimes)
                probeUnmatchedOngoingHistory(seenKeys = seenKeys, force = forceRefresh)
                _homeState.update { st ->
                    st.copy(
                        selectedFilter = filter,
                        heroCarousel = if (carousel.isNotEmpty()) carousel else st.heroCarousel,
                        items = list,
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        activeDomain = client.baseUrl.removePrefix("https://"),
                    )
                }
            }.onFailure { err ->
                if (!silent) {
                    _homeState.update {
                        it.copy(
                            selectedFilter = filter,
                            isLoading = false,
                            isRefreshing = false,
                            error = err.message ?: "Errore di connessione ad AnimeUnity",
                        )
                    }
                }
            }
        }
    }

    /**
     * Silently refreshes Home & weekly calendar when returning to the app after the staleness window,
     * so long-lived backgrounded sessions pick up newly aired weekly episodes automatically.
     */
    fun refreshHomeIfStale() {
        val lastSync = lastHomeSyncAtMs
        if (lastSync <= 0L) return
        if (System.currentTimeMillis() - lastSync < HOME_STALE_REFRESH_MS) return
        if (homeJob?.isActive == true) return
        loadHome(filter = _homeState.value.selectedFilter, forceRefresh = true, silent = true)
    }

    /**
     * Gently checks caught-up ongoing history entries that did not appear in latest-episodes or
     * the weekly calendar (e.g. an ongoing anime whose final episode just aired and left /api/calendar).
     */
    private fun probeUnmatchedOngoingHistory(seenKeys: Set<String>, force: Boolean) {
        if (!force && hasProbedOngoingThisSession) return
        if (ongoingProbeJob?.isActive == true) return
        hasProbedOngoingThisSession = true

        ongoingProbeJob = viewModelScope.launch {
            val entries = historyRepo.awaitLoaded()
            val candidates = entries
                .filter { entry ->
                    entry.completed &&
                        !entry.hiddenFromContinueWatching &&
                        entry.isCaughtUp &&
                        entry.uniqueKey !in seenKeys &&
                        entry.anime.id.isNotBlank() &&
                        !entry.anime.type.equals("Movie", ignoreCase = true) &&
                        (
                            entry.anime.animeStatus == AnimeStatus.ONGOING ||
                                (
                                    entry.anime.animeStatus != AnimeStatus.COMPLETED &&
                                        entry.anime.totalEpisodes != null &&
                                        entry.anime.releasedEpisodes in 1 until entry.anime.totalEpisodes
                                    )
                            )
                }
                .take(MAX_ONGOING_CAUGHT_UP_PROBES)
            if (candidates.isEmpty()) return@launch

            for ((idx, entry) in candidates.withIndex()) {
                if (idx > 0) delay(ONGOING_PROBE_DELAY_MS)
                try {
                    val fresh = client.getAnimeDetails(entry.anime.id, entry.anime.isDub)
                    historyRepo.syncAvailabilityFromFeeds(animeItems = listOf(fresh))
                } catch (_: RateLimitedException) {
                    break
                } catch (_: IOException) {
                    // Best-effort probe; keep going or skip on transient failure
                }
            }
        }
    }

    fun ensureCalendarLoaded() {
        val st = _calendarState.value
        if (st.hasLoaded || st.isLoading) return
        loadCalendar(forceRefresh = false)
    }

    fun loadCalendar(forceRefresh: Boolean = false) {
        calendarJob?.cancel()
        _calendarState.update {
            it.copy(
                isLoading = it.days.isEmpty() || !forceRefresh,
                isRefreshing = forceRefresh && it.days.isNotEmpty(),
                error = null,
            )
        }
        calendarJob = viewModelScope.launch {
            runCatchingCancellable { client.getWeeklyCalendar() }
                .onSuccess { days ->
                    historyRepo.awaitLoaded()
                    historyRepo.syncAvailabilityFromFeeds(calendarDays = days)
                    val allEntries = days.flatMap { it.entries }
                    scanFeedForNewSeasons(allEntries.map { it.anime })

                    val defaultDayIdx = days.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0
                    _calendarState.update { st ->
                        st.copy(
                            days = days,
                            selectedDayIndex = if (st.hasLoaded) {
                                st.selectedDayIndex.coerceIn(0, (days.size - 1).coerceAtLeast(0))
                            } else {
                                defaultDayIdx
                            },
                            isLoading = false,
                            isRefreshing = false,
                            hasLoaded = true,
                            error = null,
                        )
                    }
                }
                .onFailure { err ->
                    _calendarState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = err.message ?: "Impossibile caricare il calendario uscite",
                        )
                    }
                }
        }
    }

    /**
     * Checks live feed items against the user's library (Favorites + History): if a newer season
     * of a franchise the user watched/saved appears (e.g. Solo Leveling S3), it is automatically
     * saved to Favorites, enabled for notifications, and surfaced via the discovered-sequels banner.
     */
    private suspend fun scanFeedForNewSeasons(feedCandidates: List<AnimeItem>) {
        if (feedCandidates.isEmpty()) return
        val favs = favoritesRepo.awaitLoaded()
        val hist = historyRepo.awaitLoaded()
        val prefs = trackedRepo.awaitLoaded()

        val userLibraryByKey = LinkedHashMap<String, AnimeItem>()
        for (fav in favs) userLibraryByKey[fav.uniqueKey] = fav
        for (h in hist) userLibraryByKey.putIfAbsent(h.uniqueKey, h.anime)
        if (userLibraryByKey.isEmpty()) return

        val found = SequelTracker.detectNewSeasonsInFeed(
            userLibrary = userLibraryByKey.values.toList(),
            feedCandidates = feedCandidates,
            knownUserKeys = userLibraryByKey.keys,
            alreadyDiscoveredKeys = prefs.discoveredSequelKeys,
        )
        if (found.isEmpty()) return

        for (seq in found) {
            if (!favoritesRepo.isFavorite(seq.newSeason.uniqueKey)) {
                favoritesRepo.toggleFavorite(seq.newSeason)
                syncMetaRepo.recordFavoriteToggled(seq.newSeason.uniqueKey, isFavorite = true)
            }
            trackedRepo.setAnimeNotificationEnabled(seq.newSeason.uniqueKey, enabled = true)
            syncMetaRepo.recordNotifToggled(seq.newSeason.uniqueKey, enabled = true)
            trackedRepo.markSequelDiscovered(seq.newSeason.uniqueKey)
            notificationManager.recordKnownEpisodeCount(seq.newSeason, seq.newSeason.releasedEpisodes)
        }
        scheduleAutoCloudSync()
        _discoveredSequels.update { existing ->
            val existingKeys = existing.map { it.newSeason.uniqueKey }.toSet()
            existing + found.filter { it.newSeason.uniqueKey !in existingKeys }
        }
    }

    fun dismissDiscoveredSequel(uniqueKey: String) {
        _discoveredSequels.update { list -> list.filterNot { it.newSeason.uniqueKey == uniqueKey } }
    }

    fun selectCalendarDay(index: Int) {
        _calendarState.update { st ->
            st.copy(selectedDayIndex = index.coerceIn(0, (st.days.size - 1).coerceAtLeast(0)))
        }
    }

    fun setCalendarFilter(filter: CalendarFilter) {
        _calendarState.update { it.copy(filter = filter) }
    }

    fun toggleAnimeNotification(anime: AnimeItem) {
        val favKeys = favorites.value.map { it.uniqueKey }.toSet()
        val watchingKeys = history.value.map { it.uniqueKey }.toSet()
        val currentlyEnabled = trackedRepo.isEnabledForAnime(anime.uniqueKey, favKeys, watchingKeys)
        val nextEnabled = !currentlyEnabled
        trackedRepo.setAnimeNotificationEnabled(anime.uniqueKey, nextEnabled)
        syncMetaRepo.recordNotifToggled(anime.uniqueKey, nextEnabled)
        if (nextEnabled) {
            // Ensure anime tracked via bell from Calendar/Detail is also retained in Favorites so
            // background notification worker and personalized Calendar always include it.
            if (anime.uniqueKey !in favKeys && anime.uniqueKey !in watchingKeys) {
                favoritesRepo.toggleFavorite(anime)
                syncMetaRepo.recordFavoriteToggled(anime.uniqueKey, isFavorite = true)
            }
            val loadedEpCount = if (_detailState.value.anime?.uniqueKey == anime.uniqueKey) {
                _detailState.value.episodes.size
            } else {
                0
            }
            notificationManager.recordKnownEpisodeCount(anime, maxOf(loadedEpCount, anime.releasedEpisodes))
        }
        scheduleAutoCloudSync()
    }

    fun ensureGenresLoaded() {
        val st = _searchState.value
        if (st.genres.isNotEmpty() || st.isLoadingGenres) return
        genresJob?.cancel()
        _searchState.update { it.copy(isLoadingGenres = true) }
        genresJob = viewModelScope.launch {
            runCatchingCancellable { client.getGenres() }
                .onSuccess { list ->
                    _searchState.update { it.copy(genres = list, isLoadingGenres = false) }
                }
                .onFailure {
                    _searchState.update { it.copy(isLoadingGenres = false) }
                }
        }
    }

    fun updateSearchQuery(newQuery: String) {
        searchDebounceJob?.cancel()
        _searchState.update { it.copy(query = newQuery) }
        val trimmed = newQuery.trim()
        val st = _searchState.value
        if (trimmed.isEmpty() && st.selectedGenreId == null && st.typeFilter == SearchTypeFilter.ALL) {
            searchJob?.cancel()
            _searchState.update {
                it.copy(
                    hasSearched = false,
                    results = emptyList(),
                    error = null,
                    expandedAliasHint = null,
                    isLoading = false,
                )
            }
            return
        }
        if (trimmed.length >= 3) {
            searchDebounceJob = viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                performSearch(rawQuery = trimmed, saveToRecent = false)
            }
        } else if (trimmed.isEmpty() && (st.selectedGenreId != null || st.typeFilter != SearchTypeFilter.ALL)) {
            performSearch(rawQuery = "", saveToRecent = false)
        }
    }

    fun setSearchFilter(filter: SearchFilter) {
        _searchState.update { it.copy(filter = filter) }
    }

    fun selectSearchGenre(genreId: Int?) {
        val nextGenre = if (_searchState.value.selectedGenreId == genreId) null else genreId
        _searchState.update { it.copy(selectedGenreId = nextGenre) }
        val st = _searchState.value
        if (nextGenre != null || st.query.isNotBlank() || st.typeFilter != SearchTypeFilter.ALL) {
            performSearch(rawQuery = st.query, saveToRecent = false)
        } else {
            searchJob?.cancel()
            _searchState.update {
                it.copy(hasSearched = false, results = emptyList(), error = null, isLoading = false)
            }
        }
    }

    fun setSearchTypeFilter(typeFilter: SearchTypeFilter) {
        _searchState.update { it.copy(typeFilter = typeFilter) }
        val st = _searchState.value
        if (typeFilter != SearchTypeFilter.ALL || st.selectedGenreId != null || st.query.isNotBlank()) {
            performSearch(rawQuery = st.query, saveToRecent = false)
        } else {
            searchJob?.cancel()
            _searchState.update {
                it.copy(hasSearched = false, results = emptyList(), error = null, isLoading = false)
            }
        }
    }

    fun setSearchSortOrder(order: SearchSortOrder) {
        val prev = _searchState.value
        val activeQuery = prev.expandedAliasHint ?: prev.query
        val resorted = SearchUtils.sortByUserOrder(prev.results, activeQuery, order)
        _searchState.update { it.copy(sortOrder = order, results = resorted) }

        // If browsing archive by genre/type with no text query and selecting SCORE, fetch server-side top rated
        if (order == SearchSortOrder.SCORE &&
            prev.query.isBlank() &&
            (prev.selectedGenreId != null || prev.typeFilter != SearchTypeFilter.ALL)
        ) {
            performSearch(rawQuery = "", saveToRecent = false)
        }
    }

    fun clearSearchFilters() {
        searchDebounceJob?.cancel()
        val currentQuery = _searchState.value.query.trim()
        _searchState.update {
            it.copy(
                filter = SearchFilter.ALL,
                typeFilter = SearchTypeFilter.ALL,
                sortOrder = SearchSortOrder.CHRONOLOGICAL,
                selectedGenreId = null,
            )
        }
        if (currentQuery.isNotEmpty()) {
            performSearch(rawQuery = currentQuery, saveToRecent = false)
        } else {
            searchJob?.cancel()
            _searchState.update {
                it.copy(hasSearched = false, results = emptyList(), error = null, isLoading = false, expandedAliasHint = null)
            }
        }
    }

    fun clearRecentQueries() {
        settingsRepo.update { it.copy(recentQueries = emptyList()) }
        _searchState.update { it.copy(recentQueries = emptyList()) }
    }

    fun performSearch(rawQuery: String = _searchState.value.query, saveToRecent: Boolean = true) {
        searchDebounceJob?.cancel()
        val q = rawQuery.trim()
        val st = _searchState.value
        val hasArchiveFilters = st.selectedGenreId != null || st.typeFilter != SearchTypeFilter.ALL
        if (q.isEmpty() && !hasArchiveFilters) return

        searchJob?.cancel()
        val expanded = if (q.isNotEmpty()) SearchUtils.expandQueryAlias(q) else ""
        val aliasHint = if (q.isNotEmpty() && !expanded.equals(q, ignoreCase = true)) expanded else null

        val updatedRecent = if (saveToRecent && q.length >= 2) {
            (listOf(q) + st.recentQueries.filterNot { it.equals(q, ignoreCase = true) })
                .take(MAX_RECENT_QUERIES)
                .also { recent -> settingsRepo.update { it.copy(recentQueries = recent) } }
        } else {
            st.recentQueries
        }

        _searchState.update { cur ->
            cur.copy(
                query = q,
                expandedAliasHint = aliasHint,
                isLoading = true,
                hasSearched = true,
                error = null,
                recentQueries = updatedRecent,
            )
        }
        val genreId = st.selectedGenreId
        val typeFilter = st.typeFilter
        val sortOrder = st.sortOrder
        searchJob = viewModelScope.launch {
            runCatchingCancellable {
                val rawList = if (genreId != null || typeFilter != SearchTypeFilter.ALL || q.isEmpty()) {
                    client.browseArchive(
                        query = q,
                        genreId = genreId,
                        typeFilter = typeFilter,
                        sortByScore = (sortOrder == SearchSortOrder.SCORE),
                    )
                } else {
                    client.search(q)
                }
                val latestSort = _searchState.value.sortOrder
                SearchUtils.sortByUserOrder(rawList, expanded.ifEmpty { q }, latestSort)
            }.onSuccess { list ->
                _searchState.update { it.copy(results = list, isLoading = false, error = null) }
            }.onFailure { err ->
                _searchState.update {
                    it.copy(
                        results = emptyList(),
                        isLoading = false,
                        error = err.message ?: "Errore durante la ricerca",
                    )
                }
            }
        }
    }

    fun pickRandomAnime() {
        randomJob?.cancel()
        val previousKey = _randomAnimeState.value.anime?.uniqueKey
        _randomAnimeState.update {
            it.copy(
                isLoading = true,
                error = null,
                showDialog = true,
            )
        }
        randomJob = viewModelScope.launch {
            runCatchingCancellable {
                val excludeKeys = buildSet {
                    history.value.filter { it.isCaughtUp }.forEach { add(it.uniqueKey) }
                    if (previousKey != null) add(previousKey)
                }
                client.getRandomAnime(excludeUniqueKeys = excludeKeys)
            }.onSuccess { picked ->
                _randomAnimeState.value = RandomAnimeUiState(
                    isLoading = false,
                    anime = picked,
                    error = null,
                    showDialog = true,
                )
            }.onFailure { err ->
                _randomAnimeState.update {
                    it.copy(
                        isLoading = false,
                        error = err.message ?: "Impossibile pescare un anime casuale",
                        showDialog = true,
                    )
                }
            }
        }
    }

    fun dismissRandomAnimeDialog() {
        randomJob?.cancel()
        _randomAnimeState.update { it.copy(showDialog = false, isLoading = false, error = null) }
    }

    fun openAnimeDetail(anime: AnimeItem) {
        detailJob?.cancel()
        savedStateHandle[KEY_SAVED_DETAIL_ID] = anime.id
        savedStateHandle[KEY_SAVED_DETAIL_TITLE] = anime.title
        savedStateHandle[KEY_SAVED_DETAIL_DUB] = anime.isDub
        _detailState.value = DetailUiState(anime = anime, episodes = emptyList(), isLoading = true, error = null)

        detailJob = viewModelScope.launch {
            runCatchingCancellable {
                val detailResult = runCatchingCancellable { client.getAnimeDetailsWithRelated(anime.id, anime.isDub) }
                val detailError = detailResult.exceptionOrNull()
                if (detailError is OfflineException) throw detailError
                val resolved = detailResult.getOrNull()
                val fullAnime = resolved?.anime ?: anime
                val related = resolved?.relatedAnimes.orEmpty()
                val eps = client.getEpisodes(fullAnime.id, fullAnime.isDub)
                Triple(fullAnime, related, eps)
            }.onSuccess { (fullAnime, related, eps) ->
                if (favoritesRepo.isFavorite(fullAnime.uniqueKey)) {
                    notificationManager.recordKnownEpisodeCount(fullAnime, eps.size)
                }
                historyRepo.awaitLoaded()
                historyRepo.syncKnownEpisodeAvailability(
                    uniqueKey = fullAnime.uniqueKey,
                    availableEpisodes = eps.size,
                    lastEpisodeNum = eps.lastOrNull()?.number,
                    authoritative = true,
                    hasEpisodeZero = eps.any { it.number.trim() == "0" },
                    freshStatus = fullAnime.status,
                    freshTotalEpisodes = fullAnime.totalEpisodes,
                )
                val nextSeason = SequelTracker.findNextSeason(fullAnime, related)

                // If user already finished this season and a next season exists, auto-save it once!
                val currentHistory = historyRepo.getEntry(fullAnime.uniqueKey)
                if (currentHistory?.isCaughtUp == true && nextSeason != null) {
                    val prefs = trackedRepo.awaitLoaded()
                    val alreadyKnown = favoritesRepo.isFavorite(nextSeason.uniqueKey) ||
                        historyRepo.getEntry(nextSeason.uniqueKey) != null ||
                        nextSeason.uniqueKey in prefs.discoveredSequelKeys
                    if (!alreadyKnown) {
                        favoritesRepo.toggleFavorite(nextSeason)
                        trackedRepo.setAnimeNotificationEnabled(nextSeason.uniqueKey, enabled = true)
                        trackedRepo.markSequelDiscovered(nextSeason.uniqueKey)
                        notificationManager.recordKnownEpisodeCount(nextSeason, nextSeason.releasedEpisodes)
                    }
                }

                val cachedSchedule = aniListScheduleClient?.let {
                    AniListScheduleClient.lookup(aniListSchedules.value, fullAnime)
                }
                _detailState.value = DetailUiState(
                    anime = fullAnime,
                    episodes = eps,
                    relatedAnimes = related,
                    nextSeason = nextSeason,
                    aniListSchedule = cachedSchedule,
                    isLoading = false,
                    error = null,
                )
                fetchDetailAniListSchedule(fullAnime, eps)
            }.onFailure { err ->
                val offlineEps = findCompletedOfflineEpisodes(anime.id, anime.isDub)
                if (offlineEps.isNotEmpty()) {
                    _detailState.value = DetailUiState(
                        anime = anime,
                        episodes = offlineEps,
                        isLoading = false,
                        error = null,
                    )
                } else {
                    _detailState.value = DetailUiState(
                        anime = anime,
                        episodes = emptyList(),
                        isLoading = false,
                        error = err.message ?: "Impossibile caricare la scheda anime",
                    )
                }
            }
        }
    }

    private fun findCompletedOfflineEpisodes(animeId: String, isDub: Boolean): List<EpisodeItem> {
        return downloadRepo.downloads.value
            .filter { it.animeId == animeId && it.isDub == isDub && it.status == DownloadStatus.COMPLETED }
            .sortedWith(compareBy { SearchUtils.episodeSortKey(it.episodeNum) })
            .map {
                EpisodeItem(
                    number = it.episodeNum,
                    videoId = it.videoId,
                    language = if (it.isDub) "ita" else "jpn",
                )
            }
    }

    fun switchDetailLanguage(wantDub: Boolean) {
        val current = _detailState.value.anime ?: return
        if (current.isDub == wantDub) return
        val baseTitle = SearchUtils.stripDubTags(current.title)
        val switched = current.copy(
            title = if (wantDub) "$baseTitle (ITA)" else baseTitle,
            isDub = wantDub,
            audioLabel = if (wantDub) "Italiano" else "Giapponese",
        )
        openAnimeDetail(switched)
    }

    fun closeDetail() {
        detailJob?.cancel()
        detailScheduleJob?.cancel()
        savedStateHandle.remove<String>(KEY_SAVED_DETAIL_ID)
        savedStateHandle.remove<String>(KEY_SAVED_DETAIL_TITLE)
        savedStateHandle.remove<Boolean>(KEY_SAVED_DETAIL_DUB)
        _detailState.value = DetailUiState()
    }

    private fun fetchDetailAniListSchedule(anime: AnimeItem, loadedEpisodes: List<EpisodeItem>) {
        val scheduleClient = aniListScheduleClient ?: return
        if (anime.anilistId <= 0 && anime.malId <= 0) return
        if (!networkMonitor.isOnline()) return

        detailScheduleJob?.cancel()
        detailScheduleJob = viewModelScope.launch {
            val info = runCatchingCancellable {
                scheduleClient.fetchSingleSchedule(anime)
            }.getOrNull() ?: return@launch

            if (_detailState.value.anime?.uniqueKey == anime.uniqueKey) {
                _detailState.update { it.copy(aniListSchedule = info) }
            }

            // If AnimeUnity still says "In corso" after a season concluded on AniList, sync finished status.
            val freshStatus = scheduleClient.buildStatusFromAniList(info)
            if (info.status == "FINISHED" &&
                freshStatus != null &&
                anime.animeStatus == AnimeStatus.ONGOING &&
                loadedEpisodes.isNotEmpty()
            ) {
                val alEps = info.episodes
                val lastEpInt = loadedEpisodes.lastOrNull()?.number?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull()
                if (alEps == null || (lastEpInt != null && lastEpInt >= alEps)) {
                    historyRepo.syncKnownEpisodeAvailability(
                        uniqueKey = anime.uniqueKey,
                        availableEpisodes = loadedEpisodes.size,
                        lastEpisodeNum = loadedEpisodes.lastOrNull()?.number,
                        authoritative = true,
                        hasEpisodeZero = loadedEpisodes.any { it.number.trim() == "0" },
                        freshStatus = freshStatus,
                        freshTotalEpisodes = alEps ?: anime.totalEpisodes,
                    )
                }
            }
        }
    }

    fun prefetchLibraryAniListSchedules() {
        val scheduleClient = aniListScheduleClient ?: return
        if (!networkMonitor.isOnline()) return
        val now = System.currentTimeMillis()
        if (now - lastLibrarySchedulePrefetchMs < 10L * 60_000L) return
        if (libraryScheduleJob?.isActive == true) return
        lastLibrarySchedulePrefetchMs = now

        libraryScheduleJob = viewModelScope.launch {
            val hist = historyRepo.awaitLoaded()
            val favs = favoritesRepo.awaitLoaded()
            val prioritized = buildList {
                // 1) Ongoing / watching / waiting-for-episode shows first
                hist.filter { it.effectiveTrackerStatus == TrackerStatus.WATCHING }
                    .sortedByDescending { it.continueWatchingSortKey }
                    .forEach { add(it.anime) }
                // 2) Recent completed shows (to detect announced sequels & countdowns)
                hist.filter { it.effectiveTrackerStatus == TrackerStatus.COMPLETED }
                    .sortedByDescending { maxOf(it.updatedAt, it.statusUpdatedAt) }
                    .forEach { add(it.anime) }
                // 3) Plan-to-watch / favorites
                favs.forEach { add(it) }
                hist.filter {
                    it.effectiveTrackerStatus == TrackerStatus.PLAN_TO_WATCH ||
                        it.effectiveTrackerStatus == TrackerStatus.ON_HOLD
                }.forEach { add(it.anime) }
            }.distinctBy { it.uniqueKey }
            if (prioritized.isNotEmpty()) {
                runCatchingCancellable {
                    scheduleClient.prefetchSchedules(prioritized, maxLookups = 80)
                }
            }
        }
    }

    fun toggleFavorite(anime: AnimeItem) {
        val wasFav = favoritesRepo.isFavorite(anime.uniqueKey)
        favoritesRepo.toggleFavorite(anime)
        syncMetaRepo.recordFavoriteToggled(anime.uniqueKey, isFavorite = !wasFav)
        if (!wasFav) {
            val loadedEpCount = if (_detailState.value.anime?.uniqueKey == anime.uniqueKey) {
                _detailState.value.episodes.size
            } else {
                0
            }
            notificationManager.recordKnownEpisodeCount(anime, maxOf(loadedEpCount, anime.releasedEpisodes))
        }
        scheduleAutoCloudSync()
    }

    fun removeFavorite(uniqueKey: String) {
        favoritesRepo.remove(uniqueKey)
        syncMetaRepo.recordFavoriteToggled(uniqueKey, isFavorite = false)
        scheduleAutoCloudSync()
    }

    fun removeHistory(uniqueKey: String) {
        historyRepo.remove(uniqueKey)
        syncMetaRepo.recordTrackerRemoved(uniqueKey)
        scheduleAutoCloudSync()
    }

    fun removeFromTracker(uniqueKey: String) {
        historyRepo.remove(uniqueKey)
        favoritesRepo.remove(uniqueKey)
        syncMetaRepo.recordTrackerRemoved(uniqueKey)
        scheduleAutoCloudSync()
    }

    fun hideFromContinueWatching(uniqueKey: String) {
        historyRepo.hideFromContinueWatching(uniqueKey)
        syncMetaRepo.recordTrackerActive(uniqueKey)
        scheduleAutoCloudSync()
    }

    fun setAnimeTrackerStatus(
        anime: AnimeItem,
        status: TrackerStatus?,
        loadedEpisodes: List<EpisodeItem> = emptyList(),
    ) {
        historyRepo.setTrackerStatus(anime = anime, status = status, loadedEpisodes = loadedEpisodes)
        syncMetaRepo.recordTrackerActive(anime.uniqueKey)
        scheduleAutoCloudSync()
    }

    fun saveAnimeTrackerMetadata(
        anime: AnimeItem,
        rating: Int?,
        rewatchCount: Int,
        note: String,
    ) {
        historyRepo.updateTrackerMetadata(
            anime = anime,
            userRating = rating,
            rewatchCount = rewatchCount,
            personalNote = note,
        )
        syncMetaRepo.recordTrackerActive(anime.uniqueKey)
        scheduleAutoCloudSync()
    }

    fun toggleEpisodeWatched(
        anime: AnimeItem,
        episode: EpisodeItem,
        watched: Boolean,
        allEpisodes: List<EpisodeItem>,
    ) {
        historyRepo.setEpisodeWatched(
            anime = anime,
            episode = episode,
            watched = watched,
            totalLoadedEpisodes = allEpisodes,
        )
        syncMetaRepo.recordTrackerActive(anime.uniqueKey)
        scheduleAutoCloudSync()
    }

    fun markEpisodesWatchedUpTo(
        anime: AnimeItem,
        episodes: List<EpisodeItem>,
        index: Int,
    ) {
        historyRepo.markEpisodesWatchedUpTo(
            anime = anime,
            episodes = episodes,
            upToIndexInclusive = index,
        )
        syncMetaRepo.recordTrackerActive(anime.uniqueKey)
        scheduleAutoCloudSync()
    }

    fun markAllSeasonWatched(anime: AnimeItem, episodes: List<EpisodeItem>) {
        if (episodes.isNotEmpty()) {
            historyRepo.setTrackerStatus(
                anime = anime,
                status = TrackerStatus.COMPLETED,
                loadedEpisodes = episodes,
            )
        } else {
            historyRepo.setTrackerStatus(anime = anime, status = TrackerStatus.COMPLETED)
        }
        syncMetaRepo.recordTrackerActive(anime.uniqueKey)
        scheduleAutoCloudSync()
    }

    fun clearAnimeWatchedEpisodes(anime: AnimeItem) {
        historyRepo.clearWatchedEpisodes(anime = anime, keepInWatchlist = true)
        syncMetaRepo.recordTrackerActive(anime.uniqueKey)
        scheduleAutoCloudSync()
    }

    fun incrementEpisodeFromTracker(anime: AnimeItem): String? {
        val next = historyRepo.incrementNextEpisodeWatched(anime = anime)
        if (next != null) {
            syncMetaRepo.recordTrackerActive(anime.uniqueKey)
            scheduleAutoCloudSync()
        }
        return next
    }

    fun enqueueDownload(anime: AnimeItem, episode: EpisodeItem) = downloadRepo.enqueueDownload(anime, episode)
    fun retryDownload(entry: DownloadEntry) = downloadRepo.retryDownload(entry)
    fun cancelDownload(key: String) = downloadRepo.cancelDownload(key)
    fun deleteDownload(key: String) = downloadRepo.deleteDownload(key)

    fun startPlayback(
        anime: AnimeItem,
        episodes: List<EpisodeItem>,
        episodeIndex: Int,
        resumeFromHistory: Boolean = true,
    ) {
        if (episodes.isEmpty()) return
        val safeIdx = episodeIndex.coerceIn(0, episodes.lastIndex)
        val ep = episodes[safeIdx]
        val saved = if (resumeFromHistory) {
            historyRepo.getEpisodeProgress(anime.uniqueKey, ep.number)
        } else {
            null
        }
        val startMs = if (saved != null && !saved.completed) saved.positionMs else 0L
        _activePlayer.value = PlayerLaunchRequest(
            anime = anime,
            episodes = episodes,
            startIndex = safeIdx,
            startPositionMs = startMs,
        )
    }

    fun quickWatchAnime(anime: AnimeItem) {
        playbackLaunchJob?.cancel()
        playbackLaunchJob = viewModelScope.launch {
            val fullAnime = runCatchingCancellable { client.getAnimeDetails(anime.id, anime.isDub) }
                .getOrDefault(anime)
            val eps = runCatchingCancellable { client.getEpisodes(fullAnime.id, fullAnime.isDub) }
                .getOrDefault(emptyList())
            val resumeTarget = resolveResumeTarget(eps, historyRepo.getEntry(fullAnime.uniqueKey))
            if (resumeTarget != null) {
                startPlayback(fullAnime, eps, resumeTarget.episodeIndex, resumeFromHistory = true)
            } else {
                openAnimeDetail(fullAnime)
            }
        }
    }

    fun resumeFromHistory(entry: WatchHistoryEntry) {
        playbackLaunchJob?.cancel()
        playbackLaunchJob = viewModelScope.launch {
            val fullAnime = if (entry.anime.malId == 0) {
                runCatchingCancellable { client.getAnimeDetails(entry.anime.id, entry.anime.isDub) }
                    .getOrDefault(entry.anime)
            } else {
                entry.anime
            }
            val remoteEps = runCatchingCancellable { client.getEpisodes(fullAnime.id, fullAnime.isDub) }
                .getOrNull()
            if (!remoteEps.isNullOrEmpty()) {
                historyRepo.syncKnownEpisodeAvailability(
                    uniqueKey = fullAnime.uniqueKey,
                    availableEpisodes = remoteEps.size,
                    lastEpisodeNum = remoteEps.lastOrNull()?.number,
                    authoritative = true,
                    hasEpisodeZero = remoteEps.any { it.number.trim() == "0" },
                )
            }
            val loadedEps = remoteEps?.takeIf { it.isNotEmpty() } ?: run {
                val offline = findCompletedOfflineEpisodes(fullAnime.id, fullAnime.isDub)
                offline.ifEmpty {
                    listOf(
                        EpisodeItem(
                            number = entry.currentEpisodeNum,
                            videoId = entry.currentVideoId,
                            language = if (fullAnime.isDub) "ita" else "jpn",
                        )
                    )
                }
            }
            val latestEntry = historyRepo.getEntry(fullAnime.uniqueKey) ?: entry
            val target = resolveResumeTarget(loadedEps, latestEntry) ?: return@launch
            _activePlayer.value = PlayerLaunchRequest(
                anime = fullAnime,
                episodes = loadedEps,
                startIndex = target.episodeIndex,
                startPositionMs = target.startPositionMs,
            )
        }
    }

    fun playDownloadedEpisode(entry: DownloadEntry) {
        val anime = historyRepo.getEntry("${entry.animeId}_${if (entry.isDub) "ita" else "sub"}")?.anime
            ?: AnimeItem(
                id = entry.animeId,
                title = entry.animeTitle,
                posterUrl = entry.posterUrl,
                isDub = entry.isDub,
                audioLabel = if (entry.isDub) "Italiano" else "Giapponese",
            )
        val eps = findCompletedOfflineEpisodes(entry.animeId, entry.isDub).ifEmpty {
            listOf(EpisodeItem(number = entry.episodeNum, videoId = entry.videoId))
        }
        val idx = eps.indexOfFirst { it.number == entry.episodeNum }.coerceAtLeast(0)
        startPlayback(anime, eps, idx, resumeFromHistory = true)
    }

    fun closePlayer() {
        val closingKey = _activePlayer.value?.anime?.uniqueKey
        _activePlayer.value = null
        viewModelScope.launch { historyRepo.flush() }
        if (closingKey != null) {
            syncMetaRepo.recordTrackerActive(closingKey)
        }
        scheduleAutoCloudSync()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            _cacheSizeBytes.value = withContext(Dispatchers.IO) { computeDirBytes(cacheDir) }
        }
    }

    fun hasNotificationPermission(): Boolean = notificationManager.hasNotificationPermission()

    fun setFavoriteNotificationsEnabled(enabled: Boolean) {
        val interval = settings.value.notifyCheckIntervalHours
        settingsRepo.update { it.copy(notifyFavoriteEpisodes = enabled) }
        syncMetaRepo.recordPortablePrefsUpdated()
        scheduleAutoCloudSync()
        notificationManager.syncPeriodicSchedule(enabled = enabled, intervalHours = interval)
        _settingsFeedback.value = if (enabled) {
            "Notifiche anime seguiti attive (controllo automatico ogni ${interval}h + rilevamento nuove stagioni)."
        } else {
            "Notifiche nuovi episodi e nuove stagioni disattivate."
        }
    }

    fun checkFavoriteEpisodesNow() {
        if (_isCheckingFavorites.value) return
        favoriteCheckJob?.cancel()
        favoriteCheckJob = viewModelScope.launch {
            _isCheckingFavorites.value = true
            runCatchingCancellable {
                notificationManager.checkFavoritesForNewEpisodes(
                    respectSettingToggle = false,
                    postNotifications = true,
                )
            }.onSuccess { summary ->
                if (summary.discoveredSequels.isNotEmpty()) {
                    _discoveredSequels.update { existing ->
                        val existingKeys = existing.map { it.newSeason.uniqueKey }.toSet()
                        existing + summary.discoveredSequels.filter { it.newSeason.uniqueKey !in existingKeys }
                    }
                }
                _settingsFeedback.value = when {
                    summary.monitoredCount == 0 && summary.discoveredSequels.isEmpty() ->
                        "Segna almeno un anime con la campanella 🔔 (o nei Preferiti) per ricevere avvisi."
                    summary.episodeAlerts.isNotEmpty() || summary.discoveredSequels.isNotEmpty() -> {
                        val parts = buildList {
                            if (summary.episodeAlerts.isNotEmpty()) {
                                val names = summary.episodeAlerts.take(2)
                                    .joinToString(", ") { "${it.anime.title} (Ep. ${it.episodeLabel})" }
                                val extra = if (summary.episodeAlerts.size > 2) " + altri ${summary.episodeAlerts.size - 2}" else ""
                                add("${summary.episodeAlerts.size} nuovi episodi: $names$extra")
                            }
                            if (summary.discoveredSequels.isNotEmpty()) {
                                val seqNames = summary.discoveredSequels.take(2).joinToString(", ") { it.newSeason.title }
                                add("${summary.discoveredSequels.size} nuove stagioni salvate: $seqNames")
                            }
                        }
                        "Trovati " + parts.joinToString(" • ")
                    }
                    else -> "Nessun nuovo episodio per i tuoi ${summary.monitoredCount} anime monitorati (baseline aggiornata)."
                }
            }.onFailure { err ->
                _settingsFeedback.value = "Errore controllo notifiche: ${err.message ?: "rete non disponibile"}"
            }
            _isCheckingFavorites.value = false
        }
    }

    fun clearSettingsFeedback() {
        _settingsFeedback.value = null
    }

    fun openAnimeInSuiteTv(context: Context, anime: AnimeItem) {
        viewModelScope.launch {
            val enriched = if (anime.anilistId == 0 && anime.malId == 0 && anime.id.isNotBlank()) {
                runCatchingCancellable { client.getAnimeDetails(anime.id, anime.isDub) }
                    .getOrDefault(anime)
            } else {
                anime
            }
            val target = runCatchingCancellable {
                SuiteTvIntegration.resolveSuiteTvTarget(thirdPartyHttpClient, enriched)
            }.getOrNull()
            SuiteTvIntegration.openAnimeInSuiteTv(context, enriched, target)
        }
    }

    fun submitBugReport(
        kind: ReportKind,
        title: String,
        description: String,
        onFinished: (Boolean) -> Unit,
    ) {
        if (_isSubmittingBugReport.value) return
        viewModelScope.launch {
            _isSubmittingBugReport.value = true
            val result = runCatchingCancellable {
                BugReportHelper.submitAnonymousReport(
                    httpClient = thirdPartyHttpClient,
                    kind = kind,
                    title = title,
                    description = description,
                    activeDomain = _homeState.value.activeDomain,
                )
            }.getOrElse {
                BugReportSubmitResult.Unavailable("Errore di rete durante l'invio: usa 'Condividi' o 'Copia'.")
            }
            _isSubmittingBugReport.value = false
            when (result) {
                is BugReportSubmitResult.Success -> {
                    val issueSuffix = if (result.issueNumber > 0) " (#${result.issueNumber})" else ""
                    _settingsFeedback.value = "Segnalazione inviata$issueSuffix! Grazie per il feedback."
                    onFinished(true)
                }
                BugReportSubmitResult.RateLimited -> {
                    _settingsFeedback.value = "Troppe segnalazioni nell'ultima ora. Riprova più tardi."
                    onFinished(false)
                }
                is BugReportSubmitResult.Unavailable -> {
                    _settingsFeedback.value = result.message
                    onFinished(false)
                }
            }
        }
    }

    fun onSettingsEvent(
        event: SettingsEvent,
        onNavigateBack: () -> Unit,
        onLaunchExportBackup: () -> Unit,
        onLaunchImportBackup: () -> Unit,
        onLaunchExportSuiteTv: () -> Unit,
        onLaunchImportSuiteTv: () -> Unit,
        onOpenSuiteTv: () -> Unit,
        onOpenSupportedLinksSettings: () -> Unit,
        onRequestNotificationPermissionAndEnable: () -> Unit,
    ) {
        when (event) {
            SettingsEvent.NavigateBack -> onNavigateBack()
            is SettingsEvent.SignInWithGoogle -> signInWithGoogle(event.activityContext)
            is SettingsEvent.SignInWithEmail -> signInWithEmail(event.email, event.password)
            is SettingsEvent.SignUpWithEmail -> signUpWithEmail(event.email, event.password, event.displayName)
            is SettingsEvent.ResetPassword -> sendPasswordReset(event.email)
            SettingsEvent.SyncCloudNow -> syncCloudNow()
            is SettingsEvent.ToggleCloudAutoSync -> toggleCloudAutoSync(event.enabled)
            SettingsEvent.SignOutCloud -> signOutCloud()
            SettingsEvent.DeleteCloudDataOnly -> deleteCloudDataOnly()
            SettingsEvent.DeleteCloudAccountAndData -> deleteAccountAndCloudData()
            SettingsEvent.ClearCloudError -> clearCloudError()
            is SettingsEvent.ChangeThemeMode -> {
                settingsRepo.update { it.copy(themeMode = event.mode) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
            }
            is SettingsEvent.ToggleDynamicColors -> {
                settingsRepo.update { it.copy(dynamicColors = event.enabled) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
            }
            is SettingsEvent.ToggleAutoSkipIntro -> {
                settingsRepo.update { it.copy(autoSkipIntro = event.enabled) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
            }
            is SettingsEvent.ToggleAutoSkipOutro -> {
                settingsRepo.update { it.copy(autoSkipOutro = event.enabled) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
            }
            is SettingsEvent.ToggleAutoPip -> {
                settingsRepo.update { it.copy(autoPipEnabled = event.enabled) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
            }
            is SettingsEvent.ToggleWifiOnlyDownloads -> settingsRepo.update { it.copy(wifiOnlyDownloads = event.enabled) }
            is SettingsEvent.ToggleAutoCheckUpdates -> settingsRepo.update { it.copy(autoCheckUpdates = event.enabled) }
            is SettingsEvent.ToggleFavoriteNotifications -> {
                if (event.enabled && !notificationManager.hasNotificationPermission()) {
                    onRequestNotificationPermissionAndEnable()
                } else {
                    setFavoriteNotificationsEnabled(event.enabled)
                }
            }
            is SettingsEvent.ChangeNotifyIntervalHours -> {
                val safeHours = event.hours.coerceIn(1, 24)
                settingsRepo.update { it.copy(notifyCheckIntervalHours = safeHours) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
                if (settings.value.notifyFavoriteEpisodes) {
                    notificationManager.syncPeriodicSchedule(enabled = true, intervalHours = safeHours)
                }
                _settingsFeedback.value = "Intervallo controllo impostato a ogni ${safeHours}h."
            }
            SettingsEvent.CheckFavoriteEpisodesNow -> checkFavoriteEpisodesNow()
            is SettingsEvent.ToggleSuiteTvQuickAction -> {
                settingsRepo.update { it.copy(suiteTvQuickAction = event.enabled) }
                syncMetaRepo.recordPortablePrefsUpdated()
                scheduleAutoCloudSync()
            }
            SettingsEvent.ExportSuiteTvHistory -> onLaunchExportSuiteTv()
            SettingsEvent.ImportSuiteTvHistory -> onLaunchImportSuiteTv()
            SettingsEvent.OpenSuiteTv -> onOpenSuiteTv()
            SettingsEvent.OpenSupportedLinksSettings -> onOpenSupportedLinksSettings()
            SettingsEvent.CheckUpdatesNow -> checkForUpdates(manual = true)
            SettingsEvent.OpenUpdateDialog -> showUpdateDialog()
            SettingsEvent.ExportBackup -> onLaunchExportBackup()
            SettingsEvent.ImportBackup -> onLaunchImportBackup()
            SettingsEvent.ClearCache -> clearAppCache()
            is SettingsEvent.SubmitBugReport -> submitBugReport(
                kind = event.kind,
                title = event.title,
                description = event.description,
                onFinished = event.onDone,
            )
            is SettingsEvent.ShowFeedback -> _settingsFeedback.value = event.message
        }
    }

    fun importSuiteTvHistoryFromUri(contentResolver: ContentResolver, uri: Uri) {
        if (_isImportingSuiteTv.value || _isExportingSuiteTv.value) return
        viewModelScope.launch {
            _isImportingSuiteTv.value = true
            _suiteTvSyncProgress.value = "Lettura file Suite TV..."
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val rawBytes = readBoundedBytes(contentResolver, uri, MAX_SUITETV_IMPORT_BYTES)
                    val archive = SuiteTvIntegration.parseImportedSuiteTvArchive(rawBytes)
                    val importedRows = archive.shows
                    if (archive.profile != null) {
                        profileRepo.mergeImportedSuiteTvProfile(archive.profile)
                    }
                    if (importedRows.isEmpty()) {
                        return@runCatchingCancellable IntArray(5) // [shows, eps, favs, skipped, rateLimited]
                    }

                    val localPool = (favorites.value + history.value.map { it.anime })
                        .associateBy { it.uniqueKey }
                        .values
                        .toList()
                    val existingLocalLanguageById = LinkedHashMap<String, Boolean>(localPool.size)
                    for (cand in localPool) {
                        if (cand.id.isNotBlank()) {
                            existingLocalLanguageById[cand.id] = cand.isDub
                        }
                    }
                    val userFranchiseProfiles = SequelTracker.buildUserFranchiseProfiles(localPool)

                    // Group all seasons belonging to the same Suite TV show/movie so ARM & AnimeUnity are queried once
                    val grouped = linkedMapOf<String, MutableList<SuiteTvImportedShow>>()
                    for (row in importedRows) {
                        val groupKey = if (row.isMovie) {
                            "m_${row.tvdbId ?: row.tmdbId ?: SearchUtils.normalizeSearchText(row.title)}"
                        } else {
                            "s_${row.tvdbId ?: SearchUtils.normalizeSearchText(SuiteTvIntegration.cleanTitleForSuiteTv(row.title))}"
                        }
                        grouped.getOrPut(groupKey) { mutableListOf() }.add(row)
                    }

                    val groups = grouped.values.take(MAX_SUITETV_IMPORT_GROUPS)
                    val totalGroups = groups.size
                    val skippedNonAnimeOrMissing = AtomicInteger(0)

                    // Phase 1: Fast parallel non-anime pre-filter via ARM v2 (zero calls to AnimeUnity!)
                    val prefilterDone = AtomicInteger(0)
                    val armSemaphore = Semaphore(3)
                    val phase1Raw = coroutineScope {
                        groups.mapIndexed { orderIdx, showGroup ->
                            async {
                                armSemaphore.withPermit {
                                    val first = showGroup.first()
                                    val cleanShowTitle = if (first.isMovie) {
                                        SuiteTvIntegration.cleanMovieTitleForSuiteTv(first.title)
                                    } else {
                                        SuiteTvIntegration.cleanTitleForSuiteTv(first.title)
                                    }.ifBlank { first.title.trim() }
                                    val doneIdx = prefilterDone.incrementAndGet()
                                    _suiteTvSyncProgress.value = "Analisi catalogo Suite TV ($doneIdx/$totalGroups)..."

                                    if (cleanShowTitle.length < 2 || first.isHidden) {
                                        skippedNonAnimeOrMissing.incrementAndGet()
                                        return@withPermit null
                                    }

                                    val hasExternalId = (!first.isMovie && first.tvdbId != null) ||
                                        (first.isMovie && first.tmdbId != null)
                                    val armResult = when {
                                        !first.isMovie && first.tvdbId != null -> {
                                            SuiteTvIntegration.lookupArmByTvdbId(thirdPartyHttpClient, first.tvdbId)
                                        }
                                        first.isMovie && first.tmdbId != null -> {
                                            SuiteTvIntegration.lookupArmByTmdbId(thirdPartyHttpClient, first.tmdbId)
                                        }
                                        else -> null
                                    }
                                    // Skip immediately when ARM confirms HTTP 404 for a TV show (live-action TV series)
                                    if (!first.isMovie && hasExternalId && armResult != null && armResult.confirmedNotAnime) {
                                        skippedNonAnimeOrMissing.incrementAndGet()
                                        return@withPermit null
                                    }
                                    val armMappings = armResult?.mappings.orEmpty()
                                    if (!first.isMovie && hasExternalId && armMappings.isEmpty() && !first.isFavorite) {
                                        val alreadyLocal = localPool.any { cand ->
                                            SearchUtils.normalizeSearchText(SuiteTvIntegration.cleanTitleForSuiteTv(cand.title)) ==
                                                SearchUtils.normalizeSearchText(cleanShowTitle)
                                        }
                                        if (!alreadyLocal) {
                                            skippedNonAnimeOrMissing.incrementAndGet()
                                            return@withPermit null
                                        }
                                    }
                                    Triple(orderIdx, showGroup, armMappings)
                                }
                            }
                        }.awaitAll().filterNotNull()
                    }

                    // Build confirmed anime franchise keys to allow pre-2018 classic anime movies missing from ARM TMDB
                    // while skipping all 140+ live-action/Pixar/DreamWorks movies with zero AnimeUnity calls
                    val confirmedAnimeFranchises = LinkedHashSet<String>().apply {
                        addAll(
                            listOf(
                                "lupin", "evangelion", "detective conan", "yu gi oh", "berserk",
                                "high school dxd", "death billiards", "studio ghibli", "akira",
                                "ghost in the shell", "cowboy bebop", "dragon ball", "one piece",
                                "naruto", "bleach", "gundam",
                            )
                        )
                        for (cand in localPool) {
                            val fk = SearchUtils.normalizeSearchText(SuiteTvIntegration.cleanTitleForSuiteTv(cand.title))
                            if (fk.length >= 4) add(fk)
                        }
                        for ((_, grp, mappings) in phase1Raw) {
                            val first = grp.first()
                            if (!first.isMovie && mappings.isNotEmpty()) {
                                val fk = SearchUtils.normalizeSearchText(SuiteTvIntegration.cleanTitleForSuiteTv(first.title))
                                if (fk.length >= 4) add(fk)
                            }
                        }
                    }

                    val animeGroupsToSync = phase1Raw.filter { (_, grp, mappings) ->
                        val first = grp.first()
                        if (!first.isMovie || mappings.isNotEmpty() || first.isFavorite) {
                            true
                        } else {
                            val normMovie = SearchUtils.normalizeSearchText(SuiteTvIntegration.cleanMovieTitleForSuiteTv(first.title))
                            val matchesAnimeFranchise = confirmedAnimeFranchises.any { fk ->
                                normMovie == fk || normMovie.startsWith("$fk ") || normMovie.contains(fk)
                            }
                            if (!matchesAnimeFranchise) {
                                skippedNonAnimeOrMissing.incrementAndGet()
                            }
                            matchesAnimeFranchise
                        }
                    }
                        .sortedBy { it.first }
                        .take(MAX_SUITETV_ANIME_LOOKUPS)

                    // Phase 2: Polite sequential AnimeUnity lookup (1 request per anime, throttled, zero getEpisodes(), circuit-breaker on 403/429)
                    val mergedHistory = mutableListOf<WatchHistoryEntry>()
                    val mergedFavorites = mutableListOf<AnimeItem>()
                    val syncedFavoriteKeys = mutableSetOf<String>()
                    var matchedShowsCount = 0
                    var matchedEpisodesCount = 0
                    var remoteCallsMade = 0
                    var rateLimited = false
                    val totalAnime = animeGroupsToSync.size

                    for ((syncIdx, triple) in animeGroupsToSync.withIndex()) {
                        val (_, showGroup, armMappings) = triple
                        val first = showGroup.first()
                        val cleanShowTitle = if (first.isMovie) {
                            SuiteTvIntegration.cleanMovieTitleForSuiteTv(first.title)
                        } else {
                            SuiteTvIntegration.cleanTitleForSuiteTv(first.title)
                        }.ifBlank { first.title.trim() }
                        _suiteTvSyncProgress.value = "Importazione anime (${syncIdx + 1}/$totalAnime): $cleanShowTitle"

                        val fKey = SearchUtils.extractFranchiseKey(cleanShowTitle)
                        val prefersDub = userFranchiseProfiles[fKey]?.let { it.prefersDub && !it.prefersSub } ?: false
                        val sortedSeasons = showGroup.sortedBy { it.seasonNumber }
                        val totalWatchedFlat = sortedSeasons.sumOf { it.watchedEpisodes.size }
                        val hideInContinueWatching = first.isStopped || first.isSnoozed
                        val explicitStatusForWatched = when {
                            first.isStopped -> TrackerStatus.DROPPED
                            first.isSnoozed -> TrackerStatus.ON_HOLD
                            else -> null
                        }

                        // Filter out season 0 specials and standalone MOVIE/OVA/SPECIAL entries for mainline continuous checks
                        val tvArmMappings = armMappings.filter {
                            it.tvdbSeason != 0 &&
                                !it.media.equals("MOVIE", ignoreCase = true) &&
                                !it.media.equals("OVA", ignoreCase = true) &&
                                !it.media.equals("SPECIAL", ignoreCase = true)
                        }
                        // Preserve movies explicitly assigned to a numbered TVDB season (e.g. Initial D Third Stage = S3)
                        val seasonalArmMappings = armMappings.filter {
                            it.tvdbSeason != 0 &&
                                !it.media.equals("OVA", ignoreCase = true) &&
                                !it.media.equals("SPECIAL", ignoreCase = true) &&
                                (!it.media.equals("MOVIE", ignoreCase = true) || (it.tvdbSeason != null && it.tvdbSeason > 0))
                        }
                        val distinctMainlineArmIds = tvArmMappings
                            .mapNotNull { it.anilistId ?: it.malId }
                            .toSet()

                        val cleanNorm = SearchUtils.normalizeSearchText(cleanShowTitle)
                        val localMatches = localPool.filter { cand ->
                            val armIdHit = distinctMainlineArmIds.isNotEmpty() && (
                                (cand.anilistId > 0 && cand.anilistId in distinctMainlineArmIds) ||
                                    (cand.malId > 0 && cand.malId in distinctMainlineArmIds)
                                )
                            armIdHit || SearchUtils.scoreQueryAgainstTitles(
                                cleanShowTitle,
                                listOf(SuiteTvIntegration.cleanTitleForSuiteTv(cand.title), cand.title, cand.titleIt),
                            ) >= 0.80
                        }
                        val localArmMatched = if (distinctMainlineArmIds.isNotEmpty()) {
                            localMatches.filter { cand ->
                                (cand.anilistId > 0 && cand.anilistId in distinctMainlineArmIds) ||
                                    (cand.malId > 0 && cand.malId in distinctMainlineArmIds)
                            }
                        } else {
                            emptyList()
                        }
                        val canUseLocalOnly = if (distinctMainlineArmIds.isNotEmpty()) {
                            val armDistinct = localArmMatched.distinctBy { it.id }
                            val hasMeta = armDistinct.isNotEmpty() && armDistinct.all {
                                !it.displayImageUrl.isNullOrBlank() && maxOf(it.releasedEpisodes, it.totalEpisodes ?: 0) > 0
                            }
                            val localCapacity = armDistinct.sumOf { maxOf(it.releasedEpisodes, it.totalEpisodes ?: 0) }
                            val watchedSeasonArmIds = sortedSeasons.flatMap { sr ->
                                seasonalArmMappings.filter { it.tvdbSeason == sr.seasonNumber }
                                    .mapNotNull { it.anilistId ?: it.malId }
                            }.toSet()
                            val localIdsCovered = watchedSeasonArmIds.all { neededId ->
                                armDistinct.any { it.anilistId == neededId || it.malId == neededId }
                            }
                            hasMeta && localCapacity >= totalWatchedFlat && (
                                first.isMovie ||
                                    (localIdsCovered && armDistinct.size >= watchedSeasonArmIds.size.coerceAtLeast(1)) ||
                                    armDistinct.size >= distinctMainlineArmIds.size
                                )
                        } else {
                            val exactLocal = localMatches.filter { cand ->
                                SearchUtils.normalizeSearchText(SuiteTvIntegration.cleanTitleForSuiteTv(cand.title)) == cleanNorm
                            }.distinctBy { it.id }
                            val hasMeta = exactLocal.isNotEmpty() && exactLocal.all {
                                !it.displayImageUrl.isNullOrBlank() && maxOf(it.releasedEpisodes, it.totalEpisodes ?: 0) > 0
                            }
                            val localCapacity = exactLocal.sumOf { maxOf(it.releasedEpisodes, it.totalEpisodes ?: 0) }
                            hasMeta && localCapacity >= totalWatchedFlat && (
                                first.isMovie || exactLocal.size >= sortedSeasons.size
                                )
                        }

                        val remoteMatches: List<AnimeItem> = if (canUseLocalOnly) {
                            emptyList()
                        } else {
                            if (remoteCallsMade > 0) {
                                delay(450L)
                            }
                            remoteCallsMade++
                            val primaryQuery = if (first.isMovie) {
                                // For localized Italian movie titles with long subtitles (e.g. Berserk: L'epoca d'oro - Capitolo I...),
                                // try full title first; if empty, fallback to franchise head below.
                                cleanShowTitle
                            } else {
                                cleanShowTitle
                            }
                            val initialRemote = try {
                                client.searchArchiveQuick(primaryQuery)
                            } catch (_: RateLimitedException) {
                                rateLimited = true
                                break
                            } catch (_: IOException) {
                                emptyList()
                            }
                            val accumulated = LinkedHashMap<String, AnimeItem>()
                            for (item in initialRemote) accumulated[item.uniqueKey] = item

                            // Build targeted fallback queries for ANY missing watched season's ARM slug (e.g. Rascal Santa Claus,
                            // AoT Final Chapters, JoJo Stone Ocean Part 3, Two Heroes, Inukai, Makina, Yandere Dark Elf, Chihara-san)
                            val combinedSoFar = initialRemote + localMatches
                            val fallbackQueries = LinkedHashSet<String>()
                            if (initialRemote.isEmpty()) {
                                SuiteTvIntegration.normalizeMacronRomanization(cleanShowTitle)
                                    .takeIf { !it.equals(cleanShowTitle, ignoreCase = true) }
                                    ?.let { fallbackQueries.add(it) }
                                if (first.isMovie) {
                                    val movieHead = SuiteTvIntegration.cleanTitleForSuiteTv(first.title)
                                    if (movieHead.length >= 4 && !movieHead.equals(cleanShowTitle, ignoreCase = true)) {
                                        fallbackQueries.add(movieHead)
                                    }
                                    // Also try subtitle after ':' or ' - ' (e.g. "The End of Evangelion", "Il castello di Cagliostro")
                                    val subPart = cleanShowTitle.substringAfter(": ", "")
                                        .ifBlank { cleanShowTitle.substringAfter(" - ", "") }
                                        .trim()
                                    if (subPart.length >= 6 && !subPart.equals(cleanShowTitle, ignoreCase = true)) {
                                        fallbackQueries.add(subPart)
                                    }
                                }
                            }
                            val activeMappings = if (first.isMovie) {
                                armMappings
                            } else {
                                val watchedSeasonNums = sortedSeasons.map { it.seasonNumber }.toSet()
                                val scoped = seasonalArmMappings.filter { it.tvdbSeason in watchedSeasonNums }
                                scoped.ifEmpty { seasonalArmMappings.ifEmpty { armMappings } }
                            }
                            for (m in activeMappings) {
                                val alreadyFound = combinedSoFar.any { cand ->
                                    (m.anilistId != null && cand.anilistId == m.anilistId) ||
                                        (m.malId != null && cand.malId == m.malId)
                                }
                                if (!alreadyFound) {
                                    val slugQ = m.animePlanetSlug
                                        ?.let { SuiteTvIntegration.slugToSearchQuery(it) }
                                        ?.takeIf { it.length >= 4 && !it.equals(cleanShowTitle, ignoreCase = true) }
                                    if (slugQ != null) fallbackQueries.add(slugQ)
                                }
                            }

                            var brokeOnRateLimit = false
                            for (fq in fallbackQueries.take(3)) {
                                delay(350L)
                                remoteCallsMade++
                                val altRemote = try {
                                    client.searchArchiveQuick(fq)
                                } catch (_: RateLimitedException) {
                                    rateLimited = true
                                    brokeOnRateLimit = true
                                    break
                                } catch (_: IOException) {
                                    emptyList()
                                }
                                for (item in altRemote) accumulated[item.uniqueKey] = item
                            }
                            if (brokeOnRateLimit) break
                            accumulated.values.toList()
                        }

                        // Prefer fresh remote metadata (anilistId, malId, posterUrl, releasedEpisodes) over stale local cache
                        val allCandidates = (remoteMatches + localMatches)
                            .distinctBy { it.uniqueKey }
                        if (allCandidates.isEmpty()) {
                            skippedNonAnimeOrMissing.incrementAndGet()
                            continue
                        }

                        var anySeasonMatched = false

                        // Continuous single-entry anime (e.g. Yu-Gi-Oh! Duel Monsters 224 ep, Yu-Gi-Oh! Zexal 146 ep, Great Pretender 23 ep)
                        if (!first.isMovie && sortedSeasons.size > 1 && totalWatchedFlat > 0) {
                            val mainlineCandidates = resolveMainlineCandidates(
                                cleanShowTitle = cleanShowTitle,
                                isMovie = false,
                                allCandidates = allCandidates,
                                prefersDub = prefersDub,
                                existingLocalLanguageById = existingLocalLanguageById,
                            )
                            val singleContinuousTarget = when {
                                mainlineCandidates.size == 1 -> mainlineCandidates.first()
                                distinctMainlineArmIds.size <= 1 -> resolveCandidatesForSeason(
                                    seasonNumber = 1,
                                    isMovie = false,
                                    cleanShowTitle = cleanShowTitle,
                                    armMappings = tvArmMappings,
                                    allCandidates = allCandidates,
                                    prefersDub = prefersDub,
                                    existingLocalLanguageById = existingLocalLanguageById,
                                ).singleOrNull()
                                else -> null
                            }
                            if (singleContinuousTarget != null) {
                                val knownEpCount = singleContinuousTarget.releasedEpisodes.takeIf { it > 0 }
                                    ?: (singleContinuousTarget.totalEpisodes ?: 0)
                                val firstSeasonMax = sortedSeasons.first().watchedEpisodes.maxOrNull() ?: 0
                                val shouldFlatten = knownEpCount >= totalWatchedFlat && (
                                    distinctMainlineArmIds.size <= 1 ||
                                        (mainlineCandidates.size == 1 && knownEpCount > firstSeasonMax)
                                    )
                                if (shouldFlatten) {
                                    val flatTimestamps = sortedSeasons.flatMap { s ->
                                        s.watchedEpisodes.sorted().map { epNum ->
                                            s.episodeTimestampsMs[epNum] ?: s.lastWatchedAtMs
                                        }
                                    }
                                    val entry = buildSyntheticHistoryEntryFromSequentialCount(
                                        anime = singleContinuousTarget,
                                        knownEpCount = knownEpCount,
                                        watchedTimestamps = flatTimestamps,
                                        hiddenFromContinueWatching = hideInContinueWatching,
                                        trackerStatus = explicitStatusForWatched,
                                        userRating = first.userRating,
                                        rewatchCount = first.rewatchCount,
                                    )
                                    if (entry != null) {
                                        mergedHistory.add(entry)
                                        matchedEpisodesCount += entry.episodesProgress.size
                                        anySeasonMatched = true
                                        if (first.isFavorite) {
                                            mergedFavorites.add(singleContinuousTarget)
                                            syncedFavoriteKeys.add(singleContinuousTarget.uniqueKey)
                                        }
                                    }
                                }
                            }
                        }

                        // Multi-season / split-cour / single-season / movie mapping (zero getEpisodes() network calls!)
                        if (!anySeasonMatched) {
                            val effectiveArm = if (first.isMovie) armMappings else seasonalArmMappings.ifEmpty { armMappings }
                            val isOnlySeasonInGroup = sortedSeasons.size == 1
                            for ((seasonIdx, seasonRow) in sortedSeasons.withIndex()) {
                                val watchedMaxEp = seasonRow.watchedEpisodes.maxOrNull() ?: 0
                                val matchedCours = resolveCandidatesForSeason(
                                    seasonNumber = seasonRow.seasonNumber,
                                    isMovie = seasonRow.isMovie,
                                    cleanShowTitle = cleanShowTitle,
                                    armMappings = effectiveArm,
                                    allCandidates = allCandidates,
                                    prefersDub = prefersDub,
                                    existingLocalLanguageById = existingLocalLanguageById,
                                    watchedMaxEp = watchedMaxEp,
                                    importedYear = seasonRow.year,
                                    isOnlySeasonInGroup = isOnlySeasonInGroup,
                                )
                                if (matchedCours.isEmpty()) continue

                                if (seasonRow.watchedEpisodes.isEmpty()) {
                                    val targetAnime = matchedCours.first()
                                    if (seasonRow.isFavorite) {
                                        mergedFavorites.add(targetAnime)
                                        syncedFavoriteKeys.add(targetAnime.uniqueKey)
                                    }
                                    if (seasonRow.isWatchlisted || seasonRow.isStopped || seasonRow.isSnoozed || seasonRow.userRating != null) {
                                        val importedStatus = when {
                                            seasonRow.isStopped -> TrackerStatus.DROPPED
                                            seasonRow.isSnoozed -> TrackerStatus.ON_HOLD
                                            seasonRow.isWatchlisted -> TrackerStatus.PLAN_TO_WATCH
                                            else -> TrackerStatus.PLAN_TO_WATCH
                                        }
                                        mergedHistory.add(
                                            WatchHistoryEntry(
                                                anime = targetAnime,
                                                currentEpisodeNum = "",
                                                currentVideoId = "",
                                                completed = false,
                                                isAtLatestEpisode = false,
                                                hiddenFromContinueWatching = seasonRow.isStopped || seasonRow.isSnoozed,
                                                updatedAt = seasonRow.lastWatchedAtMs,
                                                trackerStatus = importedStatus,
                                                userRating = seasonRow.userRating,
                                                rewatchCount = seasonRow.rewatchCount,
                                                statusUpdatedAt = seasonRow.lastWatchedAtMs,
                                                metaUpdatedAt = if (seasonRow.userRating != null || seasonRow.rewatchCount > 0) seasonRow.lastWatchedAtMs else 0L,
                                            )
                                        )
                                        anySeasonMatched = true
                                    } else if (seasonRow.isFavorite) {
                                        anySeasonMatched = true
                                    }
                                    continue
                                }

                                var epOffset = 0
                                for ((courIdx, courAnime) in matchedCours.withIndex()) {
                                    val courReleasedEps = courAnime.releasedEpisodes.takeIf { it > 0 }
                                        ?: (courAnime.totalEpisodes ?: 0)
                                    val effectiveCourSize = if (courReleasedEps > 0) {
                                        courReleasedEps
                                    } else {
                                        seasonRow.watchedEpisodes.maxOrNull() ?: 1
                                    }
                                    val epDurationMs = (courAnime.runtimeMinutes ?: if (seasonRow.isMovie) 90 else 24)
                                        .coerceAtLeast(1) * 60_000L

                                    val epMap = linkedMapOf<String, EpisodeProgress>()
                                    var highestEpInt = 0
                                    var latestTs = seasonRow.lastWatchedAtMs

                                    // Seasons with a prelude Ep. 0 on AnimeUnity (e.g. High School DxD Hero: total=13, released=12)
                                    val likelyHasPreludeZero = courAnime.totalEpisodes != null &&
                                        courAnime.releasedEpisodes > 0 &&
                                        courAnime.totalEpisodes == courAnime.releasedEpisodes + 1 &&
                                        epOffset == 0 &&
                                        1 in seasonRow.watchedEpisodes
                                    if (likelyHasPreludeZero) {
                                        val ts0 = seasonRow.episodeTimestampsMs[1] ?: seasonRow.lastWatchedAtMs
                                        epMap["0"] = EpisodeProgress(
                                            episodeNum = "0",
                                            videoId = "",
                                            positionMs = 0L,
                                            durationMs = epDurationMs,
                                            completed = true,
                                            updatedAt = ts0,
                                        )
                                    }

                                    // Avoid matching synthetic recap episode N+1 on 12-ep seasons with Ep. 7.5 (e.g. Solo Leveling rel=13, tot=12)
                                    val maxNormalEp = if (
                                        courAnime.totalEpisodes != null &&
                                        courAnime.totalEpisodes > 0 &&
                                        courAnime.releasedEpisodes == courAnime.totalEpisodes + 1 &&
                                        !likelyHasPreludeZero
                                    ) {
                                        courAnime.totalEpisodes
                                    } else {
                                        effectiveCourSize
                                    }

                                    for (epInt in 1..maxNormalEp) {
                                        val targetSeasonEp = epOffset + epInt
                                        val matchedNum = when {
                                            targetSeasonEp in seasonRow.watchedEpisodes -> targetSeasonEp
                                            matchedCours.size == 1 && epInt in seasonRow.watchedEpisodes -> epInt
                                            else -> null
                                        } ?: continue

                                        val ts = seasonRow.episodeTimestampsMs[matchedNum] ?: seasonRow.lastWatchedAtMs
                                        epMap[epInt.toString()] = EpisodeProgress(
                                            episodeNum = epInt.toString(),
                                            videoId = "",
                                            positionMs = 0L,
                                            durationMs = epDurationMs,
                                            completed = true,
                                            updatedAt = ts,
                                        )
                                        highestEpInt = epInt
                                        if (ts > latestTs) latestTs = ts
                                    }

                                    epOffset += maxNormalEp
                                    if (epMap.isNotEmpty() && highestEpInt > 0) {
                                        val atLatest = maxNormalEp > 0 && highestEpInt >= maxNormalEp
                                        val hasLaterWatchedSeason = seasonIdx < sortedSeasons.lastIndex ||
                                            (courIdx < matchedCours.lastIndex && watchedMaxEp > epOffset)
                                        val courFinishedCleanly = atLatest &&
                                            courAnime.animeStatus == AnimeStatus.COMPLETED &&
                                            hasLaterWatchedSeason
                                        val courStatus = if (courFinishedCleanly) null else explicitStatusForWatched
                                        val courHide = if (courFinishedCleanly) false else hideInContinueWatching

                                        mergedHistory.add(
                                            WatchHistoryEntry(
                                                anime = courAnime.copy(
                                                    releasedEpisodes = maxOf(courAnime.releasedEpisodes, courReleasedEps),
                                                ),
                                                currentEpisodeNum = highestEpInt.toString(),
                                                currentVideoId = "",
                                                progressMs = 0L,
                                                durationMs = epDurationMs,
                                                completed = true,
                                                isAtLatestEpisode = atLatest,
                                                hiddenFromContinueWatching = courHide,
                                                updatedAt = latestTs,
                                                episodesProgress = epMap,
                                                trackerStatus = courStatus,
                                                userRating = seasonRow.userRating,
                                                rewatchCount = seasonRow.rewatchCount,
                                                statusUpdatedAt = if (courStatus != null) latestTs else 0L,
                                                metaUpdatedAt = if (seasonRow.userRating != null || seasonRow.rewatchCount > 0) latestTs else 0L,
                                            )
                                        )
                                        matchedEpisodesCount += epMap.size
                                        anySeasonMatched = true
                                        if (seasonRow.isFavorite) {
                                            mergedFavorites.add(courAnime)
                                            syncedFavoriteKeys.add(courAnime.uniqueKey)
                                        }
                                    }
                                }
                            }
                        }

                        if (anySeasonMatched) {
                            matchedShowsCount++
                        } else {
                            skippedNonAnimeOrMissing.incrementAndGet()
                        }

                        // Incremental save every 15 anime so progress is never lost
                        if (mergedHistory.size >= 15) {
                            historyRepo.mergeImport(mergedHistory.toList())
                            mergedHistory.clear()
                        }
                        if (mergedFavorites.size >= 15) {
                            favoritesRepo.mergeImport(mergedFavorites.distinctBy { it.uniqueKey })
                            mergedFavorites.clear()
                        }
                    }

                    if (mergedHistory.isNotEmpty()) {
                        historyRepo.mergeImport(mergedHistory.toList())
                    }
                    if (mergedFavorites.isNotEmpty()) {
                        favoritesRepo.mergeImport(mergedFavorites.distinctBy { it.uniqueKey })
                    }
                    val healedRemovedKeys = historyRepo.healLibraryDiscrepancies(existingLocalLanguageById)
                    for (removedKey in healedRemovedKeys) {
                        syncMetaRepo.recordTrackerRemoved(removedKey)
                    }
                    if (syncedFavoriteKeys.isNotEmpty()) {
                        syncMetaRepo.recordFavoritesImported(syncedFavoriteKeys)
                    }
                    intArrayOf(
                        matchedShowsCount,
                        matchedEpisodesCount,
                        syncedFavoriteKeys.size,
                        skippedNonAnimeOrMissing.get(),
                        if (rateLimited) 1 else 0,
                    )
                }
            }
            _isImportingSuiteTv.value = false
            _suiteTvSyncProgress.value = null
            if ((result.getOrNull()?.getOrNull(0) ?: 0) > 0 || (result.getOrNull()?.getOrNull(2) ?: 0) > 0) {
                scheduleAutoCloudSync()
            }
            _settingsFeedback.value = result.fold(
                onSuccess = { counts ->
                    val shows = counts[0]
                    val eps = counts[1]
                    val favs = counts[2]
                    val skipped = counts[3]
                    val wasRateLimited = counts[4] == 1
                    when {
                        wasRateLimited && shows > 0 ->
                            "Importati $shows anime ($eps episodi). AnimeUnity ha limitato temporaneamente le richieste: attendi 1-2 minuti e riprova per completare i restanti."
                        wasRateLimited ->
                            "AnimeUnity sta limitando temporaneamente le richieste: attendi 1-2 minuti e riprova l'importazione."
                        shows == 0 && favs == 0 && skipped == 0 ->
                            "Nessun episodio trovato nel file (supportati suite-export .zip, .ndjson e Trakt .json)."
                        shows == 0 && favs == 0 ->
                            "Nessun anime corrispondente trovato su AnimeUnity ($skipped serie/film non-anime ignorati)."
                        skipped > 0 ->
                            "Importati $shows anime ($eps episodi) da Suite TV! ($skipped titoli non-anime/non trovati ignorati)"
                        else ->
                            "Importati $shows anime ($eps episodi) da Suite TV!"
                    }
                },
                onFailure = { "File Suite TV non valido: ${it.message}" },
            )
        }
    }

    private fun buildSyntheticHistoryEntryFromSequentialCount(
        anime: AnimeItem,
        knownEpCount: Int,
        watchedTimestamps: List<Long>,
        hiddenFromContinueWatching: Boolean = false,
        trackerStatus: TrackerStatus? = null,
        userRating: Int? = null,
        rewatchCount: Int = 0,
    ): WatchHistoryEntry? {
        if (watchedTimestamps.isEmpty()) return null
        val totalAvailable = knownEpCount.takeIf { it > 0 }
            ?: anime.releasedEpisodes.takeIf { it > 0 }
            ?: (anime.totalEpisodes ?: 0)
        val count = if (totalAvailable > 0) minOf(watchedTimestamps.size, totalAvailable) else watchedTimestamps.size
        if (count <= 0) return null

        val epDurationMs = (anime.runtimeMinutes ?: 24).coerceAtLeast(1) * 60_000L
        val epMap = linkedMapOf<String, EpisodeProgress>()
        var maxTs = 0L
        for (i in 0 until count) {
            val epNumStr = (i + 1).toString()
            val ts = watchedTimestamps[i]
            epMap[epNumStr] = EpisodeProgress(
                episodeNum = epNumStr,
                videoId = "",
                positionMs = 0L,
                durationMs = epDurationMs,
                completed = true,
                updatedAt = ts,
            )
            if (ts > maxTs) maxTs = ts
        }
        val atLatest = totalAvailable > 0 && count >= totalAvailable
        return WatchHistoryEntry(
            anime = anime.copy(releasedEpisodes = maxOf(anime.releasedEpisodes, totalAvailable)),
            currentEpisodeNum = count.toString(),
            currentVideoId = "",
            progressMs = 0L,
            durationMs = epDurationMs,
            completed = true,
            isAtLatestEpisode = atLatest,
            hiddenFromContinueWatching = hiddenFromContinueWatching,
            updatedAt = maxTs,
            episodesProgress = epMap,
            trackerStatus = trackerStatus,
            userRating = userRating,
            rewatchCount = rewatchCount,
            statusUpdatedAt = if (trackerStatus != null) maxTs else 0L,
            metaUpdatedAt = if (userRating != null || rewatchCount > 0) maxTs else 0L,
        )
    }

    private fun resolveMainlineCandidates(
        cleanShowTitle: String,
        isMovie: Boolean,
        allCandidates: List<AnimeItem>,
        prefersDub: Boolean,
        existingLocalLanguageById: Map<String, Boolean> = emptyMap(),
    ): List<AnimeItem> {
        val strongTitle = allCandidates.filter { cand ->
            if (isMovie && !cand.type.equals("Movie", ignoreCase = true)) return@filter false
            SearchUtils.scoreQueryAgainstTitles(
                cleanShowTitle,
                listOf(SuiteTvIntegration.cleanTitleForSuiteTv(cand.title), cand.title, cand.titleIt, cand.titleJa),
            ) >= 0.78
        }
        if (strongTitle.isEmpty()) return emptyList()
        val byId = LinkedHashMap<String, AnimeItem>()
        for (item in strongTitle) {
            val wantedDub = existingLocalLanguageById[item.id] ?: prefersDub
            val existing = byId[item.id]
            if (existing == null || (item.isDub == wantedDub && existing.isDub != wantedDub)) {
                byId[item.id] = item
            }
        }
        val deduped = SearchUtils.sortAnimeItems(byId.values.toList())
        if (isMovie) return deduped
        return deduped.filter {
            it.type.equals("TV", ignoreCase = true) || it.type.equals("ONA", ignoreCase = true)
        }.ifEmpty { deduped }
    }

    private fun resolveCandidatesForSeason(
        seasonNumber: Int,
        isMovie: Boolean,
        cleanShowTitle: String,
        armMappings: List<ArmSeasonMapping>,
        allCandidates: List<AnimeItem>,
        prefersDub: Boolean,
        existingLocalLanguageById: Map<String, Boolean> = emptyMap(),
        watchedMaxEp: Int = 0,
        importedYear: Int? = null,
        isOnlySeasonInGroup: Boolean = false,
    ): List<AnimeItem> {
        fun preferLanguageVariant(items: List<AnimeItem>): List<AnimeItem> {
            val byId = LinkedHashMap<String, AnimeItem>()
            for (item in items) {
                val wantedDub = existingLocalLanguageById[item.id] ?: prefersDub
                val existing = byId[item.id]
                if (existing == null || (item.isDub == wantedDub && existing.isDub != wantedDub)) {
                    byId[item.id] = item
                }
            }
            return SearchUtils.sortAnimeItems(byId.values.toList())
        }

        // 0. Strict movie pipeline: never match TV series, never contradict known ARM IDs, enforce year proximity
        if (isMovie) {
            val movieTyped = allCandidates.filter { cand ->
                cand.type.equals("Movie", ignoreCase = true) ||
                    cand.type.equals("OVA", ignoreCase = true) ||
                    cand.type.equals("Special", ignoreCase = true) ||
                    cand.type.equals("ONA", ignoreCase = true)
            }
            if (movieTyped.isEmpty()) return emptyList()

            val armAnilistIds = armMappings.mapNotNull { it.anilistId }.toSet()
            val armMalIds = armMappings.mapNotNull { it.malId }.toSet()
            if (armAnilistIds.isNotEmpty() || armMalIds.isNotEmpty()) {
                val idMatched = movieTyped.filter { cand ->
                    (cand.anilistId > 0 && cand.anilistId in armAnilistIds) ||
                        (cand.malId > 0 && cand.malId in armMalIds)
                }
                if (idMatched.isNotEmpty()) {
                    return listOf(preferLanguageVariant(idMatched).first())
                }
            }

            // Exclude candidates whose known non-zero AniList/MAL ID explicitly contradicts ARM's IDs
            val compatiblePool = movieTyped.filter { cand ->
                val contradictsAnilist = armAnilistIds.isNotEmpty() && cand.anilistId > 0 && cand.anilistId !in armAnilistIds
                val contradictsMal = armMalIds.isNotEmpty() && cand.malId > 0 && cand.malId !in armMalIds
                val yearOk = importedYear == null || cand.year == null || kotlin.math.abs(importedYear - cand.year) <= 1
                !contradictsAnilist && !contradictsMal && yearOk
            }
            if (compatiblePool.isEmpty()) return emptyList()

            // Check Italian trilogy chapter markers (Capitolo I / II / III) for movies like Berserk Golden Age
            val chapterRoman = Regex("""\b(?:capitolo|parte|part)\s+(III|II|I|3|2|1)\b""", RegexOption.IGNORE_CASE)
                .find(cleanShowTitle)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
                ?.let { when (it) { "1" -> "I"; "2" -> "II"; "3" -> "III"; else -> it } }

            val scored = compatiblePool.mapNotNull { cand ->
                val candTitles = listOfNotNull(
                    SuiteTvIntegration.cleanMovieTitleForSuiteTv(cand.title),
                    cand.title,
                    cand.titleIt,
                    cand.titleJa,
                )
                val fullScore = SearchUtils.scoreQueryAgainstTitles(cleanShowTitle, candTitles)
                val subQuery = cleanShowTitle.substringAfter(": ", "")
                    .ifBlank { cleanShowTitle.substringAfter(" - ", "") }
                    .trim()
                val subScore = if (subQuery.length >= 6) {
                    SearchUtils.scoreQueryAgainstTitles(subQuery, candTitles)
                } else {
                    0.0
                }
                val chapterBonus = if (chapterRoman != null) {
                    val hasChapter = Regex("""\b$chapterRoman\b""").containsMatchIn(cand.title)
                    if (hasChapter) 0.35 else -0.40
                } else {
                    0.0
                }
                val yearBonus = if (importedYear != null && cand.year == importedYear) 0.10 else 0.0
                val bestScore = maxOf(fullScore, subScore) + chapterBonus + yearBonus
                if (bestScore >= 0.78) cand to bestScore else null
            }.sortedByDescending { it.second }

            val bestMovie = scored.firstOrNull()?.first ?: return emptyList()
            val sameIdPool = compatiblePool.filter { it.id == bestMovie.id }
            return listOf(preferLanguageVariant(sameIdPool).first())
        }

        // 1. Exact AniList / MAL ID matching from ARM for this TVDB season (when candidates carry IDs)
        val seasonArm = armMappings.filter { it.tvdbSeason == seasonNumber }
            .ifEmpty { armMappings.filter { it.tvdbSeason == null } }
        if (seasonArm.isNotEmpty()) {
            val anilistIds = seasonArm.mapNotNull { it.anilistId }.toSet()
            val malIds = seasonArm.mapNotNull { it.malId }.toSet()
            val idMatched = allCandidates.filter { cand ->
                (cand.anilistId > 0 && cand.anilistId in anilistIds) ||
                    (cand.malId > 0 && cand.malId in malIds)
            }
            if (idMatched.isNotEmpty()) {
                val matchedList = preferLanguageVariant(idMatched).toMutableList()
                val matchedIds = matchedList.map { it.id }.toMutableSet()
                val capacityOf = { list: List<AnimeItem> ->
                    list.sumOf { c ->
                        val tot = c.totalEpisodes?.takeIf { it > 0 }
                        if (tot != null && c.releasedEpisodes == tot + 1) tot
                        else maxOf(c.releasedEpisodes, tot ?: 0)
                    }
                }

                // 1a. Append un-ID'd or subsequent Part/Cour candidates in allCandidates (e.g. JoJo Stone Ocean Part 3
                // where AnimeUnity anilistId=0, or Baki-dou Part 2 not yet in ARM) when watchedMaxEp > capacity
                if (watchedMaxEp > capacityOf(matchedList) || matchedList.size < seasonArm.size) {
                    val baseAnchor = SearchUtils.normalizeSearchText(
                        matchedList.first().title
                            .replace(Regex("""\b(?:part|parte|cour|stage)\s*\d+\b.*$""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""\((?:ITA|SUB)\)""", RegexOption.IGNORE_CASE), "")
                    )
                    val continuationRegex = Regex("""\b(?:part|parte|cour|2nd|3rd|final\s+chapters)\b""", RegexOption.IGNORE_CASE)
                    val extras = preferLanguageVariant(
                        allCandidates.filter { cand ->
                            cand.id !in matchedIds &&
                                (cand.type.equals("TV", true) || cand.type.equals("ONA", true) || cand.type.equals("TV Short", true)) &&
                                continuationRegex.containsMatchIn(cand.title) &&
                                baseAnchor.length >= 4 &&
                                SearchUtils.normalizeSearchText(cand.title).startsWith(baseAnchor)
                        }
                    )
                    for (ex in extras) {
                        if (watchedMaxEp <= capacityOf(matchedList) && matchedList.size >= seasonArm.size) break
                        if (matchedIds.add(ex.id)) {
                            matchedList.add(ex)
                        }
                    }
                }

                // 1b. Single-Suite-TV-season spillover across multiple ARM seasons (e.g. Komi S1 1..24 -> S1+S2,
                // Call of the Night promoted 1..22 -> S1+S2)
                if (isOnlySeasonInGroup && watchedMaxEp > capacityOf(matchedList)) {
                    val laterSeasonNums = armMappings
                        .mapNotNull { it.tvdbSeason }
                        .filter { it > seasonNumber }
                        .distinct()
                        .sorted()
                    for (nextS in laterSeasonNums) {
                        if (watchedMaxEp <= capacityOf(matchedList)) break
                        val nextArm = armMappings.filter { it.tvdbSeason == nextS }
                        val nextAl = nextArm.mapNotNull { it.anilistId }.toSet()
                        val nextMal = nextArm.mapNotNull { it.malId }.toSet()
                        val nextHits = preferLanguageVariant(
                            allCandidates.filter { cand ->
                                cand.id !in matchedIds && (
                                    (cand.anilistId > 0 && cand.anilistId in nextAl) ||
                                        (cand.malId > 0 && cand.malId in nextMal)
                                    )
                            }
                        )
                        for (nh in nextHits) {
                            if (matchedIds.add(nh.id)) {
                                matchedList.add(nh)
                            }
                        }
                    }
                }

                return matchedList
            }
        }

        // 2. High-confidence title & ARM multi-cour chronological mapping
        val mainline = resolveMainlineCandidates(cleanShowTitle, false, allCandidates, prefersDub, existingLocalLanguageById)
        if (mainline.isEmpty()) return emptyList()

        val armSeasonCounts = armMappings
            .filter {
                val s = it.tvdbSeason
                s != null && s > 0 &&
                    !it.media.equals("MOVIE", ignoreCase = true) &&
                    !it.media.equals("OVA", ignoreCase = true) &&
                    !it.media.equals("SPECIAL", ignoreCase = true)
            }
            .groupBy { it.tvdbSeason!! }
            .mapValues { (_, list) ->
                list.mapNotNull { it.anilistId ?: it.malId }.distinct().size.coerceAtLeast(1)
            }

        val seasonCourCount = armSeasonCounts[seasonNumber]
        if (seasonCourCount != null) {
            val offsetBefore = armSeasonCounts.filterKeys { it in 1 until seasonNumber }.values.sum()
            if (seasonCourCount > 1 && offsetBefore + seasonCourCount <= mainline.size) {
                return mainline.subList(offsetBefore, offsetBefore + seasonCourCount)
            }
            if (seasonCourCount == 1 && offsetBefore != seasonNumber - 1 && offsetBefore in mainline.indices) {
                return listOf(mainline[offsetBefore])
            }
        }

        val explicit = mainline.firstOrNull { SuiteTvIntegration.extractSeasonNumber(it.title) == seasonNumber }
        if (explicit != null) return listOf(explicit)
        val idx = (seasonNumber - 1).coerceIn(0, mainline.lastIndex)
        return listOf(mainline[idx])
    }

    fun exportSuiteTvHistoryToUri(contentResolver: ContentResolver, uri: Uri) {
        if (_isExportingSuiteTv.value || _isImportingSuiteTv.value) return
        viewModelScope.launch {
            _isExportingSuiteTv.value = true
            _suiteTvSyncProgress.value = "Preparazione export Suite TV (.zip)..."
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val histList = history.value
                    val favList = favorites.value
                    val allAnimeByKey = LinkedHashMap<String, AnimeItem>()
                    for (h in histList) allAnimeByKey[h.uniqueKey] = h.anime
                    for (f in favList) allAnimeByKey.putIfAbsent(f.uniqueKey, f)

                    // Phase 1: Sequentially enrich any anime missing AniList/MAL IDs with polite pacing
                    val enrichedByKey = LinkedHashMap<String, AnimeItem>(allAnimeByKey.size)
                    var animeUnityCalls = 0
                    var exportRateLimited = false
                    val entriesList = allAnimeByKey.entries.toList()
                    for ((idx, entry) in entriesList.withIndex()) {
                        val (key, anime) = entry
                        if (!exportRateLimited && anime.anilistId == 0 && anime.malId == 0 && anime.id.isNotBlank()) {
                            _suiteTvSyncProgress.value = "Recupero metadati (${idx + 1}/${entriesList.size})..."
                            if (animeUnityCalls > 0) delay(350L)
                            animeUnityCalls++
                            val enriched = try {
                                client.getAnimeDetails(anime.id, anime.isDub)
                            } catch (_: RateLimitedException) {
                                exportRateLimited = true
                                anime
                            } catch (_: IOException) {
                                anime
                            }
                            enrichedByKey[key] = enriched
                        } else {
                            enrichedByKey[key] = anime
                        }
                    }

                    // Phase 2: Parallel Suite TV ID resolution via third-party ARM API
                    val resolvedTargets = ConcurrentHashMap<String, ResolvedSuiteTvTarget>()
                    val total = enrichedByKey.size
                    val done = AtomicInteger(0)
                    val semaphore = Semaphore(4)

                    coroutineScope {
                        enrichedByKey.entries.map { (key, enriched) ->
                            async {
                                semaphore.withPermit {
                                    val idx = done.incrementAndGet()
                                    _suiteTvSyncProgress.value = "Mappatura Suite TV ($idx/$total)..."
                                    val target = runCatchingCancellable {
                                        SuiteTvIntegration.resolveSuiteTvTarget(thirdPartyHttpClient, enriched)
                                    }.getOrNull()
                                    if (target != null) {
                                        resolvedTargets[key] = target
                                    }
                                }
                            }
                        }.awaitAll()
                    }

                    val export = SuiteTvIntegration.buildNativeSuiteTvZip(
                        history = histList,
                        favorites = favList,
                        resolvedTargetsByKey = resolvedTargets,
                        userProfile = userProfile.value,
                        appVersion = BuildConfig.VERSION_NAME,
                        appBuild = BuildConfig.VERSION_CODE,
                    )
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(export.zipBytes)
                    } ?: error("Impossibile scrivere sul file selezionato")
                    export
                }
            }
            _isExportingSuiteTv.value = false
            _suiteTvSyncProgress.value = null
            _settingsFeedback.value = result.fold(
                onSuccess = { exp ->
                    if (exp.showCount == 0 && exp.movieCount == 0) {
                        "Archivio Suite TV creato, ma non risultano ancora anime mappati nella libreria."
                    } else {
                        "Esportati ${exp.showCount} anime (${exp.episodeCount} episodi) nel formato nativo Suite TV (.zip)!"
                    }
                },
                onFailure = { "Errore esportazione Suite TV: ${it.message}" },
            )
        }
    }

    fun exportBackupToUri(contentResolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val payload = buildBackupJson()
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("Impossibile scrivere sul file selezionato")
                }
            }
            _settingsFeedback.value = result.fold(
                onSuccess = { "Backup esportato con successo!" },
                onFailure = { "Errore esportazione backup: ${it.message}" },
            )
        }
    }

    fun importBackupFromUri(contentResolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val rawText = readBoundedUtf8(contentResolver, uri, MAX_BACKUP_IMPORT_BYTES)
                    importBackupJson(rawText).getOrThrow()
                }
            }
            _settingsFeedback.value = result.fold(
                onSuccess = { it },
                onFailure = { "File backup non valido: ${it.message}" },
            )
        }
    }

    private fun readBoundedUtf8(contentResolver: ContentResolver, uri: Uri, maxBytes: Int): String =
        readBoundedBytes(contentResolver, uri, maxBytes).toString(Charsets.UTF_8)

    private fun readBoundedBytes(contentResolver: ContentResolver, uri: Uri, maxBytes: Int): ByteArray {
        val stream = contentResolver.openInputStream(uri)
            ?: throw IOException("Impossibile leggere il file selezionato")
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("File troppo grande (limite massimo ${maxBytes / (1024 * 1024)} MB)")
                }
                out.write(buf, 0, read)
            }
            return out.toByteArray()
        }
    }

    fun buildBackupJson(): String {
        val data = AppBackupData(
            schemaVersion = 4,
            exportedAt = System.currentTimeMillis(),
            settings = settings.value,
            history = history.value,
            favorites = favorites.value,
            trackedNotifications = trackedNotificationPrefs.value,
            profile = userProfile.value,
        )
        return backupJson.encodeToString(data)
    }

    fun importBackupJson(rawText: String): Result<String> {
        return runCatching {
            val parsed = backupJson.decodeFromString<AppBackupData>(rawText)
            historyRepo.mergeImport(parsed.history)
            favoritesRepo.mergeImport(parsed.favorites)
            trackedRepo.mergeImport(parsed.trackedNotifications)
            settingsRepo.replace(parsed.settings)
            if (parsed.profile.updatedAtMs > 0L || parsed.profile.hasCompletedOnboarding) {
                profileRepo.replace(parsed.profile.copy(hasCompletedOnboarding = true))
            }
            syncMetaRepo.recordFavoritesImported(parsed.favorites.map { it.uniqueKey })
            syncMetaRepo.recordPortablePrefsUpdated()
            scheduleAutoCloudSync()
            notificationManager.syncPeriodicSchedule(
                enabled = parsed.settings.notifyFavoriteEpisodes,
                intervalHours = parsed.settings.notifyCheckIntervalHours,
            )
            _searchState.update { it.copy(recentQueries = parsed.settings.recentQueries) }
            "Ripristino completato: ${parsed.history.size} cronologia, ${parsed.favorites.size} preferiti."
        }
    }

    private fun clearAppCache() {
        viewModelScope.launch {
            val remaining = withContext(Dispatchers.IO) {
                deleteDirContent(cacheDir)
                computeDirBytes(cacheDir)
            }
            _cacheSizeBytes.value = remaining
            _settingsFeedback.value = "Cache svuotata con successo."
        }
    }

    private fun computeDirBytes(dir: File): Long {
        var total = 0L
        dir.listFiles()?.forEach { f ->
            total += if (f.isDirectory) computeDirBytes(f) else f.length()
        }
        return total
    }

    private fun deleteDirContent(dir: File) {
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) {
                deleteDirContent(f)
                f.delete()
            } else {
                f.delete()
            }
        }
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (_updateState.value.isChecking || _updateState.value.isDownloading) return
        updateJob?.cancel()
        _updateState.update {
            it.copy(
                isChecking = true,
                statusMessage = if (manual) "Controllo aggiornamenti su GitHub..." else it.statusMessage,
            )
        }
        updateJob = viewModelScope.launch {
            runCatchingCancellable { updater.checkForUpdate() }
                .onSuccess { info ->
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = info,
                            showDialog = info != null,
                            statusMessage = when {
                                info != null -> "Nuova versione ${info.tagName} disponibile!"
                                manual -> "L'app è già aggiornata all'ultima versione."
                                else -> null
                            },
                        )
                    }
                }
                .onFailure { err ->
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = if (manual) {
                                "Impossibile verificare aggiornamenti (${err.message ?: "rete non disponibile"})."
                            } else {
                                null
                            },
                        )
                    }
                }
        }
    }

    fun showUpdateDialog() {
        if (_updateState.value.availableUpdate != null) {
            _updateState.update { it.copy(showDialog = true) }
        }
    }

    fun dismissUpdateDialog() {
        if (!_updateState.value.isDownloading) {
            _updateState.update { it.copy(showDialog = false, needsInstallPermission = false) }
        }
    }

    fun downloadAndInstallUpdate() {
        val info = _updateState.value.availableUpdate ?: return
        if (_updateState.value.isDownloading) return

        val existingApk = _updateState.value.pendingApkFile
        if (existingApk != null && existingApk.exists()) {
            if (updater.canInstallPackages()) {
                _updateState.update { it.copy(needsInstallPermission = false) }
                updater.launchApkInstaller(existingApk)
            } else {
                updater.openInstallPermissionSettings()
            }
            return
        }

        updateJob = viewModelScope.launch {
            _updateState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = info.sizeBytes,
                    statusMessage = "Download e verifica SHA-256 ${info.tagName}...",
                    needsInstallPermission = false,
                )
            }
            runCatchingCancellable {
                updater.downloadUpdateApk(info) { frac, dl, tot ->
                    _updateState.update {
                        it.copy(
                            downloadProgress = frac,
                            downloadedBytes = dl,
                            totalBytes = tot,
                        )
                    }
                }
            }.onSuccess { apkFile ->
                if (updater.canInstallPackages()) {
                    _updateState.update {
                        it.copy(
                            isDownloading = false,
                            pendingApkFile = apkFile,
                            statusMessage = "Firma & SHA-256 verificati. Avvio installazione...",
                        )
                    }
                    updater.launchApkInstaller(apkFile)
                } else {
                    _updateState.update {
                        it.copy(
                            isDownloading = false,
                            pendingApkFile = apkFile,
                            needsInstallPermission = true,
                            statusMessage = "Abilita 'Consenti da questa sorgente' per completare l'aggiornamento.",
                        )
                    }
                    updater.openInstallPermissionSettings()
                }
            }.onFailure { err ->
                _updateState.update {
                    it.copy(
                        isDownloading = false,
                        statusMessage = "Aggiornamento bloccato/fallito: ${err.message}",
                    )
                }
            }
        }
    }
}
