package com.carloj005.awanime

import com.carloj005.awanime.data.integrations.ResolvedSuiteTvTarget
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AppBackupData
import com.carloj005.awanime.data.model.AppSettings
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.TrackerItem
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.computeProfileExtendedStats
import com.carloj005.awanime.data.model.computeTrackerStats
import com.carloj005.awanime.data.storage.ProfileRepository
import com.carloj005.awanime.data.sync.CloudSyncMerger
import com.carloj005.awanime.data.sync.CloudSyncPayload
import com.carloj005.awanime.data.sync.CloudUserProfile
import com.carloj005.awanime.data.sync.LocalSyncMetadata
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileAndBugfixesV170Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleAnime(
        id: String,
        title: String = "Anime $id",
        isDub: Boolean = false,
        genres: List<String> = emptyList(),
        released: Int = 12,
        total: Int? = 12,
        status: String = "Terminato",
        type: String = "TV",
        runtimeMinutes: Int? = null,
    ) = AnimeItem(
        id = id,
        slug = "anime-$id",
        title = title,
        isDub = isDub,
        genres = genres,
        type = type,
        year = 2025,
        totalEpisodes = total,
        releasedEpisodes = released,
        status = status,
        runtimeMinutes = runtimeMinutes,
    )

    private fun completedEpisodes(count: Int, durationMs: Long = 24 * 60_000L): Map<String, EpisodeProgress> =
        (1..count).associate { ep ->
            ep.toString() to EpisodeProgress(
                episodeNum = ep.toString(),
                videoId = "v$ep",
                positionMs = durationMs,
                durationMs = durationMs,
                completed = true,
                updatedAt = ep * 1_000L,
            )
        }

    private fun buildZipBytes(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun `suite tv v144 archive parses unstarted shows, snoozed vs stopped, titleRatings and profile`() {
        val showsNdjson = listOf(
            """{"id":"show:tvdb:411001","tvdbId":411001,"realTmdbId":901,"title":"Unstarted Show","isFavorite":true,"isStopped":false,"isHidden":false,"isWatchlisted":false,"watched":[],"titleRatings":[{"rating":9}]}""",
            """{"id":"show:tvdb:411002","tvdbId":411002,"realTmdbId":902,"title":"Call of the Night","isFavorite":false,"isStopped":false,"snoozedAt":1784049731452,"isHidden":false,"isWatchlisted":false,"watched":[]}""",
            """{"id":"show:tvdb:411003","tvdbId":411003,"realTmdbId":903,"title":"Stopped Show","isFavorite":false,"isStopped":true,"isHidden":false,"isWatchlisted":false,"watched":[{"season":1,"number":1,"watchedAt":1780000000000}]}""",
            """{"id":"show:tvdb:411004","tvdbId":411004,"title":"Hidden Unstarted","isHidden":true,"watched":[]}""",
        ).joinToString("\n")
        val profileJson = """
            {
              "username": "carloj_dev",
              "displayName": "Carlo",
              "bio": "Otaku test bio",
              "avatarUrl": "https://example.com/avatar.png",
              "bannerUrl": "https://example.com/banner.png",
              "favoriteCharacter": {
                "name": "Frieren",
                "title": "Sousou no Frieren",
                "image": "https://example.com/frieren.png"
              }
            }
        """.trimIndent()

        val zipBytes = buildZipBytes(
            mapOf(
                "shows.ndjson" to showsNdjson,
                "profile.json" to profileJson,
            )
        )

        val archive = SuiteTvIntegration.parseImportedSuiteTvArchive(zipBytes)
        assertEquals(3, archive.shows.size)

        val unstarted = archive.shows.first { it.tvdbId == 411001 }
        assertTrue(unstarted.isWatchlisted)
        assertTrue(unstarted.isFavorite)
        assertEquals(9, unstarted.userRating)
        assertTrue(unstarted.watchedEpisodes.isEmpty())

        val snoozed = archive.shows.first { it.tvdbId == 411002 }
        assertTrue(snoozed.isSnoozed)
        assertFalse(snoozed.isStopped)
        assertFalse(snoozed.isWatchlisted)

        val stopped = archive.shows.first { it.tvdbId == 411003 }
        assertTrue(stopped.isStopped)
        assertFalse(stopped.isSnoozed)

        val profile = archive.profile
        assertNotNull(profile)
        assertEquals("carloj_dev", profile!!.username)
        assertEquals("Carlo", profile.displayName)
        assertEquals("Otaku test bio", profile.bio)
        assertEquals("Frieren", profile.favoriteCharacterName)
        assertEquals("Sousou no Frieren", profile.favoriteCharacterShowTitle)
    }

    @Test
    fun `suite tv export round-trips ON_HOLD snoozedAt, DROPPED isStopped, and profile json`() {
        val pausedAnime = sampleAnime(id = "100", title = "Call of the Night", released = 13, total = 13)
        val droppedAnime = sampleAnime(id = "101", title = "Dropped Anime", released = 12, total = 12)
        val history = listOf(
            WatchHistoryEntry(
                anime = pausedAnime,
                currentEpisodeNum = "3",
                currentVideoId = "v3",
                trackerStatus = TrackerStatus.ON_HOLD,
                statusUpdatedAt = 1_750_000_000_000L,
                episodesProgress = completedEpisodes(3),
            ),
            WatchHistoryEntry(
                anime = droppedAnime,
                currentEpisodeNum = "1",
                currentVideoId = "v1",
                trackerStatus = TrackerStatus.DROPPED,
                episodesProgress = completedEpisodes(1),
            ),
        )
        val targets = mapOf(
            pausedAnime.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 411002, tmdbId = 902, canonicalTitle = "Call of the Night"),
            droppedAnime.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 411003, tmdbId = 903, canonicalTitle = "Dropped Anime"),
        )
        val profile = UserProfile(
            hasCompletedOnboarding = true,
            displayName = "Carlo",
            username = "carlo05",
            bio = "Watching peaks",
            avatarUrl = "https://example.com/a.jpg",
            bannerUrl = "https://example.com/b.jpg",
            favoriteCharacter = FavoriteCharacterInfo(name = "Guts", showTitle = "Berserk", imageUrl = "https://example.com/guts.jpg"),
        )

        val zipResult = SuiteTvIntegration.buildNativeSuiteTvZip(
            history = history,
            favorites = listOf(pausedAnime),
            resolvedTargetsByKey = targets,
            userProfile = profile,
        )

        val reimported = SuiteTvIntegration.parseImportedSuiteTvArchive(zipResult.zipBytes)
        val rePaused = reimported.shows.first { it.tvdbId == 411002 }
        val reDropped = reimported.shows.first { it.tvdbId == 411003 }

        assertTrue(rePaused.isSnoozed)
        assertFalse(rePaused.isStopped)
        assertTrue(rePaused.isFavorite)
        assertTrue(reDropped.isStopped)
        assertFalse(reDropped.isSnoozed)
        assertEquals("Carlo", reimported.profile?.displayName)
        assertEquals("carlo05", reimported.profile?.username)
        assertEquals("Guts", reimported.profile?.favoriteCharacterName)
    }

    @Test
    fun `suite tv slug and macron normalization helpers clean japanese romanization`() {
        assertEquals(
            "Sousou no Frieren Ouji Yuuki",
            SuiteTvIntegration.normalizeMacronRomanization("Sōsō no Frieren Ōji Yūki"),
        )
        assertEquals(
            "dandadan 2nd season",
            SuiteTvIntegration.slugToSearchQuery("dandadan-2nd_season"),
        )
    }

    @Test
    fun `episode zero releases satisfy isCaughtUp and tracker stats deduplicate SUB and ITA copies`() {
        val opmSub = sampleAnime(
            id = "7042",
            title = "One Punch Man 3",
            genres = listOf("Azione", "Commedia"),
            released = 13, // 12 episodes + Episode 0 recap
            total = 12,
        )
        val opmIta = sampleAnime(
            id = "7042",
            title = "One Punch Man 3 (ITA)",
            isDub = true,
            genres = listOf("Azione", "Commedia"),
            released = 13,
            total = 12,
        )
        val entrySub = WatchHistoryEntry(
            anime = opmSub,
            currentEpisodeNum = "12",
            currentVideoId = "v12",
            completed = true,
            isAtLatestEpisode = false,
            userRating = 8,
            metaUpdatedAt = 2_000L,
            episodesProgress = completedEpisodes(12),
        )
        val entryIta = WatchHistoryEntry(
            anime = opmIta,
            currentEpisodeNum = "12",
            currentVideoId = "v12i",
            completed = true,
            userRating = 8,
            metaUpdatedAt = 1_000L,
            episodesProgress = completedEpisodes(12),
        )

        assertTrue("Episode 0 should not keep 12/12 finished series in Continue Watching", entrySub.isCaughtUp)

        val stats = computeTrackerStats(
            listOf(
                TrackerItem(entrySub, isFavorite = true),
                TrackerItem(entryIta, isFavorite = false),
            )
        )
        assertEquals(12, stats.totalEpisodesWatched)
        assertEquals(1, stats.completedSeriesCount)
        assertEquals(1, stats.ratedCount)
        assertEquals(8.0, stats.averageRating!!, 0.001)
    }

    @Test
    fun `computeProfileExtendedStats computes genre DNA, rating histogram, badges and showcase`() {
        val a1 = sampleAnime("1", "Frieren", genres = listOf("Fantasy", "Avventura"), released = 28, total = 28)
        val a2 = sampleAnime("2", "Steins Gate", genres = listOf("Sci-Fi", "Thriller"), released = 24, total = 24)
        val a3 = sampleAnime("1", "Frieren ITA Duplicate", isDub = true, genres = listOf("Fantasy", "Avventura"), released = 28, total = 28)

        val e1 = WatchHistoryEntry(
            anime = a1,
            currentEpisodeNum = "28",
            currentVideoId = "v28",
            completed = true,
            userRating = 10,
            rewatchCount = 1,
            episodesProgress = completedEpisodes(28),
        )
        val e2 = WatchHistoryEntry(
            anime = a2,
            currentEpisodeNum = "24",
            currentVideoId = "v24",
            completed = true,
            userRating = 9,
            episodesProgress = completedEpisodes(24),
        )
        val e3 = WatchHistoryEntry(
            anime = a3,
            currentEpisodeNum = "28",
            currentVideoId = "v28i",
            completed = true,
            episodesProgress = completedEpisodes(28),
        )

        val items = listOf(
            TrackerItem(e1, isFavorite = true),
            TrackerItem(e2, isFavorite = false),
            TrackerItem(e3, isFavorite = false),
        )

        val autoExt = computeProfileExtendedStats(items, UserProfile())
        assertTrue(autoExt.isAutoSuggestedShowcase)
        assertEquals(2, autoExt.showcaseItems.size)
        assertEquals("1", autoExt.showcaseItems.first().anime.id)

        // Genre DNA deduplicates SUB+ITA for anime id "1" -> Fantasy seriesCount is 1, not 2
        val fantasy = autoExt.topGenres.first { it.genre == "Fantasy" }
        assertEquals(1, fantasy.seriesCount)
        assertEquals(10, autoExt.ratingBuckets.size)
        assertEquals(1, autoExt.ratingBuckets.first { it.rating == 10 }.count)
        assertEquals(1, autoExt.ratingBuckets.first { it.rating == 9 }.count)

        val badgeIdsUnlocked = autoExt.badges.filter { it.unlocked }.map { it.id }.toSet()
        assertTrue("first_ep" in badgeIdsUnlocked)
        assertTrue("rewatch_1" in badgeIdsUnlocked)

        // Explicit pinned showcase respects order
        val explicitExt = computeProfileExtendedStats(
            items = items,
            profile = UserProfile(showcaseAnimeKeys = listOf(a2.uniqueKey)),
        )
        assertFalse(explicitExt.isAutoSuggestedShowcase)
        assertEquals(listOf(a2.uniqueKey), explicitExt.showcaseItems.map { it.uniqueKey })
    }

    @Test
    fun `cloud sync merger preserves local profile on first upgrade and applies newer remote profile`() {
        val localAvatarPath = "/data/user/0/com.carloj005.awanime/files/profile/custom_avatar.jpg"
        val localProfile = UserProfile(
            hasCompletedOnboarding = true,
            displayName = "Carlo Local",
            username = "carlo_it",
            bio = "Bio locale",
            avatarPreset = AvatarPreset.SHONEN_FLAME,
            avatarUrl = localAvatarPath,
            showcaseAnimeKeys = listOf("1_sub"),
            updatedAtMs = 5_000L,
        )

        // Portable cloud serialization must drop local device file paths
        val cloudPortable = CloudUserProfile.fromUserProfile(localProfile)
        assertNull(cloudPortable.avatarUrl)
        assertEquals("Carlo Local", cloudPortable.displayName)

        // Case 1: Initial Local -> Cloud upgrade with null remote payload
        val firstPush = CloudSyncMerger.merge(
            localHistory = emptyList(),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localProfile = localProfile,
            localMeta = LocalSyncMetadata(),
            remotePayload = null,
            nowMs = 6_000L,
        )
        assertTrue(firstPush.shouldPushToCloud)
        assertEquals("Carlo Local", firstPush.profile.displayName)
        assertEquals(localAvatarPath, firstPush.profile.avatarUrl)

        // Case 2: Remote profile is newer -> wins fields, retains local custom file avatar fallback
        val newerRemotePayload = CloudSyncPayload(
            updatedAtMs = 10_000L,
            userProfile = CloudUserProfile(
                displayName = "Carlo Cloud",
                username = "carlo_cloud",
                bio = "Bio cloud aggiornata",
                avatarPreset = AvatarPreset.PIRATE_KING,
                avatarUrl = null,
                showcaseAnimeKeys = listOf("2_sub"),
                updatedAtMs = 10_000L,
            ),
        )
        val mergedFromCloud = CloudSyncMerger.merge(
            localHistory = emptyList(),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localProfile = localProfile,
            localMeta = LocalSyncMetadata(),
            remotePayload = newerRemotePayload,
            nowMs = 11_000L,
        )
        assertEquals("Carlo Cloud", mergedFromCloud.profile.displayName)
        assertEquals(AvatarPreset.PIRATE_KING, mergedFromCloud.profile.avatarPreset)
        assertEquals(localAvatarPath, mergedFromCloud.profile.avatarUrl)
        assertEquals(listOf("2_sub"), mergedFromCloud.profile.showcaseAnimeKeys)
    }

    @Test
    fun `profile repository persists onboarding and merges Suite TV profile fields`() = runTest {
        val dir = tempFolder.newFolder("profile_repo")
        val repo = ProfileRepository(dir)
        val initial = repo.awaitLoaded()
        assertFalse(initial.hasCompletedOnboarding)

        repo.completeOnboarding(
            displayName = "Sora",
            avatarPreset = AvatarPreset.MOON_MAGE,
            nowMs = 1_000L,
        )
        assertTrue(repo.profile.value.hasCompletedOnboarding)
        assertEquals("Sora", repo.profile.value.displayName)

        repo.mergeImportedSuiteTvProfile(
            SuiteTvIntegration.parseImportedSuiteTvArchive(
                buildZipBytes(
                    mapOf(
                        "profile.json" to """{"username":"sora_tv","displayName":"Ignored Existing","bio":"Imported bio","avatarUrl":"https://example.com/p.png"}"""
                    )
                )
            ).profile!!,
            nowMs = 2_000L,
        )
        repo.flush()

        val reloaded = ProfileRepository(dir).awaitLoaded()
        assertEquals("Sora", reloaded.displayName)
        assertEquals("sora_tv", reloaded.username)
        assertEquals("Imported bio", reloaded.bio)
        assertEquals("https://example.com/p.png", reloaded.avatarUrl)

        val backup = AppBackupData(profile = reloaded)
        assertEquals(4, backup.schemaVersion)
        assertTrue(Json.encodeToString(AppBackupData.serializer(), backup).contains("sora_tv"))
    }
}
