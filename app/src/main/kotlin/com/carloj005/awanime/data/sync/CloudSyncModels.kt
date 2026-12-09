package com.carloj005.awanime.data.sync

import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AppSettings
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.ThemeMode
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.storage.JsonFileStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

const val CLOUD_SYNC_SCHEMA_VERSION = 1
const val CLOUD_MAX_CHUNK_BYTES = 700_000
const val CLOUD_MAX_CHUNKS = 25
private const val TOMBSTONE_MAX_KEYS = 1000
private const val TOMBSTONE_MAX_AGE_MS = 180L * 86_400_000L

@Serializable
data class FavoriteSyncStamp(
    val isFavorite: Boolean,
    val updatedAt: Long,
)

@Serializable
data class LocalSyncMetadata(
    val lastSyncedUid: String? = null,
    val lastSyncedAtMs: Long = 0L,
    val lastRemoteUpdatedAtMs: Long = 0L,
    val removedTrackerKeys: Map<String, Long> = emptyMap(),
    val favoriteStamps: Map<String, FavoriteSyncStamp> = emptyMap(),
    val notifStamps: Map<String, FavoriteSyncStamp> = emptyMap(),
    val portablePrefsUpdatedAtMs: Long = 0L,
)

class SyncMetadataRepository(
    filesDir: File,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val store = JsonFileStore(
        file = File(filesDir, "sync_meta.json"),
        serializer = LocalSyncMetadata.serializer(),
        defaultValue = LocalSyncMetadata(),
        ioDispatcher = ioDispatcher,
    )

    val metadata: StateFlow<LocalSyncMetadata> = store.state

    suspend fun awaitLoaded(): LocalSyncMetadata = store.awaitLoaded()

    fun replace(next: LocalSyncMetadata) {
        store.update { next }
    }

    fun recordFavoriteToggled(
        uniqueKey: String,
        isFavorite: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { cur ->
            val nextFavs = LinkedHashMap(cur.favoriteStamps)
            nextFavs[uniqueKey] = FavoriteSyncStamp(isFavorite = isFavorite, updatedAt = nowMs)
            val nextRemoved = if (isFavorite && uniqueKey in cur.removedTrackerKeys) {
                cur.removedTrackerKeys - uniqueKey
            } else {
                cur.removedTrackerKeys
            }
            cur.copy(
                favoriteStamps = nextFavs,
                removedTrackerKeys = nextRemoved,
            )
        }
    }

    fun recordFavoritesImported(
        keys: Collection<String>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (keys.isEmpty()) return
        store.update { cur ->
            val nextFavs = LinkedHashMap(cur.favoriteStamps)
            val nextRemoved = LinkedHashMap(cur.removedTrackerKeys)
            for (key in keys) {
                val existing = nextFavs[key]
                if (existing == null || !existing.isFavorite || nowMs > existing.updatedAt) {
                    nextFavs[key] = FavoriteSyncStamp(isFavorite = true, updatedAt = nowMs)
                }
                nextRemoved.remove(key)
            }
            cur.copy(
                favoriteStamps = nextFavs,
                removedTrackerKeys = nextRemoved,
            )
        }
    }

    fun recordTrackerRemoved(
        uniqueKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { cur ->
            val nextRemoved = LinkedHashMap(cur.removedTrackerKeys)
            nextRemoved[uniqueKey] = maxOf(nextRemoved[uniqueKey] ?: 0L, nowMs)
            val nextFavs = LinkedHashMap(cur.favoriteStamps)
            nextFavs[uniqueKey] = FavoriteSyncStamp(isFavorite = false, updatedAt = nowMs)
            cur.copy(
                removedTrackerKeys = pruneMapByAgeAndSize(nextRemoved, nowMs),
                favoriteStamps = nextFavs,
            )
        }
    }

    fun recordTrackerActive(
        uniqueKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { cur ->
            val removedAt = cur.removedTrackerKeys[uniqueKey] ?: return@update cur
            if (nowMs >= removedAt) {
                cur.copy(removedTrackerKeys = cur.removedTrackerKeys - uniqueKey)
            } else {
                cur
            }
        }
    }

    fun recordNotifToggled(
        uniqueKey: String,
        enabled: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { cur ->
            val nextNotifs = LinkedHashMap(cur.notifStamps)
            nextNotifs[uniqueKey] = FavoriteSyncStamp(isFavorite = enabled, updatedAt = nowMs)
            cur.copy(notifStamps = nextNotifs)
        }
    }

    fun recordPortablePrefsUpdated(nowMs: Long = System.currentTimeMillis()) {
        store.update { cur ->
            cur.copy(portablePrefsUpdatedAtMs = maxOf(cur.portablePrefsUpdatedAtMs, nowMs))
        }
    }

    fun markSyncCompleted(
        uid: String,
        syncedAtMs: Long,
        remoteUpdatedAtMs: Long,
    ) {
        store.update { cur ->
            cur.copy(
                lastSyncedUid = uid,
                lastSyncedAtMs = syncedAtMs,
                lastRemoteUpdatedAtMs = remoteUpdatedAtMs,
            )
        }
    }

    fun clearRemoteWatermark() {
        store.update { cur ->
            cur.copy(
                lastSyncedUid = null,
                lastSyncedAtMs = 0L,
                lastRemoteUpdatedAtMs = 0L,
            )
        }
    }

    suspend fun flush() = store.flush()
}

