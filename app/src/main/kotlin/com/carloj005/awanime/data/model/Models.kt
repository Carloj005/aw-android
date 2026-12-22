package com.carloj005.awanime.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.Locale

const val HISTORY_COMPLETION_PERCENT = 90L
const val SKIP_END_MARGIN_MS = 800L

@Serializable
enum class LatestFilter(val label: String) {
    ALL("Tutti"),
    SUB("SUB"),
    DUB("ITA"),
    TRENDING("Tendenze"),
}

@Serializable
enum class SearchFilter(val label: String) {
    ALL("Tutti"),
    SUB("SUB"),
    DUB("ITA"),
    ONGOING("In corso"),
    COMPLETED("Finiti"),
}

@Serializable
enum class SearchSortOrder(val label: String) {
    CHRONOLOGICAL("Cronologico"),
    SCORE("Voto ★"),
    RECENT("Più recenti"),
    POPULAR("Popolari"),
}

@Serializable
enum class SearchTypeFilter(val label: String, val apiValue: String?) {
    ALL("Tutti", null),
    TV("TV", "tv"),
    MOVIE("Film", "movie"),
    OVA("OVA", "ova"),
    ONA("ONA", "ona"),
}

@Serializable
enum class TrackerStatus(val label: String) {
    WATCHING("In visione"),
    PLAN_TO_WATCH("Da vedere"),
    COMPLETED("Completati"),
    ON_HOLD("In pausa"),
    DROPPED("Abbandonati"),
}

@Serializable
enum class TrackerSortOrder(val label: String) {
    RECENT("Recenti"),
    TITLE("Titolo A-Z"),
    MY_RATING("Il mio voto ★"),
    PROGRESS("Progresso"),
}

@Serializable
data class GenreItem(
    val id: Int,
    val name: String,
)

@Serializable
data class TrackedNotificationPrefs(
    val explicitlyEnabledKeys: Set<String> = emptySet(),
    val explicitlyMutedKeys: Set<String> = emptySet(),
    val discoveredSequelKeys: Set<String> = emptySet(),
)

data class AnimeDetailWithRelated(
    val anime: AnimeItem,
    val relatedAnimes: List<AnimeItem> = emptyList(),
)

data class DiscoveredSequel(
    val parentAnime: AnimeItem,
    val newSeason: AnimeItem,
)

enum class AnimeStatus(val label: String) {
    ONGOING("In corso"),
    COMPLETED("Finito"),
    UPCOMING("Non rilasciato"),
    UNKNOWN("Sconosciuto");

    companion object {
        fun fromRaw(raw: String?): AnimeStatus = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "ongoing", "in corso" -> ONGOING
            "completed", "terminato", "finito" -> COMPLETED
            "upcoming", "not_yet_released", "non rilasciato" -> UPCOMING
            else -> UNKNOWN
        }
    }
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    DARK("Scuro"),
    LIGHT("Chiaro"),
}

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColors: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val autoPipEnabled: Boolean = true,
    val notifyFavoriteEpisodes: Boolean = false,
    val notifyCheckIntervalHours: Int = 3,
    val suiteTvQuickAction: Boolean = true,
    val cloudAutoSyncEnabled: Boolean = true,
    val recentQueries: List<String> = emptyList(),
)

data class CalendarEntry(
    val anime: AnimeItem,
    val nextEpisodeNumber: String? = null,
    val airedEpisodeNumber: String? = null,
    val releaseTimeIso: String? = null,
    val releaseTimeLabel: String? = null,
    val airingDay: String? = null,
    val isAired: Boolean = false,
    val isLate: Boolean = false,
    val isDub: Boolean = false,
    val isDailyRelease: Boolean = false,
    val pausedUntil: String? = null,
)

data class CalendarDayGroup(
    val label: String,
    val shortLabel: String,
    val isToday: Boolean = false,
    val isIndeterminate: Boolean = false,
    val entries: List<CalendarEntry> = emptyList(),
)

data class NewEpisodeAlert(
    val anime: AnimeItem,
    val previousCount: Int,
    val newCount: Int,
    val episodeLabel: String,
)

