package com.carloj005.awanime

import com.carloj005.awanime.data.integrations.ArmSeasonMapping
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AppSettings
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.network.DohFallbackDns
import com.carloj005.awanime.data.network.HttpClients
import okhttp3.HttpUrl.Companion.toHttpUrl
import com.carloj005.awanime.data.storage.HistoryRepository
import com.carloj005.awanime.data.storage.JsonFileStore
import com.carloj005.awanime.data.storage.ProfileRepository
import com.carloj005.awanime.data.sync.CloudSyncMerger
import com.carloj005.awanime.data.sync.CloudSyncPayload
import com.carloj005.awanime.data.sync.CloudUserProfile
import com.carloj005.awanime.data.sync.LocalSyncMetadata
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class V180AuditAndDiscrepanciesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleAnime(
        id: String,
        title: String = "Anime $id",
        isDub: Boolean = false,
        released: Int = 12,
        total: Int? = 12,
        status: String = "Terminato",
        anilistId: Int = 0,
        malId: Int = 0,
    ) = AnimeItem(
        id = id,
        slug = "anime-$id",
        title = title,
        isDub = isDub,
        type = "TV",
        year = 2024,
        totalEpisodes = total,
        releasedEpisodes = released,
        status = status,
        anilistId = anilistId,
        malId = malId,
    )

    private fun syntheticCompletedEpisodes(count: Int): Map<String, EpisodeProgress> =
        (1..count).associate { ep ->
            ep.toString() to EpisodeProgress(
                episodeNum = ep.toString(),
                videoId = "",
                positionMs = 0L,
                durationMs = 0L,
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
    fun `suite tv promotes sequential season 0 episodes when no season 1 exists and ignores small OVAs alongside S1`() {
        val callOfTheNightWatched = (1..22).joinToString(",") { ep ->
            """{"season":0,"number":$ep,"watchedAt":${1780000000000L + ep * 1000L}}"""
        }
        val regularShowWatched = listOf(
            """{"season":0,"number":1,"watchedAt":1780000000001}""",
            """{"season":0,"number":2,"watchedAt":1780000000002}""",
            """{"season":1,"number":1,"watchedAt":1780000000003}""",
            """{"season":1,"number":2,"watchedAt":1780000000004}""",
        ).joinToString(",")

        val showsNdjson = listOf(
            """{"id":"show:tvdb:412374","tvdbId":412374,"title":"Call of the Night","snoozedAt":1784049731452,"watched":[$callOfTheNightWatched]}""",
            """{"id":"show:tvdb:999001","tvdbId":999001,"title":"Regular Anime","watched":[$regularShowWatched]}""",
        ).joinToString("\n")

        val archive = SuiteTvIntegration.parseImportedSuiteTvArchive(
            buildZipBytes(mapOf("shows.ndjson" to showsNdjson))
        )

        val cotn = archive.shows.first { it.tvdbId == 412374 }
        assertTrue(cotn.isSnoozed)
        assertEquals(1, cotn.seasonNumber)
        assertEquals(22, cotn.watchedEpisodes.size)
        assertEquals(22, cotn.watchedEpisodes.max())

        val regular = archive.shows.first { it.tvdbId == 999001 }
        assertEquals(1, regular.seasonNumber)
        assertEquals(setOf(1, 2), regular.watchedEpisodes)
    }

    @Test
    fun `suite tv movie title cleaning preserves subtitles and ARM filter blocks TV media collisions`() {
        assertEquals(
            "Lupin III - The First",
            SuiteTvIntegration.cleanMovieTitleForSuiteTv("Lupin III - The First (2019)"),
        )
        assertEquals(
            "Berserk - L'epoca d'oro - Capitolo I",
            SuiteTvIntegration.cleanMovieTitleForSuiteTv("Berserk - L'epoca d'oro - Capitolo I - Il film"),
        )

        val mappings = listOf(
            ArmSeasonMapping(
                anilistId = 12549,
                malId = 12549,
                tvdbSeason = 1,
                tmdbId = 46033,
                tmdbSeason = 1,
                media = "TV",
            ),
            ArmSeasonMapping(
                anilistId = 18429,
                malId = 18429,
                tvdbSeason = null,
                tmdbId = 46033,
                tmdbSeason = null,
                media = "MOVIE",
            ),
        )
        val filtered = SuiteTvIntegration.filterMovieArmMappings(mappings)
        assertEquals(1, filtered.size)
        assertEquals(18429, filtered.single().anilistId)
    }

    @Test
    fun `history repository heals duplicate SUB and ITA pairs, clamps recap excess and upgrades unstarted imports`() = runTest {
        val dir = tempFolder.newFolder("history_heal")
        val repo = HistoryRepository(dir)
        repo.awaitLoaded()

        val opmSub = sampleAnime(id = "7042", title = "One Punch Man 3", isDub = false, released = 12, total = 12, anilistId = 153800)
        val opmIta = sampleAnime(id = "7042", title = "One Punch Man 3 (ITA)", isDub = true, released = 12, total = 12, anilistId = 153800)
        val soloSub = sampleAnime(id = "4290", title = "Solo Leveling", isDub = false, released = 13, total = 12, anilistId = 151807)
        val unstartedAnime = sampleAnime(id = "8888", title = "Unstarted To Watched", isDub = false, released = 13, total = 13)

        repo.mergeImport(
            listOf(
                WatchHistoryEntry(
                    anime = opmSub,
                    currentEpisodeNum = "12",
                    currentVideoId = "",
                    completed = true,
                    updatedAt = 2_000L,
                    episodesProgress = syntheticCompletedEpisodes(12),
                    userRating = 8,
                    metaUpdatedAt = 2_000L,
                ),
                WatchHistoryEntry(
                    anime = opmIta,
                    currentEpisodeNum = "12",
                    currentVideoId = "",
                    completed = true,
                    updatedAt = 1_500L,
                    episodesProgress = syntheticCompletedEpisodes(12),
                ),
                WatchHistoryEntry(
                    anime = soloSub,
                    currentEpisodeNum = "13",
                    currentVideoId = "",
                    completed = true,
                    updatedAt = 3_000L,
                    episodesProgress = syntheticCompletedEpisodes(13),
                ),
                WatchHistoryEntry(
                    anime = unstartedAnime,
                    currentEpisodeNum = "",
                    currentVideoId = "",
                    completed = false,
                    updatedAt = 1_000L,
                    trackerStatus = TrackerStatus.PLAN_TO_WATCH,
                    statusUpdatedAt = 5_000L,
                ),
            )
        )

        val droppedKeys = repo.healLibraryDiscrepancies(preferredLanguageById = mapOf("7042" to false))
        assertEquals(setOf("7042_ita"), droppedKeys)

        val opmEntries = repo.history.value.filter { it.anime.id == "7042" }
        assertEquals(1, opmEntries.size)
        assertEquals("7042_sub", opmEntries.single().uniqueKey)
        assertEquals(8, opmEntries.single().userRating)

        val soloEntry = repo.history.value.first { it.anime.id == "4290" }
        assertEquals(12, soloEntry.episodesProgress.size)
        assertFalse("13" in soloEntry.episodesProgress)
        assertEquals("12", soloEntry.currentEpisodeNum)
        assertTrue(soloEntry.isAtLatestEpisode)

        // Importing watched episodes into an existing 0-ep PLAN_TO_WATCH upgrades status cleanly
        repo.mergeImport(
            listOf(
                WatchHistoryEntry(
                    anime = unstartedAnime,
                    currentEpisodeNum = "13",
                    currentVideoId = "",
                    completed = true,
                    isAtLatestEpisode = true,
                    updatedAt = 6_000L,
                    episodesProgress = syntheticCompletedEpisodes(13),
                    trackerStatus = TrackerStatus.COMPLETED,
                    statusUpdatedAt = 2_000L,
                )
            )
        )
        val upgraded = repo.history.value.first { it.anime.id == "8888" }
        assertEquals(TrackerStatus.COMPLETED, upgraded.effectiveTrackerStatus)
        assertEquals(13, upgraded.completedEpisodesCount)
    }

    @Test
    fun `cloud sync propagates intentional profile clears and fresh install seeding keeps updatedAtMs at zero`() = runTest {
        val dir = tempFolder.newFolder("profile_seed")
        val profileRepo = ProfileRepository(dir)
        profileRepo.awaitLoaded()

        profileRepo.seedFromCloudUserIfBlank(
            cloudDisplayName = "Google Name",
            cloudPhotoUrl = "https://example.com/google.jpg",
            nowMs = 50_000L,
        )
        val seeded = profileRepo.profile.value
        assertTrue(seeded.hasCompletedOnboarding)
        assertEquals("Google Name", seeded.displayName)
        assertEquals(0L, seeded.updatedAtMs)

        // Remote cloud profile with older wall-clock timestamp still wins over fresh-install seeded profile
        val remoteExisting = CloudSyncPayload(
            updatedAtMs = 10_000L,
            userProfile = CloudUserProfile(
                displayName = "Custom Cloud Name",
                bio = "Original Bio",
                avatarPreset = AvatarPreset.MOON_MAGE,
                bannerUrl = "https://example.com/banner.jpg",
                showcaseAnimeKeys = listOf("1_sub"),
                favoriteCharacter = FavoriteCharacterInfo(name = "Lelouch", showTitle = "Code Geass"),
                updatedAtMs = 10_000L,
            ),
        )
        val firstLoginMerge = CloudSyncMerger.merge(
            localHistory = emptyList(),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localProfile = seeded,
            localMeta = LocalSyncMetadata(),
            remotePayload = remoteExisting,
            nowMs = 60_000L,
        )
        assertEquals("Custom Cloud Name", firstLoginMerge.profile.displayName)
        assertEquals("Original Bio", firstLoginMerge.profile.bio)

        // Later remote update intentionally clears bio, bannerUrl, favoriteCharacter, showcaseAnimeKeys
        val remoteCleared = CloudSyncPayload(
            updatedAtMs = 70_000L,
            userProfile = CloudUserProfile(
                displayName = "Custom Cloud Name",
                bio = "",
                avatarPreset = AvatarPreset.MOON_MAGE,
                bannerUrl = null,
                showcaseAnimeKeys = emptyList(),
                favoriteCharacter = null,
                updatedAtMs = 70_000L,
            ),
        )
        val clearedMerge = CloudSyncMerger.merge(
            localHistory = emptyList(),
            localFavorites = emptyList(),
            localNotifPrefs = TrackedNotificationPrefs(),
            localSettings = AppSettings(),
            localProfile = firstLoginMerge.profile,
            localMeta = firstLoginMerge.metadata,
            remotePayload = remoteCleared,
            nowMs = 75_000L,
        )
        assertEquals("", clearedMerge.profile.bio)
        assertNull(clearedMerge.profile.bannerUrl)
        assertNull(clearedMerge.profile.favoriteCharacter)
        assertTrue(clearedMerge.profile.showcaseAnimeKeys.isEmpty())
    }

    @Test
    fun `json file store flush always persists latest state and DohFallbackDns blocks 6to4 private IPv4`() = runTest {
        val file = File(tempFolder.newFolder("jfs"), "state.json")
        val store = JsonFileStore(
            file = file,
            serializer = String.serializer(),
            defaultValue = "",
        )
        store.awaitLoaded()
        repeat(50) { idx ->
            store.update { "rev_$idx" }
        }
        store.flush()

        val reloaded = JsonFileStore(
            file = file,
            serializer = String.serializer(),
            defaultValue = "",
        ).awaitLoaded()
        assertEquals("rev_49", reloaded)

        // 2002:7f00:0001::1 embeds 127.0.0.1 (private loopback) -> must be rejected
        val private6to4 = InetAddress.getByName("2002:7f00:0001::1") as Inet6Address
        assertFalse(DohFallbackDns.isGlobalPublicIpv6(private6to4))

        // 2002:0808:0808::1 embeds 8.8.8.8 (public) -> allowed
        val public6to4 = InetAddress.getByName("2002:0808:0808::1") as Inet6Address
        assertTrue(DohFallbackDns.isGlobalPublicIpv6(public6to4))
    }

    @Test
    fun `http clients rewrites stale animeunity image CDN hosts to active TLD and keeps third-party hosts untouched`() {
        val staleBanner = "https://img.animeunity.cx/anime/151807-37yfQA3ym8PA.jpg?v=2".toHttpUrl()
        val rewrittenBanner = HttpClients.rewriteAnimeUnityImageHost(staleBanner, "animeunity.cv")
        assertEquals("https://img.animeunity.cv/anime/151807-37yfQA3ym8PA.jpg?v=2", rewrittenBanner.toString())

        val staleCdn = "https://cdn.animeunity.so/anime/cover.webp".toHttpUrl()
        val rewrittenCdn = HttpClients.rewriteAnimeUnityImageHost(staleCdn, "www.animeunity.cv")
        assertEquals("https://cdn.animeunity.cv/anime/cover.webp", rewrittenCdn.toString())

        val googlePhoto = "https://lh3.googleusercontent.com/a/avatar123".toHttpUrl()
        assertEquals(googlePhoto, HttpClients.rewriteAnimeUnityImageHost(googlePhoto, "animeunity.cv"))

        // Reject untrusted activeDomain overrides
        assertEquals(staleBanner, HttpClients.rewriteAnimeUnityImageHost(staleBanner, "evil.example.com"))

        val clients = HttpClients()
        assertEquals("animeunity.cv", clients.activeAnimeUnityDomain)
        clients.updateActiveAnimeUnityOrigin("https://www.animeunity.to")
        assertEquals("animeunity.to", clients.activeAnimeUnityDomain)
        clients.updateActiveAnimeUnityOrigin("http://animeunity.cx")
        assertEquals("animeunity.to", clients.activeAnimeUnityDomain)
        clients.updateActiveAnimeUnityOrigin("https://animeunity.cv.evil.com")
        assertEquals("animeunity.to", clients.activeAnimeUnityDomain)
    }
}