@Serializable
data class CompactWatchedEpisodes(
    val completedAtByNum: Map<String, Long> = emptyMap(),
    val defaultDurationMs: Long = 0L,
    val partialEpisodes: List<EpisodeProgress> = emptyList(),
) {
    fun toEpisodeProgressMap(
        currentEpisodeNum: String,
        currentVideoId: String,
        fallbackDurationMs: Long,
    ): Map<String, EpisodeProgress> {
        val result = LinkedHashMap<String, EpisodeProgress>(completedAtByNum.size + partialEpisodes.size)
        val epDuration = defaultDurationMs.takeIf { it > 0L } ?: fallbackDurationMs.coerceAtLeast(0L)
        for ((epNum, completedAt) in completedAtByNum) {
            result[epNum] = EpisodeProgress(
                episodeNum = epNum,
                videoId = if (epNum == currentEpisodeNum) currentVideoId else "",
                positionMs = 0L,
                durationMs = epDuration,
                completed = true,
                updatedAt = completedAt,
            )
        }
        for (partial in partialEpisodes) {
            result[partial.episodeNum] = partial
        }
        return result
    }

    companion object {
        fun fromEpisodeProgressMap(
            map: Map<String, EpisodeProgress>,
            fallbackDurationMs: Long,
        ): CompactWatchedEpisodes {
            if (map.isEmpty()) {
                return CompactWatchedEpisodes(defaultDurationMs = fallbackDurationMs.coerceAtLeast(0L))
            }
            val completedMap = LinkedHashMap<String, Long>()
            val partials = ArrayList<EpisodeProgress>()
            var bestDuration = fallbackDurationMs.coerceAtLeast(0L)
            for ((epNum, ep) in map) {
                if (ep.completed && ep.positionMs == 0L) {
                    completedMap[epNum] = ep.updatedAt
                    if (ep.durationMs > 0L && bestDuration == 0L) {
                        bestDuration = ep.durationMs
                    }
                } else {
                    partials.add(ep)
                }
            }
            return CompactWatchedEpisodes(
                completedAtByNum = completedMap,
                defaultDurationMs = bestDuration,
                partialEpisodes = partials,
            )
        }
    }
}

@Serializable
data class CompactCloudHistoryEntry(
    val anime: AnimeItem,
    val currentEpisodeNum: String = "",
    val currentVideoId: String = "",
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val isAtLatestEpisode: Boolean = false,
    val hiddenFromContinueWatching: Boolean = false,
    val updatedAt: Long = 0L,
    val newEpisodeDetectedAt: Long = 0L,
    val episodes: CompactWatchedEpisodes = CompactWatchedEpisodes(),
    val trackerStatus: TrackerStatus? = null,
    val userRating: Int? = null,
    val rewatchCount: Int = 0,
    val personalNote: String = "",
    val statusUpdatedAt: Long = 0L,
    val metaUpdatedAt: Long = 0L,
) {
    fun toWatchHistoryEntry(): WatchHistoryEntry = WatchHistoryEntry(
        anime = anime,
        currentEpisodeNum = currentEpisodeNum,
        currentVideoId = currentVideoId,
        progressMs = progressMs,
        durationMs = durationMs,
        completed = completed,
        isAtLatestEpisode = isAtLatestEpisode,
        hiddenFromContinueWatching = hiddenFromContinueWatching,
        updatedAt = updatedAt,
        newEpisodeDetectedAt = newEpisodeDetectedAt,
        episodesProgress = episodes.toEpisodeProgressMap(
            currentEpisodeNum = currentEpisodeNum,
            currentVideoId = currentVideoId,
            fallbackDurationMs = durationMs,
        ),
        trackerStatus = trackerStatus,
        userRating = userRating,
        rewatchCount = rewatchCount,
        personalNote = personalNote,
        statusUpdatedAt = statusUpdatedAt,
        metaUpdatedAt = metaUpdatedAt,
    )

    companion object {
        fun fromEntry(entry: WatchHistoryEntry): CompactCloudHistoryEntry = CompactCloudHistoryEntry(
            anime = stripTransientPlot(entry.anime),
            currentEpisodeNum = entry.currentEpisodeNum,
            currentVideoId = entry.currentVideoId,
            progressMs = entry.progressMs,
            durationMs = entry.durationMs,
            completed = entry.completed,
            isAtLatestEpisode = entry.isAtLatestEpisode,
            hiddenFromContinueWatching = entry.hiddenFromContinueWatching,
            updatedAt = entry.updatedAt,
            newEpisodeDetectedAt = entry.newEpisodeDetectedAt,
            episodes = CompactWatchedEpisodes.fromEpisodeProgressMap(
                map = entry.episodesProgress,
                fallbackDurationMs = entry.durationMs,
            ),
            trackerStatus = entry.trackerStatus,
            userRating = entry.userRating,
            rewatchCount = entry.rewatchCount,
            personalNote = entry.personalNote,
            statusUpdatedAt = entry.statusUpdatedAt,
            metaUpdatedAt = entry.metaUpdatedAt,
        )
    }
}

