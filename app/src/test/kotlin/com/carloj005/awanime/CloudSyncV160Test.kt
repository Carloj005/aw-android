package com.carloj005.awanime

import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AppSettings
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.ThemeMode
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.sync.CloudChunkCodec
import com.carloj005.awanime.data.sync.CloudSyncMerger
import com.carloj005.awanime.data.sync.CloudSyncPayload
import com.carloj005.awanime.data.sync.CompactCloudHistoryEntry
import com.carloj005.awanime.data.sync.CompactWatchedEpisodes
import com.carloj005.awanime.data.sync.FavoriteSyncStamp
import com.carloj005.awanime.data.sync.LocalSyncMetadata
import com.carloj005.awanime.data.sync.PortableCloudSettings
import com.carloj005.awanime.data.sync.SyncMetadataRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class CloudSyncV160Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleAnime(
        id: String,
        title: String = "Anime $id",
        plot: String = "",
        released: Int = 12,
        total: Int? = 12,
    ) = AnimeItem(
        id = id,
        slug = "anime-$id",
        title = title,
        type = "TV",
        year = 2025,
        totalEpisodes = total,
        releasedEpisodes = released,
        status = "In corso",
        posterUrl = "https://cdn.example.com/$id.jpg",
        plot = plot,
        genres = listOf("Azione", "Fantasy"),
    )

    @Test
    fun multiDeviceMergeUnionsEpisodesPreservesHeadAndLocalPlot() {
        val localAnime = sampleAnime(id = "101", title = "Solo Leveling", plot = "Trama dettagliata salvata in locale.")
        val remoteAnime = sampleAnime(id = "101", title = "Solo Leveling", plot = "", released = 12)

        val localEps = (1..5).associate { ep ->
            ep.toString() to EpisodeProgress(
                episodeNum = ep.toString(),
                videoId = "v$ep",
                positionMs = 0L,
                durationMs = 1_440_000L,
                completed = true,
                updatedAt = ep * 1000L,
            )
        }
        val remoteEps = (4..8).associate { ep ->
            ep.toString() to EpisodeProgress(
                episodeNum = ep.toString(),
                videoId = "v$ep",
                positionMs = 0L,
                durationMs = 1_440_000L,
                completed = true,
                updatedAt = ep * 1000L,
            )
        } + mapOf(
            "9" to EpisodeProgress(
                episodeNum = "9",
                videoId = "v9",
                positionMs = 750_000L, // 12:30
                durationMs = 1_440_000L,
                completed = false,
                updatedAt = 9_500L,
            )
        )

        val localEntry = WatchHistoryEntry(
            anime = localAnime,
            currentEpisodeNum = "5",
            currentVideoId = "v5",
            progressMs = 0L,
            durationMs = 1_440_000L,
            completed = true,
            updatedAt = 5_000L,
            episodesProgress = localEps,
        )
        val remoteEntry = WatchHistoryEntry(
            anime = remoteAnime,
            currentEpisodeNum = "9",
            currentVideoId = "v9",
            progressMs = 750_000L,
            durationMs = 1_440_000L,
            completed = false,
            updatedAt = 9_500L,
            episodesProgress = remoteEps,
        )

        val merged = CloudSyncMerger.merge(
            localHistory = listOf(localEntry),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localMeta = LocalSyncMetadata(),
            remotePayload = CloudSyncPayload(
                updatedAtMs = 9_500L,
                history = listOf(CompactCloudHistoryEntry.fromEntry(remoteEntry)),
            ),
            nowMs = 10_000L,
        )

        assertEquals(1, merged.history.size)
        val result = merged.history.single()
        assertEquals("9", result.currentEpisodeNum)
        assertEquals(750_000L, result.progressMs)
        assertFalse(result.completed)
        for (ep in 1..8) {
            assertTrue("Ep $ep should be completed", result.episodesProgress[ep.toString()]?.completed == true)
        }
        assertEquals(750_000L, result.episodesProgress["9"]?.positionMs)
        assertEquals("Trama dettagliata salvata in locale.", result.anime.plot)
    }

    @Test
    fun lwwStatusAndMetadataIncludingExplicitClearOfRatingAndNote() {
        val anime = sampleAnime("202", "Frieren")
        val localEntry = WatchHistoryEntry(
            anime = anime,
            currentEpisodeNum = "10",
            currentVideoId = "v10",
            updatedAt = 2_000L,
            trackerStatus = TrackerStatus.WATCHING,
            statusUpdatedAt = 2_000L,
            userRating = 9,
            rewatchCount = 1,
            personalNote = "Capolavoro assoluto",
            metaUpdatedAt = 2_000L,
        )
        val remoteEntry = WatchHistoryEntry(
            anime = anime,
            currentEpisodeNum = "10",
            currentVideoId = "v10",
            updatedAt = 2_000L,
            trackerStatus = TrackerStatus.ON_HOLD,
            statusUpdatedAt = 5_000L,
            userRating = null,
            rewatchCount = 2,
            personalNote = "",
            metaUpdatedAt = 6_000L,
        )

        val merged = CloudSyncMerger.merge(
            localHistory = listOf(localEntry),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localMeta = LocalSyncMetadata(),
            remotePayload = CloudSyncPayload(
                updatedAtMs = 6_000L,
                history = listOf(CompactCloudHistoryEntry.fromEntry(remoteEntry)),
            ),
            nowMs = 7_000L,
        )

        val result = merged.history.single()
        assertEquals(TrackerStatus.ON_HOLD, result.trackerStatus)
        assertEquals(5_000L, result.statusUpdatedAt)
        assertNull("Newer metaUpdatedAt should allow clearing userRating to null", result.userRating)
        assertEquals("", result.personalNote)
        assertEquals(2, result.rewatchCount)
        assertEquals(6_000L, result.metaUpdatedAt)
    }

    @Test
    fun tombstoneDeletionPropagatesAndNewerWatchResurrects() {
        val anime = sampleAnime("303", "Jujutsu Kaisen")
        val oldEntry = WatchHistoryEntry(
            anime = anime,
            currentEpisodeNum = "3",
            currentVideoId = "v3",
            updatedAt = 3_000L,
            statusUpdatedAt = 3_000L,
            metaUpdatedAt = 3_000L,
        )

        // Device B still has oldEntry (t=3000), Device A deleted it at t=5000
        val afterDelete = CloudSyncMerger.merge(
            localHistory = listOf(oldEntry),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localMeta = LocalSyncMetadata(),
            remotePayload = CloudSyncPayload(
                updatedAtMs = 5_000L,
                history = emptyList(),
                removedTrackerKeys = mapOf(anime.uniqueKey to 5_000L),
            ),
            nowMs = 5_500L,
        )
        assertTrue("Entry older than tombstone must be deleted without zombie resurrection", afterDelete.history.isEmpty())
        assertEquals(5_000L, afterDelete.metadata.removedTrackerKeys[anime.uniqueKey])

        // Later Device B re-watches the anime at t=7000 > tombstone 5000 -> resurrection!
        val rewatched = oldEntry.copy(updatedAt = 7_000L, currentEpisodeNum = "4")
        val afterResurrect = CloudSyncMerger.merge(
            localHistory = listOf(rewatched),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localMeta = afterDelete.metadata,
            remotePayload = CloudSyncPayload(
                updatedAtMs = 5_000L,
                history = emptyList(),
                removedTrackerKeys = mapOf(anime.uniqueKey to 5_000L),
            ),
            nowMs = 8_000L,
        )
        assertEquals(1, afterResurrect.history.size)
        assertEquals("4", afterResurrect.history.single().currentEpisodeNum)
        assertNull("Resurrection must clear tombstone", afterResurrect.metadata.removedTrackerKeys[anime.uniqueKey])
    }

    @Test
    fun favoritesLwwPreservesPreLoginLocalFavoritesAndPropagatesUnfavorite() {
        val localPreLoginFav = sampleAnime("401", "Dandadan")
        val sharedFav = sampleAnime("402", "Chainsaw Man")
        val remoteOnlyFav = sampleAnime("403", "Bleach")

        val merged = CloudSyncMerger.merge(
            localHistory = emptyList(),
            localFavorites = listOf(localPreLoginFav, sharedFav),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localMeta = LocalSyncMetadata(
                favoriteStamps = mapOf(
                    sharedFav.uniqueKey to FavoriteSyncStamp(isFavorite = true, updatedAt = 2_000L),
                ),
            ),
            remotePayload = CloudSyncPayload(
                updatedAtMs = 6_000L,
                favorites = listOf(remoteOnlyFav),
                favoriteStamps = mapOf(
                    sharedFav.uniqueKey to FavoriteSyncStamp(isFavorite = false, updatedAt = 6_000L),
                    remoteOnlyFav.uniqueKey to FavoriteSyncStamp(isFavorite = true, updatedAt = 4_000L),
                ),
            ),
            nowMs = 7_000L,
        )

        val mergedKeys = merged.favorites.map { it.uniqueKey }.toSet()
        assertTrue("Pre-login local favorite must survive first sync", localPreLoginFav.uniqueKey in mergedKeys)
        assertTrue("Remote favorite must be pulled", remoteOnlyFav.uniqueKey in mergedKeys)
        assertFalse("Explicit newer remote unfavorite must propagate", sharedFav.uniqueKey in mergedKeys)
    }

    @Test
    fun compactEpisodeCodecAndMultiChunkSplitReassembly() {
        // 1. 1200-episode anime (One Piece scale) round-trip
        val onePieceEps = (1..1200).associate { ep ->
            ep.toString() to EpisodeProgress(
                episodeNum = ep.toString(),
                videoId = "",
                positionMs = 0L,
                durationMs = 1_440_000L,
                completed = true,
                updatedAt = 1_700_000_000_000L + ep,
            )
        } + mapOf(
            "1201" to EpisodeProgress(
                episodeNum = "1201",
                videoId = "v1201",
                positionMs = 420_000L,
                durationMs = 1_440_000L,
                completed = false,
                updatedAt = 1_700_000_005_000L,
            )
        )
        val compact = CompactWatchedEpisodes.fromEpisodeProgressMap(onePieceEps, 1_440_000L)
        assertEquals(1200, compact.completedAtByNum.size)
        assertEquals(1, compact.partialEpisodes.size)
        val restored = compact.toEpisodeProgressMap("1201", "v1201", 1_440_000L)
        assertEquals(1201, restored.size)
        assertTrue(restored["1"]?.completed == true)
        assertTrue(restored["1200"]?.completed == true)
        assertEquals(420_000L, restored["1201"]?.positionMs)

        // 2. Multi-chunk split and reassembly under tight chunk limit
        val entries = (1..60).map { idx ->
            CompactCloudHistoryEntry.fromEntry(
                WatchHistoryEntry(
                    anime = sampleAnime(id = idx.toString(), title = "Long Franchise Anime Season $idx"),
                    currentEpisodeNum = "12",
                    currentVideoId = "vid_$idx",
                    completed = true,
                    updatedAt = idx * 1000L,
                    episodesProgress = (1..12).associate { ep ->
                        ep.toString() to EpisodeProgress(
                            episodeNum = ep.toString(),
                            videoId = "",
                            durationMs = 1_440_000L,
                            completed = true,
                            updatedAt = idx * 1000L + ep,
                        )
                    },
                    personalNote = "Nota personale per la stagione numero $idx",
                )
            )
        }
        val payload = CloudSyncPayload(
            updatedAtMs = 99_000L,
            history = entries,
            favorites = listOf(sampleAnime("1", "Long Franchise Anime Season 1")),
        )
        val maxBytes = 8_000
        val encoded = CloudChunkCodec.encode(payload, maxChunkBytes = maxBytes)
        assertTrue("Large payload should split into multiple chunks", encoded.chunks.size >= 2)
        for (chunk in encoded.chunks) {
            assertTrue(
                "Chunk exceeded maxChunkBytes: ${chunk.toByteArray(Charsets.UTF_8).size}",
                chunk.toByteArray(Charsets.UTF_8).size <= maxBytes,
            )
        }
        val decoded = CloudChunkCodec.decode(encoded.inlinePayloadJson, encoded.chunks)
        assertEquals(60, decoded.history.size)
        assertEquals(1, decoded.favorites.size)
        assertEquals(
            entries.map { it.anime.uniqueKey }.toSet(),
            decoded.history.map { it.anime.uniqueKey }.toSet(),
        )
    }

    @Test
    fun notifPrefsPortableSettingsAndSkipNoopPush() = runTest {
        val repo = SyncMetadataRepository(tempFolder.root)
        repo.recordFavoriteToggled("10_sub", true, nowMs = 1_000L)
        repo.recordNotifToggled("10_sub", false, nowMs = 2_000L)
        repo.recordPortablePrefsUpdated(nowMs = 3_000L)
        repo.flush()

        val reloaded = SyncMetadataRepository(tempFolder.root).awaitLoaded()
        assertEquals(true, reloaded.favoriteStamps["10_sub"]?.isFavorite)
        assertEquals(false, reloaded.notifStamps["10_sub"]?.isFavorite)
        assertEquals(3_000L, reloaded.portablePrefsUpdatedAtMs)

        val remote = CloudSyncPayload(
            updatedAtMs = 5_000L,
            notifPrefs = TrackedNotificationPrefs(
                explicitlyEnabledKeys = setOf("10_sub"),
                discoveredSequelKeys = setOf("99_sub"),
            ),
            notifStamps = mapOf("10_sub" to FavoriteSyncStamp(isFavorite = true, updatedAt = 5_000L)),
            portableSettings = PortableCloudSettings(
                themeMode = ThemeMode.DARK,
                autoSkipIntro = true,
                updatedAtMs = 5_000L,
            ),
        )
        val merged = CloudSyncMerger.merge(
            localHistory = emptyList(),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(explicitlyMutedKeys = setOf("10_sub")),
            localSettings = AppSettings(themeMode = ThemeMode.LIGHT, wifiOnlyDownloads = true),
            localMeta = reloaded,
            remotePayload = remote,
            nowMs = 6_000L,
        )
        assertTrue("Newer remote notif opt-in should win", "10_sub" in merged.notifPrefs.explicitlyEnabledKeys)
        assertTrue("Discovered sequels must union", "99_sub" in merged.notifPrefs.discoveredSequelKeys)
        assertEquals(ThemeMode.DARK, merged.settings.themeMode)
        assertTrue("Device-local wifiOnlyDownloads must stay intact", merged.settings.wifiOnlyDownloads)

        // Second merge against the pushed payload should report no remote changes needed
        val second = CloudSyncMerger.merge(
            localHistory = merged.history,
            localFavorites = merged.favorites,
            localNotifPrefs = merged.notifPrefs,
            localSettings = merged.settings,
            localMeta = merged.metadata,
            remotePayload = merged.payloadToPush,
            nowMs = 7_000L,
        )
        assertFalse("Identical local and remote state must not trigger redundant Firestore write", second.shouldPushToCloud)
        assertNotNull(second.payloadToPush.portableSettings)
    }
}