@Serializable
enum class SkipKind(val label: String) {
    INTRO("Salta Sigla"),
    OUTRO("Salta Outro"),
    RECAP("Salta Riepilogo"),
}

@Serializable
data class SkipSegment(
    val kind: SkipKind,
    val startMs: Long,
    val endMs: Long,
    val source: String = "vixcloud",
    val verified: Boolean = true,
) {
    fun contains(positionMs: Long): Boolean =
        positionMs in startMs..(endMs - SKIP_END_MARGIN_MS).coerceAtLeast(startMs)
}

@Serializable
data class AnimeItem(
    val id: String,
    val slug: String = "",
    val title: String,
    val titleJa: String? = null,
    val titleIt: String? = null,
    val type: String = "TV",
    val season: String = "",
    val year: Int? = null,
    val totalEpisodes: Int? = null,
    val runtimeMinutes: Int? = null,
    val status: String = AnimeStatus.UNKNOWN.label,
    val score: String? = null,
    val views: Long = 0L,
    val posterUrl: String? = null,
    val coverUrl: String? = null,
    val bannerUrl: String? = null,
    val plot: String = "",
    val genres: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val anilistId: Int = 0,
    val malId: Int = 0,
    val isDub: Boolean = false,
    val audioLabel: String = "Giapponese",
    val releasedEpisodes: Int = 0,
    val latestEpisodeNum: String? = null,
    val latestVideoId: String? = null,
    val hasSubVariant: Boolean = true,
    val hasDubVariant: Boolean = false,
    @Transient val subReleasedEpisodes: Int = 0,
    @Transient val dubReleasedEpisodes: Int = 0,
) {
    val uniqueKey: String get() = "${id}_${if (isDub) "ita" else "sub"}"

    val animeStatus: AnimeStatus get() = AnimeStatus.fromRaw(status)

    val displayImageUrl: String?
        get() = posterUrl?.takeIf { it.isNotBlank() }
            ?: coverUrl?.takeIf { it.isNotBlank() }
            ?: bannerUrl?.takeIf { it.isNotBlank() }

    val displayBannerUrl: String?
        get() = bannerUrl?.takeIf { it.isNotBlank() }
            ?: coverUrl?.takeIf { it.isNotBlank() }
            ?: posterUrl?.takeIf { it.isNotBlank() }
}

@Serializable
data class EpisodeItem(
    val episodeId: String = "",
    val number: String,
    val videoId: String,
    val language: String = "jpn",
    val runtimeSeconds: Int = 0,
    val scwsId: String = "",
    val isFiller: Boolean = false,
)

data class StreamCandidate(
    val url: String,
    val isHls: Boolean,
    val qualityLabel: String = "1080p",
)

data class StreamResolution(
    val candidates: List<StreamCandidate>,
    val downloadUrl: String?,
    val referer: String,
    val qualityLabel: String = "1080p",
    val skipSegments: List<SkipSegment> = emptyList(),
)

data class DirectDownloadSource(
    val url: String,
    val referer: String,
)