@Serializable
data class PortableCloudSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColors: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val autoPipEnabled: Boolean = true,
    val notifyFavoriteEpisodes: Boolean = false,
    val notifyCheckIntervalHours: Int = 3,
    val suiteTvQuickAction: Boolean = true,
    val updatedAtMs: Long = 0L,
) {
    fun applyTo(base: AppSettings): AppSettings = base.copy(
        themeMode = themeMode,
        dynamicColors = dynamicColors,
        autoSkipIntro = autoSkipIntro,
        autoSkipOutro = autoSkipOutro,
        autoPipEnabled = autoPipEnabled,
        notifyFavoriteEpisodes = notifyFavoriteEpisodes,
        notifyCheckIntervalHours = notifyCheckIntervalHours,
        suiteTvQuickAction = suiteTvQuickAction,
    )

    companion object {
        fun fromSettings(settings: AppSettings, updatedAtMs: Long): PortableCloudSettings =
            PortableCloudSettings(
                themeMode = settings.themeMode,
                dynamicColors = settings.dynamicColors,
                autoSkipIntro = settings.autoSkipIntro,
                autoSkipOutro = settings.autoSkipOutro,
                autoPipEnabled = settings.autoPipEnabled,
                notifyFavoriteEpisodes = settings.notifyFavoriteEpisodes,
                notifyCheckIntervalHours = settings.notifyCheckIntervalHours,
                suiteTvQuickAction = settings.suiteTvQuickAction,
                updatedAtMs = updatedAtMs,
            )
    }
}

@Serializable
data class CloudUserProfile(
    val displayName: String = "",
    val username: String = "",
    val bio: String = "",
    val avatarPreset: AvatarPreset = AvatarPreset.SHADOW_HUNTER,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
    val showcaseAnimeKeys: List<String> = emptyList(),
    val favoriteCharacter: FavoriteCharacterInfo? = null,
    val updatedAtMs: Long = 0L,
) {
    fun toUserProfile(localAvatarFallback: String?, hasCompletedOnboarding: Boolean): UserProfile =
        UserProfile(
            hasCompletedOnboarding = hasCompletedOnboarding,
            displayName = displayName,
            username = username,
            bio = bio,
            avatarPreset = avatarPreset,
            avatarUrl = avatarUrl?.takeIf { it.isNotBlank() } ?: localAvatarFallback,
            bannerUrl = bannerUrl,
            showcaseAnimeKeys = showcaseAnimeKeys,
            favoriteCharacter = favoriteCharacter,
            updatedAtMs = updatedAtMs,
        )

    companion object {
        fun fromUserProfile(profile: UserProfile): CloudUserProfile {
            // Only sync HTTPS avatar URLs across devices (local file paths don't exist on other phones)
            val portableAvatar = profile.avatarUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            return CloudUserProfile(
                displayName = profile.displayName,
                username = profile.username,
                bio = profile.bio,
                avatarPreset = profile.avatarPreset,
                avatarUrl = portableAvatar,
                bannerUrl = profile.bannerUrl?.takeIf { it.startsWith("https://", ignoreCase = true) },
                showcaseAnimeKeys = profile.showcaseAnimeKeys.take(3),
                favoriteCharacter = profile.favoriteCharacter,
                updatedAtMs = profile.updatedAtMs,
            )
        }
    }
}

@Serializable
data class CloudSyncPayload(
    val schemaVersion: Int = CLOUD_SYNC_SCHEMA_VERSION,
    val updatedAtMs: Long = 0L,
    val history: List<CompactCloudHistoryEntry> = emptyList(),
    val favorites: List<AnimeItem> = emptyList(),
    val favoriteStamps: Map<String, FavoriteSyncStamp> = emptyMap(),
    val removedTrackerKeys: Map<String, Long> = emptyMap(),
    val notifPrefs: TrackedNotificationPrefs = TrackedNotificationPrefs(),
    val notifStamps: Map<String, FavoriteSyncStamp> = emptyMap(),
    val portableSettings: PortableCloudSettings? = null,
    val userProfile: CloudUserProfile? = null,
)

