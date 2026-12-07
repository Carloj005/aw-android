package com.carloj005.awanime.data.storage

import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.CalendarDayGroup
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.HISTORY_COMPLETION_PERCENT
import com.carloj005.awanime.data.model.WatchHistoryEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

class HistoryRepository(
    filesDir: File,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val store = JsonFileStore(
        file = File(filesDir, "history.json"),
        serializer = ListSerializer(WatchHistoryEntry.serializer()),
        defaultValue = emptyList(),
        ioDispatcher = ioDispatcher,
        normalizeLoaded = { list -> list.sortedByDescending { it.updatedAt } to false },
    )

    val history: StateFlow<List<WatchHistoryEntry>> = store.state

    suspend fun awaitLoaded(): List<WatchHistoryEntry> = store.awaitLoaded()

    fun getEntry(uniqueKey: String): WatchHistoryEntry? {
        return store.value.firstOrNull { it.uniqueKey == uniqueKey }
    }

    fun getEpisodeProgress(animeUniqueKey: String, episodeNum: String): EpisodeProgress? {
        return getEntry(animeUniqueKey)?.episodesProgress?.get(episodeNum)
    }

    fun updateProgress(
        anime: AnimeItem,
        episodeNum: String,
        videoId: String,
        positionMs: Long,
        durationMs: Long,
        isAtLatestEpisode: Boolean = false,
    ) {
        val completed = durationMs > 0L && (positionMs * 100L / durationMs) >= HISTORY_COMPLETION_PERCENT
        val savedPosition = if (completed) 0L else positionMs.coerceAtLeast(0L)
        val now = System.currentTimeMillis()

        store.update { currentList ->
            val mutable = currentList.toMutableList()
            val existingIdx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (existingIdx >= 0) mutable.removeAt(existingIdx) else null

            val mergedEps = (existing?.episodesProgress ?: emptyMap()).toMutableMap()
            mergedEps[episodeNum] = EpisodeProgress(
                episodeNum = episodeNum,
                videoId = videoId,
                positionMs = savedPosition,
                durationMs = durationMs.coerceAtLeast(0L),
                completed = completed,
                updatedAt = now,
            )

            val mergedAnime = mergeRichAnimeMetadata(anime, existing?.anime)
            val entry = WatchHistoryEntry(
                anime = mergedAnime,
                currentEpisodeNum = episodeNum,
                currentVideoId = videoId,
                progressMs = savedPosition,
                durationMs = durationMs.coerceAtLeast(0L),
                completed = completed,
                isAtLatestEpisode = completed && isAtLatestEpisode,
                hiddenFromContinueWatching = false,
                updatedAt = now,
                newEpisodeDetectedAt = 0L,
                episodesProgress = mergedEps,
            )

            mutable.add(0, entry)
            mutable
        }
    }

    /**
     * Synchronizes newly observed episode availability with an existing history entry so that:
     * - Legacy completed entries at the last episode are accurately marked caught-up.
     * - Ongoing anime automatically reappear in "Continua a guardare" as soon as a newer episode drops.
     */
    fun syncKnownEpisodeAvailability(
        uniqueKey: String,
        availableEpisodes: Int,
        lastEpisodeNum: String? = null,
        authoritative: Boolean = false,
        hasEpisodeZero: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (availableEpisodes <= 0 && lastEpisodeNum.isNullOrBlank()) return
        val existing = getEntry(uniqueKey) ?: return

        val curEpInt = existing.currentEpisodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull()
        val lastEpInt = lastEpisodeNum?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull()
        // Prefer the actual final episode number over list size so Episode 0 / .5 recaps never inflate max episode.
        // For non-authoritative feeds, never let a stale older episode number mask a higher availableEpisodes count.
        val observedLatestNum = when {
            authoritative && lastEpInt != null && lastEpInt > 0 -> lastEpInt
            !authoritative && lastEpInt != null && lastEpInt > 0 -> maxOf(lastEpInt, availableEpisodes)
            hasEpisodeZero && availableEpisodes > 1 -> availableEpisodes - 1
            else -> availableEpisodes
        }
        val poisonedWithPlannedTotal = existing.anime.totalEpisodes != null &&
            existing.anime.releasedEpisodes == existing.anime.totalEpisodes &&
            observedLatestNum in 1 until existing.anime.releasedEpisodes
        val effectiveKnown = if (authoritative || poisonedWithPlannedTotal) {
            observedLatestNum
        } else {
            maxOf(observedLatestNum, existing.anime.releasedEpisodes)
        }

        val isExactLastMatch = !lastEpisodeNum.isNullOrBlank() &&
            existing.currentEpisodeNum.trim() == lastEpisodeNum.trim() &&
            (authoritative || curEpInt == null || effectiveKnown <= curEpInt)
        val hasNewerEpisode = !isExactLastMatch && curEpInt != null && effectiveKnown > curEpInt
        val isAtFinalEpisode = existing.completed && (
            isExactLastMatch || (curEpInt != null && effectiveKnown > 0 && curEpInt >= effectiveKnown)
            )
        val nextAtLatest = when {
            !existing.completed -> false
            hasNewerEpisode -> false
            isAtFinalEpisode -> true
            else -> existing.isAtLatestEpisode
        }

        val newlyReleased = existing.completed && hasNewerEpisode && (
            existing.isCaughtUp ||
                (existing.anime.releasedEpisodes > 0 && effectiveKnown > existing.anime.releasedEpisodes)
            )
        val nextNewEpisodeDetectedAt = when {
            !existing.completed || nextAtLatest -> 0L
            newlyReleased -> maxOf(existing.newEpisodeDetectedAt, nowMs)
            else -> existing.newEpisodeDetectedAt
        }

        val shouldBackfillEpZero = authoritative && hasEpisodeZero && isAtFinalEpisode &&
            existing.episodesProgress["0"]?.completed != true &&
            existing.episodesProgress["1"]?.completed == true

        if (effectiveKnown == existing.anime.releasedEpisodes &&
            nextAtLatest == existing.isAtLatestEpisode &&
            nextNewEpisodeDetectedAt == existing.newEpisodeDetectedAt &&
            !shouldBackfillEpZero
        ) {
            return
        }

        store.update { list ->
            list.map { entry ->
                if (entry.uniqueKey != uniqueKey) {
                    entry
                } else {
                    val updatedEps = if (shouldBackfillEpZero) {
                        LinkedHashMap(entry.episodesProgress).apply {
                            put(
                                "0",
                                EpisodeProgress(
                                    episodeNum = "0",
                                    videoId = "",
                                    positionMs = 0L,
                                    durationMs = entry.durationMs,
                                    completed = true,
                                    updatedAt = entry.updatedAt,
                                )
                            )
                        }
                    } else {
                        entry.episodesProgress
                    }
                    entry.copy(
                        anime = entry.anime.copy(releasedEpisodes = effectiveKnown),
                        isAtLatestEpisode = nextAtLatest,
                        newEpisodeDetectedAt = nextNewEpisodeDetectedAt,
                        episodesProgress = updatedEps,
                    )
                }
            }
        }
    }

    /**
     * Aggregates maximum known episode counts across live feeds (Home latest-episodes, weekly
     * calendar, and detail probes) for both SUB and ITA variants before syncing each history entry
     * once. Returns the set of all observed uniqueKeys so callers can identify unmatched ongoing anime.
     */
    fun syncAvailabilityFromFeeds(
        animeItems: List<AnimeItem> = emptyList(),
        calendarDays: List<CalendarDayGroup> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): Set<String> {
        data class ObservedCount(val available: Int, val latestNum: String?)

        val maxByKey = LinkedHashMap<String, ObservedCount>()
        fun record(key: String, available: Int, epLabel: String?) {
            val epInt = epLabel?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull() ?: 0
            val count = maxOf(available, epInt)
            if (count <= 0) return
            val prev = maxByKey[key]
            if (prev == null || count > prev.available || (count == prev.available && prev.latestNum.isNullOrBlank() && !epLabel.isNullOrBlank())) {
                maxByKey[key] = ObservedCount(
                    available = count,
                    latestNum = if (epInt >= count) epLabel else prev?.takeIf { it.available == count }?.latestNum,
                )
            }
        }

        fun recordAnime(anime: AnimeItem, explicitEpLabel: String? = null) {
            if (anime.id.isBlank()) return
            record(anime.uniqueKey, anime.releasedEpisodes, explicitEpLabel ?: anime.latestEpisodeNum)
            if (anime.subReleasedEpisodes > 0) {
                record(
                    key = "${anime.id}_sub",
                    available = anime.subReleasedEpisodes,
                    epLabel = if (!anime.isDub) (explicitEpLabel ?: anime.latestEpisodeNum) else null,
                )
            }
            if (anime.dubReleasedEpisodes > 0) {
                record(
                    key = "${anime.id}_ita",
                    available = anime.dubReleasedEpisodes,
                    epLabel = if (anime.isDub) (explicitEpLabel ?: anime.latestEpisodeNum) else null,
                )
            }
        }

        for (item in animeItems) {
            recordAnime(item)
        }
        for (day in calendarDays) {
            for (entry in day.entries) {
                recordAnime(entry.anime, explicitEpLabel = entry.airedEpisodeNumber)
            }
        }

        for ((key, obs) in maxByKey) {
            syncKnownEpisodeAvailability(
                uniqueKey = key,
                availableEpisodes = obs.available,
                lastEpisodeNum = obs.latestNum,
                authoritative = false,
                nowMs = nowMs,
            )
        }
        return maxByKey.keys
    }

    fun hideFromContinueWatching(uniqueKey: String) {
        store.update { current ->
            current.map { entry ->
                if (entry.uniqueKey == uniqueKey) {
                    entry.copy(hiddenFromContinueWatching = true)
                } else {
                    entry
                }
            }
        }
    }

    fun remove(uniqueKey: String) {
        store.update { current -> current.filterNot { it.uniqueKey == uniqueKey } }
    }

    fun clearAll() {
        store.update { emptyList() }
    }

    fun mergeImport(imported: List<WatchHistoryEntry>) {
        if (imported.isEmpty()) return
        store.update { current ->
            val byKey = LinkedHashMap<String, WatchHistoryEntry>()
            for (entry in current) byKey[entry.uniqueKey] = entry
            for (inc in imported) {
                val prev = byKey[inc.uniqueKey]
                if (prev == null) {
                    byKey[inc.uniqueKey] = inc
                } else {
                    val mergedEps = mergeEpisodeProgressMaps(prev.episodesProgress, inc.episodesProgress)
                    val prevCompleted = prev.episodesProgress.values.count { it.completed }
                    val incCompleted = inc.episodesProgress.values.count { it.completed }
                    val primary = when {
                        inc.updatedAt > prev.updatedAt -> inc
                        prev.updatedAt > inc.updatedAt -> {
                            // Heal partial/truncated imports (e.g. 47/224) when a fuller caught-up import arrives
                            if (incCompleted > prevCompleted && inc.isAtLatestEpisode) inc else prev
                        }
                        incCompleted >= prevCompleted -> inc
                        else -> prev
                    }
                    val fallbackAnime = if (primary === inc) prev.anime else inc.anime
                    val shouldHide = inc.hiddenFromContinueWatching ||
                        (prev.hiddenFromContinueWatching && prev.updatedAt >= inc.updatedAt)
                    val mergedAnime = mergeRichAnimeMetadata(primary.anime, fallbackAnime)
                    val mergedDetectedAt = if (primary.isCaughtUp) {
                        0L
                    } else {
                        maxOf(prev.newEpisodeDetectedAt, inc.newEpisodeDetectedAt)
                    }
                    byKey[inc.uniqueKey] = primary.copy(
                        anime = mergedAnime,
                        hiddenFromContinueWatching = shouldHide,
                        updatedAt = maxOf(prev.updatedAt, inc.updatedAt),
                        newEpisodeDetectedAt = mergedDetectedAt,
                        episodesProgress = mergedEps,
                    )
                }
            }
            byKey.values.sortedByDescending { it.updatedAt }
        }
    }

    suspend fun flush() = store.flush()

    private fun mergeEpisodeProgressMaps(
        current: Map<String, EpisodeProgress>,
        incoming: Map<String, EpisodeProgress>,
    ): Map<String, EpisodeProgress> {
        val merged = LinkedHashMap(current)
        for ((epNum, incEp) in incoming) {
            val prevEp = merged[epNum]
            val shouldTakeIncoming = prevEp == null ||
                incEp.updatedAt > prevEp.updatedAt ||
                (incEp.updatedAt == prevEp.updatedAt && incEp.completed && !prevEp.completed)
            if (shouldTakeIncoming) {
                merged[epNum] = incEp
            }
        }
        return merged
    }

    private fun mergeRichAnimeMetadata(incoming: AnimeItem, previous: AnimeItem?): AnimeItem {
        if (previous == null) return incoming
        return incoming.copy(
            posterUrl = incoming.posterUrl?.takeIf { it.isNotBlank() } ?: previous.posterUrl?.takeIf { it.isNotBlank() },
            bannerUrl = incoming.bannerUrl?.takeIf { it.isNotBlank() } ?: previous.bannerUrl?.takeIf { it.isNotBlank() },
            coverUrl = incoming.coverUrl?.takeIf { it.isNotBlank() } ?: previous.coverUrl?.takeIf { it.isNotBlank() },
            plot = incoming.plot.ifBlank { previous.plot },
            genres = incoming.genres.ifEmpty { previous.genres },
            studios = incoming.studios.ifEmpty { previous.studios },
            anilistId = incoming.anilistId.takeIf { it > 0 } ?: previous.anilistId,
            malId = incoming.malId.takeIf { it > 0 } ?: previous.malId,
            totalEpisodes = incoming.totalEpisodes ?: previous.totalEpisodes,
            releasedEpisodes = incoming.releasedEpisodes.takeIf { it > 0 } ?: previous.releasedEpisodes,
        )
    }
}
