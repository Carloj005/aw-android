package com.carloj005.awanime.data.storage

import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AnimeStatus
import com.carloj005.awanime.data.model.CalendarDayGroup
import com.carloj005.awanime.data.model.EpisodeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.HISTORY_COMPLETION_PERCENT
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.network.SearchUtils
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
        val entry = getEntry(animeUniqueKey) ?: return null
        val trimmed = episodeNum.trim()
        val numDouble = trimmed.toDoubleOrNull()
        val exact = entry.episodesProgress[episodeNum]
            ?: entry.episodesProgress.entries.firstOrNull { (k, _) ->
                val kt = k.trim()
                kt == trimmed || (numDouble != null && kt.toDoubleOrNull() == numDouble)
            }?.value
        if (exact != null) return exact

        val headNum = entry.currentEpisodeNum.trim()
        val headMatches = headNum.isNotEmpty() &&
            (headNum == trimmed || (numDouble != null && headNum.toDoubleOrNull() == numDouble))
        if (headMatches && (entry.progressMs > 0L || entry.completed)) {
            return EpisodeProgress(
                episodeNum = episodeNum,
                videoId = entry.currentVideoId,
                positionMs = if (entry.completed) 0L else entry.progressMs.coerceAtLeast(0L),
                durationMs = entry.durationMs.coerceAtLeast(0L),
                completed = entry.completed,
                updatedAt = entry.updatedAt,
            )
        }
        return null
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
            val prevStatus = existing?.trackerStatus
            val promotedStatus = when (prevStatus) {
                TrackerStatus.PLAN_TO_WATCH,
                TrackerStatus.ON_HOLD,
                TrackerStatus.DROPPED,
                TrackerStatus.WATCHING,
                -> null
                else -> prevStatus
            }
            val nextStatusUpdatedAt = if (promotedStatus != prevStatus) now else (existing?.statusUpdatedAt ?: 0L)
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
                trackerStatus = promotedStatus,
                userRating = existing?.userRating,
                rewatchCount = existing?.rewatchCount ?: 0,
                personalNote = existing?.personalNote.orEmpty(),
                statusUpdatedAt = nextStatusUpdatedAt,
                metaUpdatedAt = existing?.metaUpdatedAt ?: 0L,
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
        freshStatus: String? = null,
        freshTotalEpisodes: Int? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (availableEpisodes <= 0 && lastEpisodeNum.isNullOrBlank() && freshStatus.isNullOrBlank() && freshTotalEpisodes == null) return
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
        val effectiveKnown = when {
            observedLatestNum <= 0 -> existing.anime.releasedEpisodes
            authoritative || poisonedWithPlannedTotal -> observedLatestNum
            else -> maxOf(observedLatestNum, existing.anime.releasedEpisodes)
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

        val parsedFreshStatus = AnimeStatus.fromRaw(freshStatus)
        val nextAnimeStatus = when {
            parsedFreshStatus == AnimeStatus.UNKNOWN -> existing.anime.status
            existing.anime.animeStatus == AnimeStatus.COMPLETED && parsedFreshStatus == AnimeStatus.ONGOING && !hasNewerEpisode ->
                existing.anime.status
            else -> parsedFreshStatus.label
        }
        val nextTotalEpisodes = freshTotalEpisodes?.takeIf { it > 0 } ?: existing.anime.totalEpisodes

        val updatedAnimePreview = existing.anime.copy(
            releasedEpisodes = effectiveKnown,
            status = nextAnimeStatus,
            totalEpisodes = nextTotalEpisodes,
        )
        val nextTrackerStatus = when {
            hasNewerEpisode &&
                existing.trackerStatus == TrackerStatus.COMPLETED &&
                updatedAnimePreview.animeStatus != AnimeStatus.COMPLETED -> null
            existing.trackerStatus == TrackerStatus.WATCHING &&
                existing.copy(anime = updatedAnimePreview, isAtLatestEpisode = nextAtLatest).let { it.isCaughtUp && it.isSeasonConcluded } -> null
            else -> existing.trackerStatus
        }

        if (effectiveKnown == existing.anime.releasedEpisodes &&
            nextAnimeStatus == existing.anime.status &&
            nextTotalEpisodes == existing.anime.totalEpisodes &&
            nextAtLatest == existing.isAtLatestEpisode &&
            nextNewEpisodeDetectedAt == existing.newEpisodeDetectedAt &&
            nextTrackerStatus == existing.trackerStatus &&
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
                        anime = entry.anime.copy(
                            releasedEpisodes = effectiveKnown,
                            status = nextAnimeStatus,
                            totalEpisodes = nextTotalEpisodes,
                        ),
                        isAtLatestEpisode = nextAtLatest,
                        newEpisodeDetectedAt = nextNewEpisodeDetectedAt,
                        episodesProgress = updatedEps,
                        trackerStatus = nextTrackerStatus,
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
        data class ObservedCount(
            val available: Int,
            val latestNum: String?,
            val status: String?,
            val totalEpisodes: Int?,
        )

        val maxByKey = LinkedHashMap<String, ObservedCount>()
        fun record(
            key: String,
            available: Int,
            epLabel: String?,
            status: String? = null,
            totalEpisodes: Int? = null,
        ) {
            val epInt = epLabel?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull() ?: 0
            val count = maxOf(available, epInt)
            val validStatus = status?.takeIf { AnimeStatus.fromRaw(it) != AnimeStatus.UNKNOWN }
            val validTotal = totalEpisodes?.takeIf { it > 0 }
            if (count <= 0 && validStatus == null && validTotal == null) return
            val prev = maxByKey[key]
            val mergedStatus = when {
                validStatus != null && AnimeStatus.fromRaw(validStatus) == AnimeStatus.COMPLETED -> validStatus
                prev?.status != null -> prev.status
                else -> validStatus
            }
            val mergedTotal = validTotal ?: prev?.totalEpisodes
            if (prev == null || count > prev.available || (count == prev.available && prev.latestNum.isNullOrBlank() && !epLabel.isNullOrBlank())) {
                maxByKey[key] = ObservedCount(
                    available = maxOf(count, prev?.available ?: 0),
                    latestNum = if (epInt >= count && !epLabel.isNullOrBlank()) epLabel else prev?.takeIf { it.available == count }?.latestNum,
                    status = mergedStatus,
                    totalEpisodes = mergedTotal,
                )
            } else if (mergedStatus != prev.status || mergedTotal != prev.totalEpisodes) {
                maxByKey[key] = prev.copy(status = mergedStatus, totalEpisodes = mergedTotal)
            }
        }

        fun recordAnime(anime: AnimeItem, explicitEpLabel: String? = null) {
            if (anime.id.isBlank()) return
            record(
                key = anime.uniqueKey,
                available = anime.releasedEpisodes,
                epLabel = explicitEpLabel ?: anime.latestEpisodeNum,
                status = anime.status,
                totalEpisodes = anime.totalEpisodes,
            )
            if (anime.subReleasedEpisodes > 0) {
                record(
                    key = "${anime.id}_sub",
                    available = anime.subReleasedEpisodes,
                    epLabel = if (!anime.isDub) (explicitEpLabel ?: anime.latestEpisodeNum) else null,
                    status = if (!anime.isDub) anime.status else null,
                    totalEpisodes = anime.totalEpisodes,
                )
            }
            if (anime.dubReleasedEpisodes > 0) {
                record(
                    key = "${anime.id}_ita",
                    available = anime.dubReleasedEpisodes,
                    epLabel = if (anime.isDub) (explicitEpLabel ?: anime.latestEpisodeNum) else null,
                    status = if (anime.isDub) anime.status else null,
                    totalEpisodes = anime.totalEpisodes,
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
                freshStatus = obs.status,
                freshTotalEpisodes = obs.totalEpisodes,
                nowMs = nowMs,
            )
        }
        return maxByKey.keys
    }

    fun hideFromContinueWatching(uniqueKey: String) {
        val now = System.currentTimeMillis()
        store.update { current ->
            current.map { entry ->
                if (entry.uniqueKey == uniqueKey) {
                    entry.copy(
                        hiddenFromContinueWatching = true,
                        statusUpdatedAt = maxOf(entry.statusUpdatedAt, now),
                    )
                } else {
                    entry
                }
            }
        }
    }

    fun setTrackerStatus(
        anime: AnimeItem,
        status: TrackerStatus?,
        loadedEpisodes: List<EpisodeItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { current ->
            val mutable = current.toMutableList()
            val idx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (idx >= 0) mutable.removeAt(idx) else null
            val mergedAnime = mergeRichAnimeMetadata(anime, existing?.anime).let { base ->
                if (loadedEpisodes.isNotEmpty()) {
                    val lastInt = loadedEpisodes.lastOrNull()?.number?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull()
                    val bestCount = lastInt?.takeIf { it > 0 } ?: loadedEpisodes.size
                    base.copy(releasedEpisodes = maxOf(base.releasedEpisodes, bestCount))
                } else {
                    base
                }
            }
            val mergedEps = LinkedHashMap(existing?.episodesProgress ?: emptyMap())
            val defaultEpDurationMs = (mergedAnime.runtimeMinutes?.takeIf { it > 0 } ?: if (mergedAnime.type.equals("Movie", true)) 95 else 24) * 60_000L

            if (status == TrackerStatus.COMPLETED) {
                if (loadedEpisodes.isNotEmpty()) {
                    for (ep in loadedEpisodes) {
                        val prevEp = mergedEps[ep.number]
                        if (prevEp?.completed != true) {
                            val epDur = ep.runtimeSeconds.takeIf { it > 0 }?.times(1000L) ?: defaultEpDurationMs
                            mergedEps[ep.number] = EpisodeProgress(
                                episodeNum = ep.number,
                                videoId = ep.videoId,
                                positionMs = 0L,
                                durationMs = epDur,
                                completed = true,
                                updatedAt = nowMs,
                            )
                        }
                    }
                } else if (mergedEps.isEmpty()) {
                    val synthCount = maxOf(mergedAnime.releasedEpisodes, mergedAnime.totalEpisodes ?: 0)
                        .let { if (it > 0) it else if (mergedAnime.type.equals("Movie", true)) 1 else 0 }
                    for (epNum in 1..synthCount) {
                        val key = epNum.toString()
                        mergedEps[key] = EpisodeProgress(
                            episodeNum = key,
                            videoId = "",
                            positionMs = 0L,
                            durationMs = defaultEpDurationMs,
                            completed = true,
                            updatedAt = nowMs,
                        )
                    }
                }
            }

            val head = recomputeHeadFromEpisodes(
                existing = existing,
                mergedEps = mergedEps,
                anime = mergedAnime,
                loadedEpisodes = loadedEpisodes,
            )
            val hideOnHome = status == TrackerStatus.ON_HOLD || status == TrackerStatus.DROPPED
            val isLatest = if (status == TrackerStatus.COMPLETED) true else head.isAtLatestEpisode
            val updated = WatchHistoryEntry(
                anime = mergedAnime,
                currentEpisodeNum = head.currentEpisodeNum,
                currentVideoId = head.currentVideoId,
                progressMs = head.progressMs,
                durationMs = head.durationMs,
                completed = if (status == TrackerStatus.COMPLETED && head.currentEpisodeNum.isNotBlank()) true else head.completed,
                isAtLatestEpisode = isLatest,
                hiddenFromContinueWatching = hideOnHome,
                updatedAt = maxOf(existing?.updatedAt ?: 0L, nowMs),
                newEpisodeDetectedAt = if (isLatest || hideOnHome) 0L else (existing?.newEpisodeDetectedAt ?: 0L),
                episodesProgress = mergedEps,
                trackerStatus = status,
                userRating = existing?.userRating,
                rewatchCount = existing?.rewatchCount ?: 0,
                personalNote = existing?.personalNote.orEmpty(),
                statusUpdatedAt = nowMs,
                metaUpdatedAt = existing?.metaUpdatedAt ?: 0L,
            )
            mutable.add(0, updated)
            mutable
        }
    }

    fun updateTrackerMetadata(
        anime: AnimeItem,
        userRating: Int?,
        rewatchCount: Int,
        personalNote: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val cleanRating = userRating?.coerceIn(1, 10)
        val cleanRewatch = rewatchCount.coerceIn(0, 99)
        val cleanNote = personalNote.trim().take(500)

        store.update { current ->
            val mutable = current.toMutableList()
            val idx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (idx >= 0) mutable.removeAt(idx) else null
            val mergedAnime = mergeRichAnimeMetadata(anime, existing?.anime)
            val updated = if (existing != null) {
                existing.copy(
                    anime = mergedAnime,
                    userRating = cleanRating,
                    rewatchCount = cleanRewatch,
                    personalNote = cleanNote,
                    metaUpdatedAt = nowMs,
                )
            } else {
                WatchHistoryEntry(
                    anime = mergedAnime,
                    currentEpisodeNum = "",
                    currentVideoId = "",
                    progressMs = 0L,
                    durationMs = 0L,
                    completed = false,
                    isAtLatestEpisode = false,
                    hiddenFromContinueWatching = false,
                    updatedAt = nowMs,
                    trackerStatus = TrackerStatus.PLAN_TO_WATCH,
                    userRating = cleanRating,
                    rewatchCount = cleanRewatch,
                    personalNote = cleanNote,
                    statusUpdatedAt = nowMs,
                    metaUpdatedAt = nowMs,
                )
            }
            if (idx >= 0) mutable.add(idx, updated) else mutable.add(0, updated)
            mutable
        }
    }

    fun setEpisodeWatched(
        anime: AnimeItem,
        episode: EpisodeItem,
        watched: Boolean,
        totalLoadedEpisodes: List<EpisodeItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { current ->
            val mutable = current.toMutableList()
            val idx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (idx >= 0) mutable.removeAt(idx) else null
            val mergedAnime = mergeRichAnimeMetadata(anime, existing?.anime).let { base ->
                if (totalLoadedEpisodes.isNotEmpty()) {
                    val lastInt = totalLoadedEpisodes.lastOrNull()?.number?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull()
                    val bestCount = lastInt?.takeIf { it > 0 } ?: totalLoadedEpisodes.size
                    base.copy(releasedEpisodes = maxOf(base.releasedEpisodes, bestCount))
                } else {
                    base
                }
            }
            val mergedEps = LinkedHashMap(existing?.episodesProgress ?: emptyMap())
            val defaultEpDurationMs = episode.runtimeSeconds.takeIf { it > 0 }?.times(1000L)
                ?: ((mergedAnime.runtimeMinutes?.takeIf { it > 0 } ?: if (mergedAnime.type.equals("Movie", true)) 95 else 24) * 60_000L)

            if (watched) {
                mergedEps[episode.number] = EpisodeProgress(
                    episodeNum = episode.number,
                    videoId = episode.videoId,
                    positionMs = 0L,
                    durationMs = defaultEpDurationMs,
                    completed = true,
                    updatedAt = nowMs,
                )
            } else {
                mergedEps.remove(episode.number)
            }

            val head = recomputeHeadFromEpisodes(
                existing = existing,
                mergedEps = mergedEps,
                anime = mergedAnime,
                loadedEpisodes = totalLoadedEpisodes,
            )
            val prevStatus = existing?.trackerStatus
            val nextStatus = when {
                watched && (prevStatus == TrackerStatus.PLAN_TO_WATCH || prevStatus == TrackerStatus.ON_HOLD || prevStatus == TrackerStatus.DROPPED || prevStatus == TrackerStatus.WATCHING) -> null
                !watched && prevStatus == TrackerStatus.COMPLETED -> null
                !watched && mergedEps.isEmpty() && prevStatus == null -> TrackerStatus.PLAN_TO_WATCH
                else -> prevStatus
            }
            val updated = WatchHistoryEntry(
                anime = mergedAnime,
                currentEpisodeNum = head.currentEpisodeNum,
                currentVideoId = head.currentVideoId,
                progressMs = head.progressMs,
                durationMs = head.durationMs,
                completed = head.completed,
                isAtLatestEpisode = head.isAtLatestEpisode,
                hiddenFromContinueWatching = if (watched) false else (existing?.hiddenFromContinueWatching ?: false),
                updatedAt = if (watched) nowMs else (existing?.updatedAt ?: nowMs),
                newEpisodeDetectedAt = if (head.isAtLatestEpisode) 0L else (existing?.newEpisodeDetectedAt ?: 0L),
                episodesProgress = mergedEps,
                trackerStatus = nextStatus,
                userRating = existing?.userRating,
                rewatchCount = existing?.rewatchCount ?: 0,
                personalNote = existing?.personalNote.orEmpty(),
                statusUpdatedAt = if (nextStatus != prevStatus) nowMs else (existing?.statusUpdatedAt ?: 0L),
                metaUpdatedAt = existing?.metaUpdatedAt ?: 0L,
            )
            mutable.add(0, updated)
            mutable
        }
    }

    fun markEpisodesWatchedUpTo(
        anime: AnimeItem,
        episodes: List<EpisodeItem>,
        upToIndexInclusive: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (episodes.isEmpty() || upToIndexInclusive < 0) return
        val safeEnd = upToIndexInclusive.coerceAtMost(episodes.lastIndex)
        store.update { current ->
            val mutable = current.toMutableList()
            val idx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (idx >= 0) mutable.removeAt(idx) else null
            val lastInt = episodes.lastOrNull()?.number?.trim()?.split(".", "-")?.firstOrNull()?.toIntOrNull()
            val bestCount = lastInt?.takeIf { it > 0 } ?: episodes.size
            val mergedAnime = mergeRichAnimeMetadata(anime, existing?.anime).copy(
                releasedEpisodes = maxOf(anime.releasedEpisodes, existing?.anime?.releasedEpisodes ?: 0, bestCount),
            )
            val mergedEps = LinkedHashMap(existing?.episodesProgress ?: emptyMap())
            val fallbackDur = (mergedAnime.runtimeMinutes?.takeIf { it > 0 } ?: if (mergedAnime.type.equals("Movie", true)) 95 else 24) * 60_000L

            for (i in 0..safeEnd) {
                val ep = episodes[i]
                val prev = mergedEps[ep.number]
                if (prev?.completed != true) {
                    val epDur = ep.runtimeSeconds.takeIf { it > 0 }?.times(1000L) ?: fallbackDur
                    mergedEps[ep.number] = EpisodeProgress(
                        episodeNum = ep.number,
                        videoId = ep.videoId,
                        positionMs = 0L,
                        durationMs = epDur,
                        completed = true,
                        updatedAt = nowMs,
                    )
                }
            }

            val head = recomputeHeadFromEpisodes(
                existing = existing,
                mergedEps = mergedEps,
                anime = mergedAnime,
                loadedEpisodes = episodes,
            )
            val prevStatus = existing?.trackerStatus
            val nextStatus = when (prevStatus) {
                TrackerStatus.PLAN_TO_WATCH,
                TrackerStatus.ON_HOLD,
                TrackerStatus.DROPPED,
                TrackerStatus.WATCHING,
                -> null
                else -> prevStatus
            }
            val updated = WatchHistoryEntry(
                anime = mergedAnime,
                currentEpisodeNum = head.currentEpisodeNum,
                currentVideoId = head.currentVideoId,
                progressMs = head.progressMs,
                durationMs = head.durationMs,
                completed = head.completed,
                isAtLatestEpisode = head.isAtLatestEpisode,
                hiddenFromContinueWatching = false,
                updatedAt = nowMs,
                newEpisodeDetectedAt = if (head.isAtLatestEpisode) 0L else 0L,
                episodesProgress = mergedEps,
                trackerStatus = nextStatus,
                userRating = existing?.userRating,
                rewatchCount = existing?.rewatchCount ?: 0,
                personalNote = existing?.personalNote.orEmpty(),
                statusUpdatedAt = if (nextStatus != prevStatus) nowMs else (existing?.statusUpdatedAt ?: 0L),
                metaUpdatedAt = existing?.metaUpdatedAt ?: 0L,
            )
            mutable.add(0, updated)
            mutable
        }
    }

    fun clearWatchedEpisodes(
        anime: AnimeItem,
        keepInWatchlist: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { current ->
            val mutable = current.toMutableList()
            val idx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (idx >= 0) mutable.removeAt(idx) else return@update current
            val nextStatus = if (keepInWatchlist) TrackerStatus.PLAN_TO_WATCH else existing.trackerStatus
            val updated = existing.copy(
                currentEpisodeNum = "",
                currentVideoId = "",
                progressMs = 0L,
                durationMs = 0L,
                completed = false,
                isAtLatestEpisode = false,
                hiddenFromContinueWatching = false,
                newEpisodeDetectedAt = 0L,
                episodesProgress = emptyMap(),
                trackerStatus = nextStatus,
                statusUpdatedAt = nowMs,
            )
            mutable.add(idx.coerceIn(0, mutable.size), updated)
            mutable
        }
    }

    fun incrementNextEpisodeWatched(
        anime: AnimeItem,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val existingBefore = getEntry(anime.uniqueKey)
        val mergedAnimePre = mergeRichAnimeMetadata(anime, existingBefore?.anime)
        val maxCompleted = existingBefore?.episodesProgress?.values
            ?.filter { it.completed }
            ?.mapNotNull { it.episodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull() }
            ?.maxOrNull()
            ?: if (existingBefore?.completed == true) {
                existingBefore.currentEpisodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull() ?: 0
            } else {
                0
            }
        val nextEpInt = maxCompleted + 1
        val cap = mergedAnimePre.releasedEpisodes.takeIf { it > 0 }
            ?: mergedAnimePre.totalEpisodes?.takeIf { it > 0 }
        if (cap != null && nextEpInt > cap) return null

        val nextEpStr = nextEpInt.toString()
        val defaultDur = (mergedAnimePre.runtimeMinutes?.takeIf { it > 0 } ?: if (mergedAnimePre.type.equals("Movie", true)) 95 else 24) * 60_000L

        store.update { current ->
            val mutable = current.toMutableList()
            val idx = mutable.indexOfFirst { it.uniqueKey == anime.uniqueKey }
            val existing = if (idx >= 0) mutable.removeAt(idx) else null
            val mergedAnime = mergeRichAnimeMetadata(anime, existing?.anime)
            val mergedEps = LinkedHashMap(existing?.episodesProgress ?: emptyMap())
            mergedEps[nextEpStr] = EpisodeProgress(
                episodeNum = nextEpStr,
                videoId = "",
                positionMs = 0L,
                durationMs = defaultDur,
                completed = true,
                updatedAt = nowMs,
            )
            val isAtLatest = (cap != null && nextEpInt >= cap) ||
                (mergedAnime.type.equals("Movie", ignoreCase = true) && nextEpInt >= 1)
            val prevStatus = existing?.trackerStatus
            val nextStatus = when (prevStatus) {
                TrackerStatus.PLAN_TO_WATCH,
                TrackerStatus.ON_HOLD,
                TrackerStatus.DROPPED,
                TrackerStatus.WATCHING,
                -> null
                else -> prevStatus
            }
            val updated = WatchHistoryEntry(
                anime = mergedAnime,
                currentEpisodeNum = nextEpStr,
                currentVideoId = "",
                progressMs = 0L,
                durationMs = defaultDur,
                completed = true,
                isAtLatestEpisode = isAtLatest,
                hiddenFromContinueWatching = false,
                updatedAt = nowMs,
                newEpisodeDetectedAt = 0L,
                episodesProgress = mergedEps,
                trackerStatus = nextStatus,
                userRating = existing?.userRating,
                rewatchCount = existing?.rewatchCount ?: 0,
                personalNote = existing?.personalNote.orEmpty(),
                statusUpdatedAt = if (nextStatus != prevStatus) nowMs else (existing?.statusUpdatedAt ?: 0L),
                metaUpdatedAt = existing?.metaUpdatedAt ?: 0L,
            )
            mutable.add(0, updated)
            mutable
        }
        return nextEpStr
    }

    fun remove(uniqueKey: String) {
        store.update { current -> current.filterNot { it.uniqueKey == uniqueKey } }
    }

    fun clearAll() {
        store.update { emptyList() }
    }

    fun replaceAll(entries: List<WatchHistoryEntry>) {
        store.update { entries.sortedByDescending { it.updatedAt } }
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
                    val upgradingUnstartedToWatched = prevCompleted == 0 && prev.progressMs <= 0L && incCompleted > 0
                    val primary = when {
                        upgradingUnstartedToWatched -> inc
                        inc.updatedAt > prev.updatedAt -> inc
                        prev.updatedAt > inc.updatedAt -> {
                            // Heal partial/truncated imports (e.g. 47/224) when a fuller caught-up import arrives
                            if (incCompleted > prevCompleted && inc.isAtLatestEpisode) inc else prev
                        }
                        incCompleted >= prevCompleted -> inc
                        else -> prev
                    }
                    val fallbackAnime = if (primary === inc) prev.anime else inc.anime
                    val shouldHide = if (upgradingUnstartedToWatched) {
                        inc.hiddenFromContinueWatching
                    } else {
                        inc.hiddenFromContinueWatching ||
                            (prev.hiddenFromContinueWatching && prev.updatedAt >= inc.updatedAt)
                    }
                    val mergedAnime = mergeRichAnimeMetadata(primary.anime, fallbackAnime)
                    val mergedDetectedAt = if (primary.isCaughtUp) {
                        0L
                    } else {
                        maxOf(prev.newEpisodeDetectedAt, inc.newEpisodeDetectedAt)
                    }
                    val mergedStatusUpdatedAt = maxOf(prev.statusUpdatedAt, inc.statusUpdatedAt)
                    val mergedStatus = when {
                        upgradingUnstartedToWatched -> inc.trackerStatus
                        inc.statusUpdatedAt > prev.statusUpdatedAt -> inc.trackerStatus
                        prev.statusUpdatedAt > inc.statusUpdatedAt -> prev.trackerStatus
                        primary === inc -> inc.trackerStatus ?: prev.trackerStatus
                        else -> prev.trackerStatus ?: inc.trackerStatus
                    }
                    val mergedMetaUpdatedAt = maxOf(prev.metaUpdatedAt, inc.metaUpdatedAt)
                    val preferIncMeta = when {
                        inc.metaUpdatedAt > prev.metaUpdatedAt -> true
                        prev.metaUpdatedAt > inc.metaUpdatedAt -> false
                        else -> primary === inc
                    }
                    val mergedRating = if (preferIncMeta) {
                        inc.userRating ?: prev.userRating
                    } else {
                        prev.userRating ?: inc.userRating
                    }
                    val mergedRewatch = if (inc.metaUpdatedAt != prev.metaUpdatedAt) {
                        if (preferIncMeta) inc.rewatchCount else prev.rewatchCount
                    } else {
                        maxOf(prev.rewatchCount, inc.rewatchCount)
                    }
                    val mergedNote = if (preferIncMeta) {
                        inc.personalNote.ifBlank { prev.personalNote }
                    } else {
                        prev.personalNote.ifBlank { inc.personalNote }
                    }
                    byKey[inc.uniqueKey] = primary.copy(
                        anime = mergedAnime,
                        hiddenFromContinueWatching = shouldHide,
                        updatedAt = maxOf(prev.updatedAt, inc.updatedAt),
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
            }
            byKey.values.sortedByDescending { it.updatedAt }
        }
    }

    /**
     * Self-heals real-world library discrepancies without data loss:
     * 1) Merges duplicate SUB+ITA copies of the same AnimeUnity ID when at least one is a synthetic import.
     * 2) Clamps synthetic excess episode keys on seasons with a recap `.5` episode (e.g. Solo Leveling 13/12).
     * Returns the set of dropped duplicate `uniqueKey`s so callers can record cloud tombstones.
     */
    fun healLibraryDiscrepancies(
        preferredLanguageById: Map<String, Boolean> = emptyMap(),
    ): Set<String> {
        val removedKeys = LinkedHashSet<String>()
        store.update { current ->
            if (current.isEmpty()) return@update current

            fun isSyntheticEntry(e: WatchHistoryEntry): Boolean =
                e.currentVideoId.isBlank() && e.episodesProgress.values.all { it.videoId.isBlank() }

            fun clampSyntheticRecapExcess(e: WatchHistoryEntry): WatchHistoryEntry {
                if (!isSyntheticEntry(e)) return e
                val tot = e.anime.totalEpisodes?.takeIf { it > 0 } ?: return e
                if (e.anime.releasedEpisodes != tot + 1) return e
                val excessKey = (tot + 1).toString()
                if ("0" in e.episodesProgress || excessKey !in e.episodesProgress) return e
                if (!(1..tot).all { it.toString() in e.episodesProgress }) return e
                val cleanedEps = LinkedHashMap(e.episodesProgress).apply { remove(excessKey) }
                val nextCur = if (e.currentEpisodeNum.trim() == excessKey) tot.toString() else e.currentEpisodeNum
                return e.copy(
                    currentEpisodeNum = nextCur,
                    completed = true,
                    isAtLatestEpisode = true,
                    episodesProgress = cleanedEps,
                )
            }

            val byAnimeId = LinkedHashMap<String, MutableList<WatchHistoryEntry>>()
            for (entry in current) {
                val gKey = entry.anime.id.takeIf { it.isNotBlank() } ?: entry.uniqueKey
                byAnimeId.getOrPut(gKey) { mutableListOf() }.add(entry)
            }

            var changed = false
            val healed = ArrayList<WatchHistoryEntry>(current.size)

            for ((animeId, group) in byAnimeId) {
                if (group.size <= 1 || group.none { isSyntheticEntry(it) }) {
                    for (entry in group) {
                        val clamped = clampSyntheticRecapExcess(entry)
                        if (clamped !== entry) changed = true
                        healed.add(clamped)
                    }
                    continue
                }

                // Merge duplicate SUB + ITA entries sharing the same AnimeUnity ID
                val preferredDub = preferredLanguageById[animeId]
                val winner = group.sortedWith(
                    compareByDescending<WatchHistoryEntry> { !isSyntheticEntry(it) }
                        .thenByDescending { preferredDub != null && it.anime.isDub == preferredDub }
                        .thenByDescending { it.anime.anilistId > 0 || it.anime.malId > 0 }
                        .thenByDescending { it.completedEpisodesCount }
                        .thenByDescending { it.updatedAt }
                ).first()

                var mergedEps = winner.episodesProgress
                var mergedAnime = winner.anime
                var mergedRating = winner.userRating
                var mergedRewatch = winner.rewatchCount
                var mergedNote = winner.personalNote
                var mergedUpdatedAt = winner.updatedAt
                var mergedMetaUpdatedAt = winner.metaUpdatedAt
                var mergedStatus = winner.trackerStatus
                var mergedStatusUpdatedAt = winner.statusUpdatedAt

                for (other in group) {
                    if (other.uniqueKey == winner.uniqueKey) continue
                    removedKeys.add(other.uniqueKey)
                    changed = true
                    mergedEps = mergeEpisodeProgressMaps(mergedEps, other.episodesProgress)
                    mergedAnime = mergeRichAnimeMetadata(mergedAnime, other.anime)
                    if (mergedRating == null && other.userRating != null) {
                        mergedRating = other.userRating
                    } else if (other.userRating != null && other.metaUpdatedAt > mergedMetaUpdatedAt) {
                        mergedRating = other.userRating
                    }
                    mergedRewatch = maxOf(mergedRewatch, other.rewatchCount)
                    if (mergedNote.isBlank() && other.personalNote.isNotBlank()) {
                        mergedNote = other.personalNote
                    }
                    mergedUpdatedAt = maxOf(mergedUpdatedAt, other.updatedAt)
                    mergedMetaUpdatedAt = maxOf(mergedMetaUpdatedAt, other.metaUpdatedAt)
                    if (mergedStatus == null && other.trackerStatus != null && winner.completedEpisodesCount == 0) {
                        mergedStatus = other.trackerStatus
                        mergedStatusUpdatedAt = maxOf(mergedStatusUpdatedAt, other.statusUpdatedAt)
                    }
                }

                val head = recomputeHeadFromEpisodes(winner, mergedEps, mergedAnime)
                val mergedEntry = winner.copy(
                    anime = mergedAnime,
                    currentEpisodeNum = head.currentEpisodeNum.ifBlank { winner.currentEpisodeNum },
                    currentVideoId = head.currentVideoId.ifBlank { winner.currentVideoId },
                    progressMs = head.progressMs,
                    durationMs = if (head.durationMs > 0L) head.durationMs else winner.durationMs,
                    completed = head.completed || winner.completed,
                    isAtLatestEpisode = head.isAtLatestEpisode || winner.isAtLatestEpisode,
                    updatedAt = mergedUpdatedAt,
                    episodesProgress = mergedEps,
                    trackerStatus = mergedStatus,
                    userRating = mergedRating,
                    rewatchCount = mergedRewatch,
                    personalNote = mergedNote,
                    statusUpdatedAt = mergedStatusUpdatedAt,
                    metaUpdatedAt = mergedMetaUpdatedAt,
                )
                healed.add(clampSyntheticRecapExcess(mergedEntry))
            }

            if (changed) healed.sortedByDescending { it.updatedAt } else current
        }
        return removedKeys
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

    private data class ComputedHead(
        val currentEpisodeNum: String,
        val currentVideoId: String,
        val progressMs: Long,
        val durationMs: Long,
        val completed: Boolean,
        val isAtLatestEpisode: Boolean,
    )

    private fun recomputeHeadFromEpisodes(
        existing: WatchHistoryEntry?,
        mergedEps: Map<String, EpisodeProgress>,
        anime: AnimeItem,
        loadedEpisodes: List<EpisodeItem> = emptyList(),
    ): ComputedHead {
        if (mergedEps.isEmpty()) {
            return ComputedHead(
                currentEpisodeNum = "",
                currentVideoId = "",
                progressMs = 0L,
                durationMs = 0L,
                completed = false,
                isAtLatestEpisode = false,
            )
        }
        val inProgressLatest = mergedEps.values
            .filter { !it.completed && it.positionMs > 0L }
            .maxByOrNull { it.updatedAt }
        val highestCompleted = mergedEps.values
            .filter { it.completed }
            .maxWithOrNull(compareBy { SearchUtils.episodeSortKey(it.episodeNum) })
        val chosen = when {
            inProgressLatest != null && (highestCompleted == null || inProgressLatest.updatedAt >= highestCompleted.updatedAt) -> inProgressLatest
            highestCompleted != null -> highestCompleted
            else -> mergedEps.values.maxWithOrNull(compareBy { SearchUtils.episodeSortKey(it.episodeNum) })!!
        }
        val lastLoadedNum = loadedEpisodes.lastOrNull()?.number?.trim()
        val chosenInt = chosen.episodeNum.trim().split(".", "-").firstOrNull()?.toIntOrNull()
        val knownCap = lastLoadedNum?.split(".", "-")?.firstOrNull()?.toIntOrNull()
            ?: anime.releasedEpisodes.takeIf { it > 0 }
            ?: anime.totalEpisodes?.takeIf { it > 0 }
        val isAtLatest = chosen.completed && (
            (!lastLoadedNum.isNullOrBlank() && chosen.episodeNum.trim() == lastLoadedNum) ||
                (chosenInt != null && knownCap != null && chosenInt >= knownCap) ||
                (anime.type.equals("Movie", ignoreCase = true) && chosenInt == 1)
            )
        return ComputedHead(
            currentEpisodeNum = chosen.episodeNum,
            currentVideoId = chosen.videoId.ifBlank { existing?.currentVideoId.orEmpty() },
            progressMs = if (chosen.completed) 0L else chosen.positionMs,
            durationMs = chosen.durationMs,
            completed = chosen.completed,
            isAtLatestEpisode = isAtLatest,
        )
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