@Serializable
data class EpisodeProgress(
    val episodeNum: String,
    val videoId: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val updatedAt: Long = 0L,
) {
    val fraction: Float
        get() = when {
            completed -> 1f
            durationMs > 0L -> (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

@Serializable
data class WatchHistoryEntry(
    val anime: AnimeItem,
    val currentEpisodeNum: String,
    val currentVideoId: String,
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val isAtLatestEpisode: Boolean = false,
    val hiddenFromContinueWatching: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val newEpisodeDetectedAt: Long = 0L,
    val episodesProgress: Map<String, EpisodeProgress> = emptyMap(),
    val trackerStatus: TrackerStatus? = null,
    val userRating: Int? = null,
    val rewatchCount: Int = 0,
    val personalNote: String = "",
    val statusUpdatedAt: Long = 0L,
    val metaUpdatedAt: Long = 0L,
) {
    val uniqueKey: String get() = anime.uniqueKey

    val continueWatchingSortKey: Long
        get() = maxOf(updatedAt, newEpisodeDetectedAt)

    val completedEpisodesCount: Int
        get() {
            val fromMap = episodesProgress.values.count { it.completed }
            return if (fromMap > 0) {
                fromMap
            } else if (completed && currentEpisodeNum.isNotBlank()) {
                1
            } else {
                0
            }
        }

    val knownTargetEpisodes: Int
        get() = anime.releasedEpisodes.takeIf { it > 0 }
            ?: (anime.totalEpisodes?.takeIf { it > 0 } ?: 0)

    val isSeasonConcluded: Boolean
        get() {
            if (anime.animeStatus == AnimeStatus.COMPLETED) return true
            if (anime.type.equals("Movie", ignoreCase = true)) return true
            val total = anime.totalEpisodes?.takeIf { it > 0 } ?: return false
            val curEpInt = currentEpisodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull() ?: 0
            // Even if AnimeUnity still reports status="In corso" right after the season finale airs,
            // completing the full planned episode count (e.g. 12/12) concludes the season cleanly.
            return completedEpisodesCount >= total || (completed && curEpInt >= total)
        }

    val hasStartedWatching: Boolean
        get() = currentEpisodeNum.isNotBlank() &&
            (completed || progressMs > 0L || episodesProgress.isNotEmpty())

    val progressFraction: Float
        get() = when {
            completed -> 1f
            durationMs > 0L -> (progressMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    /**
     * True when the user completed the final known episode of the season (or the latest aired
     * episode currently available). Caught-up entries remain in Libreria -> Cronologia but are
     * hidden from the Home "Continua a guardare" carousel until a newer episode is released.
     */
    val isCaughtUp: Boolean
        get() {
            if (!completed) return false
            if (isAtLatestEpisode) return true
            val epInt = currentEpisodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull()
            val knownReleased = anime.releasedEpisodes.takeIf { it > 0 }
            val knownTotal = anime.totalEpisodes?.takeIf { it > 0 }
            val effectiveLatest = knownReleased ?: knownTotal
            if (epInt != null && effectiveLatest != null && epInt >= effectiveLatest) return true
            if (epInt != null &&
                knownTotal != null &&
                knownReleased != null &&
                knownReleased == knownTotal + 1 &&
                epInt >= knownTotal &&
                completedEpisodesCount >= knownTotal
            ) {
                return true
            }
            if (anime.type.equals("Movie", ignoreCase = true) && epInt == 1) return true
            return false
        }

    val effectiveTrackerStatus: TrackerStatus
        get() {
            trackerStatus?.let { return it }
            if (hiddenFromContinueWatching && !isCaughtUp) return TrackerStatus.ON_HOLD
            if (completedEpisodesCount == 0 && progressMs <= 0L && !completed) return TrackerStatus.PLAN_TO_WATCH
            if (isCaughtUp && isSeasonConcluded) return TrackerStatus.COMPLETED
            return TrackerStatus.WATCHING
        }

    val isWaitingForNewEpisode: Boolean
        get() = effectiveTrackerStatus == TrackerStatus.WATCHING && isCaughtUp && !isSeasonConcluded

    val shouldShowInContinueWatching: Boolean
        get() = !hiddenFromContinueWatching &&
            !isCaughtUp &&
            hasStartedWatching &&
            effectiveTrackerStatus == TrackerStatus.WATCHING

    val hasFreshNewEpisode: Boolean
        get() = completed &&
            !isCaughtUp &&
            effectiveTrackerStatus == TrackerStatus.WATCHING &&
            newEpisodeDetectedAt > 0L

    val nextAvailableEpisodeLabel: String?
        get() {
            if (!completed || isCaughtUp) return null
            val epInt = currentEpisodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull() ?: return null
            return (epInt + 1).toString()
        }
}

data class TrackerItem(
    val entry: WatchHistoryEntry,
    val isFavorite: Boolean,
) {
    val anime: AnimeItem get() = entry.anime
    val uniqueKey: String get() = entry.uniqueKey
    val status: TrackerStatus get() = entry.effectiveTrackerStatus
    val watchedEpisodesCount: Int
        get() = if (status == TrackerStatus.COMPLETED && entry.completedEpisodesCount == 0 && entry.knownTargetEpisodes > 0) {
            entry.knownTargetEpisodes
        } else {
            entry.completedEpisodesCount
        }
    val targetEpisodesCount: Int
        get() = maxOf(
            entry.knownTargetEpisodes,
            anime.totalEpisodes ?: 0,
            watchedEpisodesCount,
        )
    val trackerProgressFraction: Float
        get() = when {
            status == TrackerStatus.COMPLETED -> 1f
            targetEpisodesCount > 0 && watchedEpisodesCount > 0 ->
                (watchedEpisodesCount.toFloat() / targetEpisodesCount.toFloat()).coerceIn(0f, 1f)
            entry.progressFraction > 0f -> entry.progressFraction
            else -> 0f
        }
    val canIncrementNextEpisode: Boolean
        get() {
            if (status == TrackerStatus.COMPLETED || status == TrackerStatus.DROPPED) return false
            val cap = entry.anime.releasedEpisodes.takeIf { it > 0 }
                ?: entry.anime.totalEpisodes?.takeIf { it > 0 }
            val maxDone = entry.episodesProgress.values
                .filter { it.completed }
                .mapNotNull { it.episodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull() }
                .maxOrNull()
                ?: if (entry.completed) {
                    entry.currentEpisodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull() ?: 0
                } else {
                    0
                }
            return cap == null || (maxDone + 1) <= cap
        }
}

data class TrackerStats(
    val totalWatchMinutes: Long = 0L,
    val totalEpisodesWatched: Int = 0,
    val completedSeriesCount: Int = 0,
    val watchingCount: Int = 0,
    val averageRating: Double? = null,
    val ratedCount: Int = 0,
) {
    fun formattedWatchTime(): String {
        val safeMin = totalWatchMinutes.coerceAtLeast(0L)
        val totalHours = safeMin / 60L
        val mins = safeMin % 60L
        val days = totalHours / 24L
        val remHours = totalHours % 24L
        return when {
            days > 0L -> "${days}g ${remHours}h"
            totalHours > 0L -> "${totalHours}h ${mins}m"
            else -> "${mins}m"
        }
    }

    fun formattedHoursSubtitle(): String = "${(totalWatchMinutes.coerceAtLeast(0L) / 60L)} ore totali"
}

fun buildTrackerItems(
    history: List<WatchHistoryEntry>,
    favorites: List<AnimeItem>,
): List<TrackerItem> {
    val favKeys = favorites.map { it.uniqueKey }.toSet()
    val seenKeys = HashSet<String>(history.size + favorites.size)
    val result = ArrayList<TrackerItem>(history.size + favorites.size)

    for (entry in history) {
        if (seenKeys.add(entry.uniqueKey)) {
            result.add(TrackerItem(entry = entry, isFavorite = entry.uniqueKey in favKeys))
        }
    }
    for (fav in favorites) {
        if (seenKeys.add(fav.uniqueKey)) {
            result.add(
                TrackerItem(
                    entry = WatchHistoryEntry(
                        anime = fav,
                        currentEpisodeNum = "",
                        currentVideoId = "",
                        completed = false,
                        isAtLatestEpisode = false,
                        updatedAt = 0L,
                        trackerStatus = TrackerStatus.PLAN_TO_WATCH,
                    ),
                    isFavorite = true,
                )
            )
        }
    }
    return result
}

internal fun deduplicateTrackerItemsByAnimeId(items: List<TrackerItem>): List<List<TrackerItem>> {
    if (items.isEmpty()) return emptyList()
    val groups = LinkedHashMap<String, MutableList<TrackerItem>>(items.size)
    for (item in items) {
        val groupKey = item.anime.id.takeIf { it.isNotBlank() } ?: item.uniqueKey
        groups.getOrPut(groupKey) { mutableListOf() }.add(item)
    }
    return groups.values.toList()
}

fun computeTrackerStats(items: List<TrackerItem>): TrackerStats {
    var totalMinutes = 0L
    var totalEpisodes = 0
    var completedCount = 0
    var watchingCount = 0
    var ratingSum = 0L
    var ratedCount = 0

    for (group in deduplicateTrackerItemsByAnimeId(items)) {
        val status = when {
            group.any { it.status == TrackerStatus.WATCHING } -> TrackerStatus.WATCHING
            group.any { it.status == TrackerStatus.COMPLETED } -> TrackerStatus.COMPLETED
            group.any { it.status == TrackerStatus.ON_HOLD } -> TrackerStatus.ON_HOLD
            group.any { it.status == TrackerStatus.DROPPED } -> TrackerStatus.DROPPED
            else -> TrackerStatus.PLAN_TO_WATCH
        }
        if (status == TrackerStatus.COMPLETED) completedCount++
        if (status == TrackerStatus.WATCHING) watchingCount++

        val latestRated = group
            .sortedByDescending { it.entry.metaUpdatedAt }
            .firstNotNullOfOrNull { it.entry.userRating?.takeIf { r -> r in 1..10 } }
        if (latestRated != null) {
            ratingSum += latestRated
            ratedCount++
        }

        val multiplier = 1 + (group.maxOfOrNull { it.entry.rewatchCount.coerceAtLeast(0) } ?: 0)
        val leadEntry = group.maxByOrNull { it.entry.episodesProgress.size }?.entry ?: group.first().entry
        val defaultRuntimeMin = group.firstNotNullOfOrNull { it.anime.runtimeMinutes?.takeIf { m -> m > 0 }?.toLong() }
            ?: if (leadEntry.anime.type.equals("Movie", ignoreCase = true)) 95L else 24L

        val completedByEp = LinkedHashMap<String, EpisodeProgress>()
        var maxPartialMin = 0L
        for (item in group) {
            val e = item.entry
            for ((epNum, epProg) in e.episodesProgress) {
                if (epProg.completed) {
                    val prev = completedByEp[epNum]
                    if (prev == null || epProg.durationMs > prev.durationMs) {
                        completedByEp[epNum] = epProg
                    }
                }
            }
            val groupPartial = e.episodesProgress.values
                .filter { !it.completed && it.positionMs >= 60_000L }
                .sumOf { it.positionMs / 60_000L }
                .let { p ->
                    if (p > 0L) p else if (!e.completed && e.progressMs >= 60_000L) e.progressMs / 60_000L else 0L
                }
            if (groupPartial > maxPartialMin) maxPartialMin = groupPartial
        }

        if (completedByEp.isNotEmpty()) {
            totalEpisodes += completedByEp.size * multiplier
            var singlePassMinutes = 0L
            for (ep in completedByEp.values) {
                singlePassMinutes += if (ep.durationMs >= 60_000L) ep.durationMs / 60_000L else defaultRuntimeMin
            }
            totalMinutes += singlePassMinutes * multiplier
        } else if (status == TrackerStatus.COMPLETED || group.any { it.entry.completed && it.entry.currentEpisodeNum.isNotBlank() }) {
            val maxKnown = group.maxOfOrNull { it.entry.knownTargetEpisodes } ?: 0
            val inferredEps = if (status == TrackerStatus.COMPLETED) {
                maxKnown.coerceAtLeast(1)
            } else {
                1
            }
            totalEpisodes += inferredEps * multiplier
            val singleEpMin = if (leadEntry.durationMs >= 60_000L) leadEntry.durationMs / 60_000L else defaultRuntimeMin
            totalMinutes += inferredEps * singleEpMin * multiplier
        }

        totalMinutes += maxPartialMin
    }

    val avg = if (ratedCount > 0) ratingSum.toDouble() / ratedCount.toDouble() else null
    return TrackerStats(
        totalWatchMinutes = totalMinutes,
        totalEpisodesWatched = totalEpisodes,
        completedSeriesCount = completedCount,
        watchingCount = watchingCount,
        averageRating = avg,
        ratedCount = ratedCount,
    )
}

data class ResumeTarget(
    val episodeIndex: Int,
    val episode: EpisodeItem,
    val startPositionMs: Long,
    val advancesToNextEpisode: Boolean,
    val replaysCompletedLastEpisode: Boolean,
) {
    fun detailCtaLabel(): String = when {
        advancesToNextEpisode -> "Guarda Prossimo (Ep. ${episode.number})"
        replaysCompletedLastEpisode -> "Riguarda Ep. ${episode.number}"
        startPositionMs > 0L -> "Riprendi Ep. ${episode.number} (${formatTimeMs(startPositionMs)})"
        else -> "Guarda Episodio ${episode.number}"
    }
}

fun resolveResumeTarget(
    episodes: List<EpisodeItem>,
    historyEntry: WatchHistoryEntry?,
): ResumeTarget? {
    if (episodes.isEmpty()) return null
    if (historyEntry == null) {
        return ResumeTarget(
            episodeIndex = 0,
            episode = episodes.first(),
            startPositionMs = 0L,
            advancesToNextEpisode = false,
            replaysCompletedLastEpisode = false,
        )
    }

    val targetEpNum = historyEntry.currentEpisodeNum.trim()
    val targetEpKey = targetEpNum.toDoubleOrNull()
    val matchedIdx = episodes.indexOfFirst { ep ->
        val n = ep.number.trim()
        n == targetEpNum || (targetEpKey != null && n.toDoubleOrNull() == targetEpKey)
    }
    if (matchedIdx < 0) {
        return ResumeTarget(
            episodeIndex = 0,
            episode = episodes.first(),
            startPositionMs = 0L,
            advancesToNextEpisode = false,
            replaysCompletedLastEpisode = false,
        )
    }

    fun savedUnfinishedPosFor(epNum: String): Long {
        val trimmed = epNum.trim()
        val keyDouble = trimmed.toDoubleOrNull()
        val epProg = historyEntry.episodesProgress[epNum]
            ?: historyEntry.episodesProgress.entries.firstOrNull { (k, _) ->
                val kt = k.trim()
                kt == trimmed || (keyDouble != null && kt.toDoubleOrNull() == keyDouble)
            }?.value
        return epProg?.takeIf { !it.completed }?.positionMs?.coerceAtLeast(0L) ?: 0L
    }

    if (historyEntry.completed) {
        val hasNext = matchedIdx + 1 < episodes.size
        val targetIdx = if (hasNext) matchedIdx + 1 else matchedIdx
        val targetEp = episodes[targetIdx]
        val nextSavedPos = if (hasNext) savedUnfinishedPosFor(targetEp.number) else 0L
        return ResumeTarget(
            episodeIndex = targetIdx,
            episode = targetEp,
            startPositionMs = nextSavedPos,
            advancesToNextEpisode = hasNext,
            replaysCompletedLastEpisode = !hasNext,
        )
    }

    val matchedEp = episodes[matchedIdx]
    val resumePos = maxOf(
        historyEntry.progressMs.coerceAtLeast(0L),
        savedUnfinishedPosFor(matchedEp.number),
    )
    return ResumeTarget(
        episodeIndex = matchedIdx,
        episode = matchedEp,
        startPositionMs = resumePos,
        advancesToNextEpisode = false,
        replaysCompletedLastEpisode = false,
    )
}

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
}

@Serializable
data class DownloadEntry(
    val key: String,
    val animeId: String,
    val animeTitle: String,
    val posterUrl: String? = null,
    val isDub: Boolean = false,
    val episodeNum: String,
    val videoId: String,
    val filePath: String,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val progressFraction: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val changelog: String,
    val downloadUrl: String,
    val sha256Url: String? = null,
    val sizeBytes: Long,
    val htmlUrl: String,
)

@Serializable
data class AppBackupData(
    val schemaVersion: Int = 4,
    val exportedAt: Long = System.currentTimeMillis(),
    val settings: AppSettings = AppSettings(),
    val history: List<WatchHistoryEntry> = emptyList(),
    val favorites: List<AnimeItem> = emptyList(),
    val trackedNotifications: TrackedNotificationPrefs = TrackedNotificationPrefs(),
    val profile: UserProfile = UserProfile(),
)

fun formatTimeMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}