@Serializable
data class CloudHistoryChunk(
    val entries: List<CompactCloudHistoryEntry> = emptyList(),
)

data class EncodedCloudSnapshot(
    val inlinePayloadJson: String,
    val chunks: List<String>,
    val entryCount: Int,
    val favoritesCount: Int,
    val updatedAtMs: Long,
)

@OptIn(ExperimentalSerializationApi::class)
object CloudChunkCodec {
    val json: Json = Json {
        encodeDefaults = false
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun encode(
        payload: CloudSyncPayload,
        maxChunkBytes: Int = CLOUD_MAX_CHUNK_BYTES,
    ): EncodedCloudSnapshot {
        val fullJson = json.encodeToString(payload)
        if (fullJson.toByteArray(Charsets.UTF_8).size <= maxChunkBytes) {
            return EncodedCloudSnapshot(
                inlinePayloadJson = fullJson,
                chunks = emptyList(),
                entryCount = payload.history.size,
                favoritesCount = payload.favorites.size,
                updatedAtMs = payload.updatedAtMs,
            )
        }

        val headerOnly = payload.copy(history = emptyList())
        val headerJson = json.encodeToString(headerOnly)
        val encodedChunks = ArrayList<String>()
        val currentBatch = ArrayList<CompactCloudHistoryEntry>()
        var approxBatchBytes = 32

        fun flushBatch() {
            if (currentBatch.isEmpty()) return
            if (encodedChunks.size >= CLOUD_MAX_CHUNKS) return
            encodedChunks.add(json.encodeToString(CloudHistoryChunk(currentBatch.toList())))
            currentBatch.clear()
            approxBatchBytes = 32
        }

        for (entry in payload.history) {
            val entryBytes = json.encodeToString(entry).toByteArray(Charsets.UTF_8).size + 2
            if (currentBatch.isNotEmpty() && approxBatchBytes + entryBytes > maxChunkBytes) {
                flushBatch()
            }
            currentBatch.add(entry)
            approxBatchBytes += entryBytes
        }
        flushBatch()

        return EncodedCloudSnapshot(
            inlinePayloadJson = headerJson,
            chunks = encodedChunks,
            entryCount = payload.history.size,
            favoritesCount = payload.favorites.size,
            updatedAtMs = payload.updatedAtMs,
        )
    }

    fun decode(
        inlinePayloadJson: String,
        chunkJsons: List<String> = emptyList(),
    ): CloudSyncPayload {
        val header = json.decodeFromString<CloudSyncPayload>(inlinePayloadJson)
        if (chunkJsons.isEmpty()) return header
        val byKey = LinkedHashMap<String, CompactCloudHistoryEntry>()
        for (entry in header.history) {
            byKey[entry.anime.uniqueKey] = entry
        }
        for (rawChunk in chunkJsons) {
            if (rawChunk.isBlank()) continue
            val chunk = json.decodeFromString<CloudHistoryChunk>(rawChunk)
            for (entry in chunk.entries) {
                byKey[entry.anime.uniqueKey] = entry
            }
        }
        return header.copy(history = byKey.values.toList())
    }
}

data class MergedSyncState(
    val history: List<WatchHistoryEntry>,
    val favorites: List<AnimeItem>,
    val notifPrefs: TrackedNotificationPrefs,
    val settings: AppSettings,
    val profile: UserProfile,
    val metadata: LocalSyncMetadata,
    val payloadToPush: CloudSyncPayload,
    val shouldPushToCloud: Boolean,
)

object CloudSyncMerger {
    fun merge(
        localHistory: List<WatchHistoryEntry>,
        localFavorites: List<AnimeItem>,
        localNotifPrefs: TrackedNotificationPrefs,
        localSettings: AppSettings,
        localProfile: UserProfile = UserProfile(),
        localMeta: LocalSyncMetadata,
        remotePayload: CloudSyncPayload?,
        nowMs: Long = System.currentTimeMillis(),
    ): MergedSyncState {
        val remoteHistory = remotePayload?.history?.map { it.toWatchHistoryEntry() }.orEmpty()
        val remoteFavorites = remotePayload?.favorites.orEmpty()

        // 1. Merge tombstones (max timestamp wins)
        val mergedRemoved = LinkedHashMap<String, Long>()
        for ((k, ts) in localMeta.removedTrackerKeys) {
            mergedRemoved[k] = ts
        }
        if (remotePayload != null) {
            for ((k, ts) in remotePayload.removedTrackerKeys) {
                mergedRemoved[k] = maxOf(mergedRemoved[k] ?: 0L, ts)
            }
        }

        // 2. Merge watch history + tracker entries
        val localByKey = localHistory.associateBy { it.uniqueKey }
        val remoteByKey = remoteHistory.associateBy { it.uniqueKey }
        val allHistoryKeys = LinkedHashSet<String>(localByKey.size + remoteByKey.size).apply {
            addAll(localByKey.keys)
            addAll(remoteByKey.keys)
        }

        val mergedHistory = ArrayList<WatchHistoryEntry>(allHistoryKeys.size)
        for (key in allHistoryKeys) {
            val local = localByKey[key]
            val remote = remoteByKey[key]
            val candidate = when {
                local != null && remote != null -> mergeHistoryEntry(local, remote)
                local != null -> local
                remote != null -> remote
                else -> continue
            }
            val latestActivity = maxOf(candidate.updatedAt, candidate.statusUpdatedAt, candidate.metaUpdatedAt)
            val removedAt = mergedRemoved[key]
            if (removedAt != null && removedAt > latestActivity) {
                continue
            }
            // Active entry is newer than tombstone -> clear tombstone (resurrection)
            if (removedAt != null && latestActivity >= removedAt) {
                mergedRemoved.remove(key)
            }
            mergedHistory.add(candidate)
        }
        val sortedHistory = mergedHistory.sortedByDescending { it.updatedAt }
        val mergedHistoryByKey = sortedHistory.associateBy { it.uniqueKey }

        // 3. Merge favorite stamps with zero-loss implicit stamp for pre-login local favorites
        val mergedFavStamps = LinkedHashMap<String, FavoriteSyncStamp>()
        for (fav in localFavorites) {
            val existingStamp = localMeta.favoriteStamps[fav.uniqueKey]
            mergedFavStamps[fav.uniqueKey] = existingStamp ?: FavoriteSyncStamp(isFavorite = true, updatedAt = 1L)
        }
        for ((key, stamp) in localMeta.favoriteStamps) {
            val prev = mergedFavStamps[key]
            if (prev == null || stamp.updatedAt > prev.updatedAt) {
                mergedFavStamps[key] = stamp
            }
        }
        if (remotePayload != null) {
            for (fav in remoteFavorites) {
                val remoteStamp = remotePayload.favoriteStamps[fav.uniqueKey]
                    ?: FavoriteSyncStamp(isFavorite = true, updatedAt = 1L)
                val prev = mergedFavStamps[fav.uniqueKey]
                if (prev == null ||
                    remoteStamp.updatedAt > prev.updatedAt ||
                    (remoteStamp.updatedAt == prev.updatedAt && remoteStamp.isFavorite && !prev.isFavorite)
                ) {
                    mergedFavStamps[fav.uniqueKey] = remoteStamp
                }
            }
            for ((key, remoteStamp) in remotePayload.favoriteStamps) {
                val prev = mergedFavStamps[key]
                if (prev == null ||
                    remoteStamp.updatedAt > prev.updatedAt ||
                    (remoteStamp.updatedAt == prev.updatedAt && remoteStamp.isFavorite && !prev.isFavorite)
                ) {
                    mergedFavStamps[key] = remoteStamp
                }
            }
        }

        val localFavByKey = localFavorites.associateBy { it.uniqueKey }
        val remoteFavByKey = remoteFavorites.associateBy { it.uniqueKey }
        val mergedFavorites = ArrayList<AnimeItem>()
        for ((key, stamp) in mergedFavStamps) {
            val removedAt = mergedRemoved[key]
            if (removedAt != null && removedAt > stamp.updatedAt) continue
            if (!stamp.isFavorite) continue
            val localItem = localFavByKey[key]
            val remoteItem = remoteFavByKey[key]
            val historyItem = mergedHistoryByKey[key]?.anime
            val resolved = when {
                localItem != null && remoteItem != null -> mergeRichAnimeMetadata(remoteItem, localItem)
                localItem != null -> localItem
                remoteItem != null -> mergeRichAnimeMetadata(remoteItem, historyItem)
                historyItem != null -> historyItem
                else -> null
            }
            if (resolved != null) {
                mergedFavorites.add(resolved)
            }
        }

        // 4. Merge per-anime notification preferences
        val mergedNotifStamps = LinkedHashMap<String, FavoriteSyncStamp>()
        for (key in localNotifPrefs.explicitlyEnabledKeys) {
            mergedNotifStamps[key] = localMeta.notifStamps[key] ?: FavoriteSyncStamp(isFavorite = true, updatedAt = 1L)
        }
        for (key in localNotifPrefs.explicitlyMutedKeys) {
            mergedNotifStamps[key] = localMeta.notifStamps[key] ?: FavoriteSyncStamp(isFavorite = false, updatedAt = 1L)
        }
        for ((key, stamp) in localMeta.notifStamps) {
            val prev = mergedNotifStamps[key]
            if (prev == null || stamp.updatedAt > prev.updatedAt) {
                mergedNotifStamps[key] = stamp
            }
        }
        if (remotePayload != null) {
            for (key in remotePayload.notifPrefs.explicitlyEnabledKeys) {
                val rStamp = remotePayload.notifStamps[key] ?: FavoriteSyncStamp(isFavorite = true, updatedAt = 1L)
                val prev = mergedNotifStamps[key]
                if (prev == null || rStamp.updatedAt > prev.updatedAt) {
                    mergedNotifStamps[key] = rStamp
                }
            }
            for (key in remotePayload.notifPrefs.explicitlyMutedKeys) {
                val rStamp = remotePayload.notifStamps[key] ?: FavoriteSyncStamp(isFavorite = false, updatedAt = 1L)
                val prev = mergedNotifStamps[key]
                if (prev == null || rStamp.updatedAt > prev.updatedAt) {
                    mergedNotifStamps[key] = rStamp
                }
            }
            for ((key, rStamp) in remotePayload.notifStamps) {
                val prev = mergedNotifStamps[key]
                if (prev == null || rStamp.updatedAt > prev.updatedAt) {
                    mergedNotifStamps[key] = rStamp
                }
            }
        }
        val enabledNotifKeys = mergedNotifStamps.filterValues { it.isFavorite }.keys.toSet()
        val mutedNotifKeys = mergedNotifStamps.filterValues { !it.isFavorite }.keys.toSet()
        val mergedSequels = localNotifPrefs.discoveredSequelKeys +
            (remotePayload?.notifPrefs?.discoveredSequelKeys ?: emptySet())
        val mergedNotifPrefs = TrackedNotificationPrefs(
            explicitlyEnabledKeys = enabledNotifKeys,
            explicitlyMutedKeys = mutedNotifKeys,
            discoveredSequelKeys = mergedSequels,
        )

        // 5. Merge portable settings by timestamp
        val remotePortable = remotePayload?.portableSettings
        val mergedPortableUpdatedAt: Long
        val mergedSettings: AppSettings
        if (remotePortable != null && remotePortable.updatedAtMs > localMeta.portablePrefsUpdatedAtMs) {
            mergedSettings = remotePortable.applyTo(localSettings)
            mergedPortableUpdatedAt = remotePortable.updatedAtMs
        } else {
            mergedSettings = localSettings
            mergedPortableUpdatedAt = maxOf(localMeta.portablePrefsUpdatedAtMs, remotePortable?.updatedAtMs ?: 0L)
        }

        // 6. Merge UserProfile cleanly (Local -> Cloud upgrade preserves local customizations!)
        val remoteProf = remotePayload?.userProfile
        val localLocalFileAvatar = localProfile.avatarUrl?.takeIf { !it.startsWith("https://", ignoreCase = true) }
        val mergedProfile = when {
            remoteProf == null -> localProfile
            remoteProf.updatedAtMs > localProfile.updatedAtMs -> {
                remoteProf.toUserProfile(
                    localAvatarFallback = localLocalFileAvatar,
                    hasCompletedOnboarding = true,
                ).let { merged ->
                    merged.copy(
                        displayName = merged.displayName.ifBlank { localProfile.displayName },
                        username = merged.username.ifBlank { localProfile.username },
                        bio = merged.bio.ifBlank { localProfile.bio },
                        bannerUrl = merged.bannerUrl ?: localProfile.bannerUrl,
                        showcaseAnimeKeys = merged.showcaseAnimeKeys.ifEmpty { localProfile.showcaseAnimeKeys },
                        favoriteCharacter = merged.favoriteCharacter ?: localProfile.favoriteCharacter,
                    )
                }
            }
            localProfile.updatedAtMs > remoteProf.updatedAtMs -> {
                localProfile.copy(
                    hasCompletedOnboarding = true,
                    displayName = localProfile.displayName.ifBlank { remoteProf.displayName },
                    username = localProfile.username.ifBlank { remoteProf.username },
                    bio = localProfile.bio.ifBlank { remoteProf.bio },
                    avatarUrl = localProfile.avatarUrl ?: remoteProf.avatarUrl,
                    bannerUrl = localProfile.bannerUrl ?: remoteProf.bannerUrl,
                    showcaseAnimeKeys = localProfile.showcaseAnimeKeys.ifEmpty { remoteProf.showcaseAnimeKeys },
                    favoriteCharacter = localProfile.favoriteCharacter ?: remoteProf.favoriteCharacter,
                )
            }
            else -> localProfile.copy(
                hasCompletedOnboarding = true,
                displayName = localProfile.displayName.ifBlank { remoteProf.displayName },
                username = localProfile.username.ifBlank { remoteProf.username },
                bio = localProfile.bio.ifBlank { remoteProf.bio },
                avatarUrl = localProfile.avatarUrl ?: remoteProf.avatarUrl,
                bannerUrl = localProfile.bannerUrl ?: remoteProf.bannerUrl,
                showcaseAnimeKeys = localProfile.showcaseAnimeKeys.ifEmpty { remoteProf.showcaseAnimeKeys },
                favoriteCharacter = localProfile.favoriteCharacter ?: remoteProf.favoriteCharacter,
            )
        }

        val prunedRemoved = pruneMapByAgeAndSize(mergedRemoved, nowMs)
        val mergedMeta = localMeta.copy(
            removedTrackerKeys = prunedRemoved,
            favoriteStamps = mergedFavStamps,
            notifStamps = mergedNotifStamps,
            portablePrefsUpdatedAtMs = mergedPortableUpdatedAt,
        )

        val candidatePayload = CloudSyncPayload(
            schemaVersion = CLOUD_SYNC_SCHEMA_VERSION,
            updatedAtMs = nowMs,
            history = sortedHistory.map { CompactCloudHistoryEntry.fromEntry(it) },
            favorites = mergedFavorites.map { stripTransientPlot(it) },
            favoriteStamps = mergedFavStamps,
            removedTrackerKeys = prunedRemoved,
            notifPrefs = mergedNotifPrefs,
            notifStamps = mergedNotifStamps,
            portableSettings = PortableCloudSettings.fromSettings(mergedSettings, mergedPortableUpdatedAt),
            userProfile = CloudUserProfile.fromUserProfile(mergedProfile),
        )

        val shouldPush = remotePayload == null ||
            canonicalPayloadWithoutTimestamp(candidatePayload) != canonicalPayloadWithoutTimestamp(remotePayload)

        return MergedSyncState(
            history = sortedHistory,
            favorites = mergedFavorites,
            notifPrefs = mergedNotifPrefs,
            settings = mergedSettings,
            profile = mergedProfile,
            metadata = mergedMeta,
            payloadToPush = candidatePayload,
            shouldPushToCloud = shouldPush,
        )
    }

