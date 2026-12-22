package com.carloj005.awanime

import com.carloj005.awanime.data.integrations.ResolvedSuiteTvTarget
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AppBackupData
import com.carloj005.awanime.data.model.EpisodeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.buildTrackerItems
import com.carloj005.awanime.data.model.computeTrackerStats
import com.carloj005.awanime.data.model.resolveResumeTarget
import com.carloj005.awanime.data.network.SearchUtils
import com.carloj005.awanime.data.storage.HistoryRepository
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TrackerV150Test {

    @Test
    fun trackerMigration_classifiesLegacyHistoryFavoritesOngoingAndStoppedCorrectly() {
        val favOnly = AnimeItem(id = "10", title = "Dandadan", totalEpisodes = 12, releasedEpisodes = 12)
        val ongoingCaughtUp = AnimeItem(
            id = "7783",
            title = "Tougen Anki: Nikko Kegon Falls Arc",
            status = "In corso",
            releasedEpisodes = 10,
            totalEpisodes = 12,
        )
        val finishedSeason = AnimeItem(
            id = "20",
            title = "Chainsaw Man",
            status = "Finito",
            releasedEpisodes = 12,
            totalEpisodes = 12,
        )
        val pausedFromDismiss = AnimeItem(
            id = "3672",
            title = "Azur Lane",
            status = "Finito",
            releasedEpisodes = 12,
            totalEpisodes = 12,
        )
        val droppedShow = AnimeItem(
            id = "99",
            title = "Dropped Show",
            status = "In corso",
            releasedEpisodes = 8,
        )

        val history = listOf(
            WatchHistoryEntry(
                anime = ongoingCaughtUp,
                currentEpisodeNum = "10",
                currentVideoId = "v10",
                completed = true,
                isAtLatestEpisode = true,
            ),
            WatchHistoryEntry(
                anime = finishedSeason,
                currentEpisodeNum = "12",
                currentVideoId = "v12",
                completed = true,
                isAtLatestEpisode = true,
            ),
            WatchHistoryEntry(
                anime = pausedFromDismiss,
                currentEpisodeNum = "1",
                currentVideoId = "v1",
                completed = true,
                isAtLatestEpisode = false,
                hiddenFromContinueWatching = true,
            ),
            WatchHistoryEntry(
                anime = droppedShow,
                currentEpisodeNum = "2",
                currentVideoId = "v2",
                completed = true,
                isAtLatestEpisode = false,
                trackerStatus = TrackerStatus.DROPPED,
            ),
        )
        val favorites = listOf(favOnly, finishedSeason)

        val items = buildTrackerItems(history = history, favorites = favorites).associateBy { it.uniqueKey }

        // Favorite never started -> PLAN_TO_WATCH + isFavorite, NOT shown in Continue Watching
        val favItem = items["10_sub"]!!
        assertEquals(TrackerStatus.PLAN_TO_WATCH, favItem.status)
        assertTrue(favItem.isFavorite)
        assertFalse(favItem.entry.shouldShowInContinueWatching)

        // Ongoing caught-up -> stays WATCHING with isWaitingForNewEpisode = true, hidden from Home until Ep 11
        val tougenItem = items["7783_sub"]!!
        assertEquals(TrackerStatus.WATCHING, tougenItem.status)
        assertTrue(tougenItem.entry.isWaitingForNewEpisode)
        assertFalse(tougenItem.entry.shouldShowInContinueWatching)

        // Finishing the final planned episode (12/12) moves to COMPLETED even while status is still "In corso"
        val tougenFinaleEntry = WatchHistoryEntry(
            anime = ongoingCaughtUp.copy(releasedEpisodes = 12),
            currentEpisodeNum = "12",
            currentVideoId = "v12",
            completed = true,
            isAtLatestEpisode = true,
            episodesProgress = (1..12).associate { n ->
                n.toString() to EpisodeProgress(n.toString(), "v$n", completed = true, updatedAt = 1_000L)
            },
        )
        assertTrue(tougenFinaleEntry.isSeasonConcluded)
        assertEquals(TrackerStatus.COMPLETED, tougenFinaleEntry.effectiveTrackerStatus)
        assertFalse(tougenFinaleEntry.isWaitingForNewEpisode)

        // Concluded season finished -> COMPLETED + favorite preserved
        val csmItem = items["20_sub"]!!
        assertEquals(TrackerStatus.COMPLETED, csmItem.status)
        assertFalse(csmItem.entry.isWaitingForNewEpisode)
        assertTrue(csmItem.isFavorite)
        assertFalse(csmItem.entry.shouldShowInContinueWatching)

        // Dismissed / Suite TV stopped -> ON_HOLD, hidden from Home
        val azurItem = items["3672_sub"]!!
        assertEquals(TrackerStatus.ON_HOLD, azurItem.status)
        assertFalse(azurItem.entry.shouldShowInContinueWatching)

        // Explicit DROPPED -> DROPPED, hidden from Home
        val droppedItem = items["99_sub"]!!
        assertEquals(TrackerStatus.DROPPED, droppedItem.status)
        assertFalse(droppedItem.entry.shouldShowInContinueWatching)
    }

    @Test
    fun historyRepository_manualEpisodeCheckUncheckUpToIncrementAndClearWorkCleanly() = runTest {
        val tempDir = Files.createTempDirectory("aw_tracker_manual_test").toFile()
        try {
            val repo = HistoryRepository(tempDir)
            val anime = AnimeItem(
                id = "7783",
                title = "Tougen Anki",
                status = "In corso",
                releasedEpisodes = 10,
                totalEpisodes = 12,
                runtimeMinutes = 24,
            )
            val episodes = (1..10).map { n ->
                EpisodeItem(number = n.toString(), videoId = "v$n", runtimeSeconds = 1440)
            }

            // 1. Add to PLAN_TO_WATCH + set rating & note
            repo.setTrackerStatus(anime, TrackerStatus.PLAN_TO_WATCH, nowMs = 1_000L)
            repo.updateTrackerMetadata(anime, userRating = 9, rewatchCount = 1, personalNote = "Animazioni top!", nowMs = 1_100L)
            val initial = repo.getEntry(anime.uniqueKey)!!
            assertEquals(TrackerStatus.PLAN_TO_WATCH, initial.effectiveTrackerStatus)
            assertFalse(initial.shouldShowInContinueWatching)

            // 2. Mark Ep. 1..5 watched up to index 4 (preserving existing timestamps on re-run)
            repo.markEpisodesWatchedUpTo(anime, episodes, upToIndexInclusive = 4, nowMs = 2_000L)
            val afterUpTo5 = repo.getEntry(anime.uniqueKey)!!
            assertEquals(5, afterUpTo5.completedEpisodesCount)
            assertEquals("5", afterUpTo5.currentEpisodeNum)
            assertEquals(TrackerStatus.WATCHING, afterUpTo5.effectiveTrackerStatus)
            assertTrue(afterUpTo5.shouldShowInContinueWatching)
            assertEquals(9, afterUpTo5.userRating)
            assertEquals("Animazioni top!", afterUpTo5.personalNote)
            assertEquals(5, resolveResumeTarget(episodes, afterUpTo5)!!.episodeIndex) // Ep. 6

            // 3. Uncheck Ep. 5 -> head drops back to Ep. 4 and resume points to Ep. 5
            repo.setEpisodeWatched(anime, episodes[4], watched = false, totalLoadedEpisodes = episodes, nowMs = 3_000L)
            val afterUncheck5 = repo.getEntry(anime.uniqueKey)!!
            assertEquals(4, afterUncheck5.completedEpisodesCount)
            assertEquals("4", afterUncheck5.currentEpisodeNum)
            assertEquals(4, resolveResumeTarget(episodes, afterUncheck5)!!.episodeIndex) // Ep. 5

            // 4. Re-check up to Ep. 9 (preserving Ep. 1..4 timestamp = 2_000L)
            repo.markEpisodesWatchedUpTo(anime, episodes, upToIndexInclusive = 8, nowMs = 4_000L)
            val afterUpTo9 = repo.getEntry(anime.uniqueKey)!!
            assertEquals(2_000L, afterUpTo9.episodesProgress["1"]!!.updatedAt)
            assertEquals(4_000L, afterUpTo9.episodesProgress["9"]!!.updatedAt)
            assertEquals("9", afterUpTo9.currentEpisodeNum)

            // 5. +1 ep. button advances 9 -> 10 (reaches releasedEpisodes cap 10 -> waiting for Ep. 11)
            val incremented = repo.incrementNextEpisodeWatched(anime, nowMs = 5_000L)
            assertEquals("10", incremented)
            val atCap = repo.getEntry(anime.uniqueKey)!!
            assertEquals("10", atCap.currentEpisodeNum)
            assertTrue(atCap.isAtLatestEpisode)
            assertTrue(atCap.isWaitingForNewEpisode)
            assertFalse(atCap.shouldShowInContinueWatching)

            // Further +1 beyond cap returns null
            assertNull(repo.incrementNextEpisodeWatched(anime, nowMs = 6_000L))

            // 6. Clear watched episodes returns to PLAN_TO_WATCH without losing rating/note
            repo.clearWatchedEpisodes(anime, keepInWatchlist = true, nowMs = 7_000L)
            val cleared = repo.getEntry(anime.uniqueKey)!!
            assertEquals(0, cleared.completedEpisodesCount)
            assertEquals("", cleared.currentEpisodeNum)
            assertEquals(TrackerStatus.PLAN_TO_WATCH, cleared.effectiveTrackerStatus)
            assertEquals(9, cleared.userRating)
            assertEquals("Animazioni top!", cleared.personalNote)
            assertEquals(0, resolveResumeTarget(episodes, cleared)!!.episodeIndex) // Back to Ep. 1
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun trackerStats_andMetadataClamping_computeAccurateWatchTimeEpisodesAndRatings() = runTest {
        val tempDir = Files.createTempDirectory("aw_tracker_stats_test").toFile()
        try {
            val repo = HistoryRepository(tempDir)
            val anime = AnimeItem(id = "50", title = "Solo Leveling", status = "Finito", releasedEpisodes = 12, runtimeMinutes = 24)
            repo.updateTrackerMetadata(
                anime = anime,
                userRating = 99, // clamped to 10
                rewatchCount = 1,
                personalNote = "a".repeat(600), // clamped to 500
                nowMs = 1_000L,
            )
            val clamped = repo.getEntry(anime.uniqueKey)!!
            assertEquals(10, clamped.userRating)
            assertEquals(1, clamped.rewatchCount)
            assertEquals(500, clamped.personalNote.length)

            val eps12 = (1..12).associate { n ->
                n.toString() to EpisodeProgress(
                    episodeNum = n.toString(),
                    videoId = "v$n",
                    durationMs = 24L * 60_000L,
                    completed = true,
                    updatedAt = 1_000L,
                )
            }
            val movie = AnimeItem(id = "51", title = "Suzume", type = "Movie", status = "Finito", runtimeMinutes = 120)
            val items = listOf(
                buildTrackerItems(
                    history = listOf(
                        WatchHistoryEntry(
                            anime = anime,
                            currentEpisodeNum = "12",
                            currentVideoId = "v12",
                            completed = true,
                            isAtLatestEpisode = true,
                            episodesProgress = eps12,
                            userRating = 10,
                            rewatchCount = 1, // watched twice -> 24 eps * 24 min = 576 min
                        ),
                        WatchHistoryEntry(
                            anime = movie,
                            currentEpisodeNum = "1",
                            currentVideoId = "vm1",
                            completed = true,
                            isAtLatestEpisode = true,
                            episodesProgress = mapOf(
                                "1" to EpisodeProgress("1", "vm1", durationMs = 0L, completed = true, updatedAt = 2_000L),
                            ),
                            userRating = 8,
                            rewatchCount = 0, // fallback runtimeMinutes = 120 min
                        ),
                    ),
                    favorites = emptyList(),
                )
            ).flatten()

            val stats = computeTrackerStats(items)
            assertEquals(25, stats.totalEpisodesWatched) // 12*2 + 1
            assertEquals(696L, stats.totalWatchMinutes) // 576 + 120 = 11h 36m
            assertEquals("11h 36m", stats.formattedWatchTime())
            assertEquals(2, stats.completedSeriesCount)
            assertEquals(2, stats.ratedCount)
            assertEquals(9.0, stats.averageRating!!, 0.001)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun suiteTvZip_andHistoryMergeLww_andLibrarySearch_preserveRatingRewatchWatchlistStoppedAndNotes() = runTest {
        val tempDir = Files.createTempDirectory("aw_tracker_sync_test").toFile()
        try {
            val watchlistAnime = AnimeItem(id = "101", title = "Frieren", status = "Finito", releasedEpisodes = 28)
            val pausedAnime = AnimeItem(id = "102", title = "Azur Lane", status = "Finito", releasedEpisodes = 12)
            val ratedMovie = AnimeItem(id = "103", title = "Suzume", type = "Movie", status = "Finito", year = 2022)

            val history = listOf(
                WatchHistoryEntry(
                    anime = watchlistAnime,
                    currentEpisodeNum = "",
                    currentVideoId = "",
                    trackerStatus = TrackerStatus.PLAN_TO_WATCH,
                    userRating = 9,
                    rewatchCount = 2,
                    personalNote = "Consigliato da Marco",
                ),
                WatchHistoryEntry(
                    anime = pausedAnime,
                    currentEpisodeNum = "1",
                    currentVideoId = "v1",
                    completed = true,
                    hiddenFromContinueWatching = true,
                    trackerStatus = TrackerStatus.ON_HOLD,
                    episodesProgress = mapOf(
                        "1" to EpisodeProgress("1", "v1", completed = true, updatedAt = 1_700_000_000_000L),
                    ),
                ),
                WatchHistoryEntry(
                    anime = ratedMovie,
                    currentEpisodeNum = "1",
                    currentVideoId = "vm1",
                    completed = true,
                    userRating = 8,
                    rewatchCount = 1,
                    episodesProgress = mapOf(
                        "1" to EpisodeProgress("1", "vm1", completed = true, updatedAt = 1_710_000_000_000L),
                    ),
                ),
            )
            val targets = mapOf(
                watchlistAnime.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 424536, tvdbSeason = 1, canonicalTitle = "Frieren"),
                pausedAnime.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 367200, tvdbSeason = 1, canonicalTitle = "Azur Lane"),
                ratedMovie.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 335579, tmdbId = 916224, canonicalTitle = "Suzume"),
            )

            val exported = SuiteTvIntegration.buildNativeSuiteTvZip(
                history = history,
                favorites = emptyList(),
                resolvedTargetsByKey = targets,
                appVersion = "1.5.0",
                appBuild = 17,
            )
            val reimported = SuiteTvIntegration.parseImportedSuiteTvBytes(exported.zipBytes)

            val impFrieren = reimported.firstOrNull { !it.isMovie && it.tvdbId == 424536 }
            assertNotNull(impFrieren)
            assertTrue(impFrieren!!.isWatchlisted)
            assertEquals(9, impFrieren.userRating)
            assertEquals(2, impFrieren.rewatchCount)

            val impAzur = reimported.firstOrNull { !it.isMovie && it.tvdbId == 367200 }
            assertNotNull(impAzur)
            assertTrue(impAzur!!.isSnoozed)
            assertFalse(impAzur.isStopped)

            val impSuzume = reimported.firstOrNull { it.isMovie && it.tvdbId == 335579 }
            assertNotNull(impSuzume)
            assertEquals(8, impSuzume!!.userRating)
            assertEquals(1, impSuzume.rewatchCount)

            // LWW merge on statusUpdatedAt & metaUpdatedAt
            val repo = HistoryRepository(tempDir)
            repo.mergeImport(
                listOf(
                    WatchHistoryEntry(
                        anime = watchlistAnime,
                        currentEpisodeNum = "1",
                        currentVideoId = "v1",
                        completed = true,
                        updatedAt = 2_000L,
                        trackerStatus = TrackerStatus.WATCHING,
                        userRating = 7,
                        personalNote = "Vecchia nota",
                        statusUpdatedAt = 2_000L,
                        metaUpdatedAt = 2_000L,
                    )
                )
            )
            repo.mergeImport(
                listOf(
                    WatchHistoryEntry(
                        anime = watchlistAnime,
                        currentEpisodeNum = "1",
                        currentVideoId = "v1",
                        completed = true,
                        updatedAt = 1_500L,
                        trackerStatus = TrackerStatus.ON_HOLD,
                        userRating = 10,
                        personalNote = "Capolavoro assoluto",
                        statusUpdatedAt = 5_000L,
                        metaUpdatedAt = 5_000L,
                    )
                )
            )
            val merged = repo.getEntry(watchlistAnime.uniqueKey)!!
            assertEquals(TrackerStatus.ON_HOLD, merged.trackerStatus)
            assertEquals(10, merged.userRating)
            assertEquals("Capolavoro assoluto", merged.personalNote)

            // Backup schema v4 round-trip and backward compatibility with legacy v3 JSON
            val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
            val v4Backup = json.encodeToString(AppBackupData(history = listOf(merged)))
            val decodedV4 = json.decodeFromString<AppBackupData>(v4Backup)
            assertEquals(4, decodedV4.schemaVersion)
            assertEquals(10, decodedV4.history.first().userRating)
            assertEquals("Capolavoro assoluto", decodedV4.history.first().personalNote)
            val legacyV3Decoded = json.decodeFromString<AppBackupData>("""{"schemaVersion":3}""")
            assertEquals(3, legacyV3Decoded.schemaVersion)
            assertEquals(UserProfile(), legacyV3Decoded.profile)

            // Library search matches words inside personalNote via extraTextSelector
            val matchedByNote = SearchUtils.filterLibraryItems(
                items = history,
                rawQuery = "Marco",
                extraTextSelector = { it.personalNote },
            ) { it.anime }
            assertEquals(listOf("101_sub"), matchedByNote.map { it.uniqueKey })
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