    private fun canonicalPayloadWithoutTimestamp(payload: CloudSyncPayload): CloudSyncPayload =
        payload.copy(
            updatedAtMs = 0L,
            history = payload.history.sortedBy { it.anime.uniqueKey },
            favorites = payload.favorites.sortedBy { it.uniqueKey },
        )

    private fun mergeHistoryEntry(
        local: WatchHistoryEntry,
        remote: WatchHistoryEntry,
    ): WatchHistoryEntry {
        val mergedEps = mergeEpisodeMaps(local.episodesProgress, remote.episodesProgress)
        val localCompleted = local.episodesProgress.values.count { it.completed }
        val remoteCompleted = remote.episodesProgress.values.count { it.completed }
        val primary = when {
            remote.updatedAt > local.updatedAt -> remote
            local.updatedAt > remote.updatedAt -> local
            remoteCompleted >= localCompleted -> remote
            else -> local
        }
        val secondary = if (primary === remote) local else remote

        // Always prefer preserving local non-blank plot while enriching with remote counts/metadata
        val mergedAnime = mergeRichAnimeMetadata(
            incoming = remote.anime,
            previous = local.anime,
        )

        val mergedStatusUpdatedAt = maxOf(local.statusUpdatedAt, remote.statusUpdatedAt)
        val mergedStatus = when {
            remote.statusUpdatedAt > local.statusUpdatedAt -> remote.trackerStatus
            local.statusUpdatedAt > remote.statusUpdatedAt -> local.trackerStatus
            else -> primary.trackerStatus ?: secondary.trackerStatus
        }

        val mergedMetaUpdatedAt = maxOf(local.metaUpdatedAt, remote.metaUpdatedAt)
        val mergedRating: Int?
        val mergedRewatch: Int
        val mergedNote: String
        when {
            remote.metaUpdatedAt > local.metaUpdatedAt && remote.metaUpdatedAt > 0L -> {
                mergedRating = remote.userRating
                mergedRewatch = remote.rewatchCount
                mergedNote = remote.personalNote
            }
            local.metaUpdatedAt > remote.metaUpdatedAt && local.metaUpdatedAt > 0L -> {
                mergedRating = local.userRating
                mergedRewatch = local.rewatchCount
                mergedNote = local.personalNote
            }
            else -> {
                mergedRating = primary.userRating ?: secondary.userRating
                mergedRewatch = maxOf(local.rewatchCount, remote.rewatchCount)
                mergedNote = primary.personalNote.ifBlank { secondary.personalNote }
            }
        }

        val shouldHide = when {
            remote.statusUpdatedAt > local.statusUpdatedAt -> remote.hiddenFromContinueWatching
            local.statusUpdatedAt > remote.statusUpdatedAt -> local.hiddenFromContinueWatching
            else -> primary.hiddenFromContinueWatching
        }
        val mergedDetectedAt = if (primary.isCaughtUp) {
            0L
        } else {
            maxOf(local.newEpisodeDetectedAt, remote.newEpisodeDetectedAt)
        }

        return primary.copy(
            anime = mergedAnime,
            hiddenFromContinueWatching = shouldHide,
            updatedAt = maxOf(local.updatedAt, remote.updatedAt),
            newEpisodeDetectedAt = mergedDetectedAt,
            episodesProgress = mergedEps,
            trackerStatus = mergedStatus,
            userRating = mergedRating,
            rewatchCount = mergedRewatch,
            personalNote = mergedNote,
            statusUpdatedAt = mergedStatusUpdatedAt,
            metaUpdatedAt = mergedMetaUpdatedAt,
        )
    }

    private fun mergeEpisodeMaps(
        local: Map<String, EpisodeProgress>,
        remote: Map<String, EpisodeProgress>,
    ): Map<String, EpisodeProgress> {
        val merged = LinkedHashMap<String, EpisodeProgress>(local.size + remote.size)
        merged.putAll(local)
        for ((epNum, inc) in remote) {
            val prev = merged[epNum]
            if (prev == null) {
                merged[epNum] = inc
            } else {
                val winner = when {
                    inc.completed && !prev.completed -> inc
                    prev.completed && !inc.completed && inc.updatedAt <= prev.updatedAt -> prev
                    inc.updatedAt > prev.updatedAt -> inc
                    prev.updatedAt > inc.updatedAt -> prev
                    inc.completed -> inc
                    else -> prev
                }
                val other = if (winner === inc) prev else inc
                merged[epNum] = winner.copy(
                    videoId = winner.videoId.ifBlank { other.videoId },
                    durationMs = winner.durationMs.takeIf { it > 0L } ?: other.durationMs,
                )
            }
        }
        return merged
    }
}

private fun stripTransientPlot(anime: AnimeItem): AnimeItem =
    if (anime.plot.isEmpty()) anime else anime.copy(plot = "")

private fun mergeRichAnimeMetadata(incoming: AnimeItem, previous: AnimeItem?): AnimeItem {
    if (previous == null) return incoming
    return incoming.copy(
        slug = incoming.slug.ifBlank { previous.slug },
        titleJa = incoming.titleJa?.takeIf { it.isNotBlank() } ?: previous.titleJa,
        titleIt = incoming.titleIt?.takeIf { it.isNotBlank() } ?: previous.titleIt,
        posterUrl = incoming.posterUrl?.takeIf { it.isNotBlank() } ?: previous.posterUrl?.takeIf { it.isNotBlank() },
        bannerUrl = incoming.bannerUrl?.takeIf { it.isNotBlank() } ?: previous.bannerUrl?.takeIf { it.isNotBlank() },
        coverUrl = incoming.coverUrl?.takeIf { it.isNotBlank() } ?: previous.coverUrl?.takeIf { it.isNotBlank() },
        plot = previous.plot.ifBlank { incoming.plot },
        genres = incoming.genres.ifEmpty { previous.genres },
        studios = incoming.studios.ifEmpty { previous.studios },
        anilistId = incoming.anilistId.takeIf { it > 0 } ?: previous.anilistId,
        malId = incoming.malId.takeIf { it > 0 } ?: previous.malId,
        totalEpisodes = incoming.totalEpisodes ?: previous.totalEpisodes,
        runtimeMinutes = incoming.runtimeMinutes ?: previous.runtimeMinutes,
        releasedEpisodes = maxOf(incoming.releasedEpisodes, previous.releasedEpisodes),
    )
}

private fun pruneMapByAgeAndSize(
    map: Map<String, Long>,
    nowMs: Long,
): Map<String, Long> {
    if (map.isEmpty()) return emptyMap()
    val cutoff = (nowMs - TOMBSTONE_MAX_AGE_MS).coerceAtLeast(0L)
    val recent = map.entries.filter { it.value >= cutoff }
    val bounded = if (recent.size > TOMBSTONE_MAX_KEYS) {
        recent.sortedByDescending { it.value }.take(TOMBSTONE_MAX_KEYS)
    } else {
        recent
    }
    return LinkedHashMap<String, Long>(bounded.size).apply {
        for ((k, v) in bounded) put(k, v)
    }
}
