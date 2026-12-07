package com.carloj005.awanime

import com.carloj005.awanime.data.integrations.BugReportHelper
import com.carloj005.awanime.data.integrations.ReportKind
import com.carloj005.awanime.data.integrations.ResolvedSuiteTvTarget
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.SearchSortOrder
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.network.AnimeUnityParser
import com.carloj005.awanime.data.network.MemoryCookieJar
import com.carloj005.awanime.data.network.SearchUtils
import com.carloj005.awanime.data.notifications.SequelTracker
import com.carloj005.awanime.data.storage.HistoryRepository
import com.carloj005.awanime.data.storage.TrackedNotificationsRepository
import com.carloj005.awanime.data.update.AppUpdater
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class V140FeaturesTest {

    @Test
    fun trackedNotificationsRepository_respectsPerAnimeOptInAndMuteOverrides() = runTest {
        val tempDir = Files.createTempDirectory("aw_tracked_notif_test").toFile()
        try {
            val repo = TrackedNotificationsRepository(tempDir)
            val favKeys = setOf("100_sub", "200_ita")
            val watchingKeys = setOf("300_sub")

            // Defaults: favorites & watching enabled, unknown anime disabled
            assertTrue(repo.isEnabledForAnime("100_sub", favKeys, watchingKeys))
            assertTrue(repo.isEnabledForAnime("200_ita", favKeys, watchingKeys))
            assertTrue(repo.isEnabledForAnime("300_sub", favKeys, watchingKeys))
            assertFalse(repo.isEnabledForAnime("999_sub", favKeys, watchingKeys))

            // Explicit mute overrides even favorites & watching
            repo.setAnimeNotificationEnabled("100_sub", enabled = false)
            repo.setAnimeNotificationEnabled("300_sub", enabled = false)
            assertFalse(repo.isEnabledForAnime("100_sub", favKeys, watchingKeys))
            assertFalse(repo.isEnabledForAnime("300_sub", favKeys, watchingKeys))

            // Explicit enable tracks an anime outside favorites/watching
            repo.setAnimeNotificationEnabled("999_sub", enabled = true)
            assertTrue(repo.isEnabledForAnime("999_sub", favKeys, watchingKeys))

            // Re-enabling a previously muted favorite clears its mute state
            repo.setAnimeNotificationEnabled("100_sub", enabled = true)
            assertTrue(repo.isEnabledForAnime("100_sub", favKeys, watchingKeys))

            // Discovered sequels persist and merge cleanly
            repo.markSequelDiscovered("5801_sub")
            repo.mergeImport(
                TrackedNotificationPrefs(
                    explicitlyEnabledKeys = setOf("777_sub"),
                    explicitlyMutedKeys = setOf("200_ita"),
                    discoveredSequelKeys = setOf("9001_sub"),
                )
            )
            repo.flush()

            val reloaded = TrackedNotificationsRepository(tempDir)
            val prefs = reloaded.awaitLoaded()
            assertTrue("5801_sub" in prefs.discoveredSequelKeys)
            assertTrue("9001_sub" in prefs.discoveredSequelKeys)
            assertTrue("777_sub" in prefs.explicitlyEnabledKeys)
            assertFalse(reloaded.isEnabledForAnime("200_ita", favKeys, watchingKeys))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sequelTracker_findNextSeasonPrefersMainlineSequelAndAdaptsLanguage() {
        val s1Sub = AnimeItem(
            id = "4290",
            title = "Solo Leveling",
            type = "TV",
            season = "Inverno",
            year = 2024,
            isDub = false,
            hasSubVariant = true,
            hasDubVariant = true,
        )
        val ova = AnimeItem(
            id = "5100",
            title = "Solo Leveling: ReAwakening",
            type = "Special",
            season = "Autunno",
            year = 2024,
            isDub = false,
        )
        val s2Sub = AnimeItem(
            id = "5801",
            title = "Solo Leveling 2: Arise from the Shadow",
            type = "TV",
            season = "Inverno",
            year = 2025,
            isDub = false,
            hasSubVariant = true,
            hasDubVariant = true,
        )

        // From S1 SUB -> skips Special and resolves S2 SUB
        val nextForSub = SequelTracker.findNextSeason(s1Sub, listOf(s2Sub, ova, s1Sub))
        assertNotNull(nextForSub)
        assertEquals("5801", nextForSub!!.id)
        assertFalse(nextForSub.isDub)

        // From S1 ITA -> resolves S2 adapted to ITA when dub variant exists
        val s1Dub = s1Sub.copy(title = "Solo Leveling (ITA)", isDub = true, audioLabel = "Italiano")
        val nextForDub = SequelTracker.findNextSeason(s1Dub, listOf(s1Sub, s2Sub))
        assertNotNull(nextForDub)
        assertEquals("5801", nextForDub!!.id)
        assertTrue(nextForDub.isDub)
        assertEquals("Solo Leveling 2: Arise from the Shadow (ITA)", nextForDub.title)

        // From final known season S2 -> returns null
        assertNull(SequelTracker.findNextSeason(s2Sub, listOf(s1Sub, s2Sub)))
    }

    @Test
    fun sequelTracker_detectNewSeasonsInFeedFindsFutureSeasonAndRespectsLanguageAndDedup() {
        val watchedS1 = AnimeItem(id = "4290", title = "Solo Leveling", year = 2024, isDub = false)
        val watchedS2 = AnimeItem(id = "5801", title = "Solo Leveling 2: Arise from the Shadow", year = 2025, isDub = false)
        val futureS3Sub = AnimeItem(id = "8800", title = "Solo Leveling Season 3", year = 2027, isDub = false)
        val futureS3Dub = AnimeItem(id = "8800", title = "Solo Leveling Season 3 (ITA)", year = 2027, isDub = true)
        val unrelated = AnimeItem(id = "9999", title = "Dandadan", year = 2027, isDub = false)

        val discovered = SequelTracker.detectNewSeasonsInFeed(
            userLibrary = listOf(watchedS1, watchedS2),
            feedCandidates = listOf(watchedS2, futureS3Sub, futureS3Dub, unrelated),
            knownUserKeys = setOf(watchedS1.uniqueKey, watchedS2.uniqueKey),
            alreadyDiscoveredKeys = emptySet(),
        )
        assertEquals(1, discovered.size)
        assertEquals("8800", discovered[0].newSeason.id)
        assertFalse(discovered[0].newSeason.isDub)
        assertEquals("5801", discovered[0].parentAnime.id)

        // Already discovered keys are not reported again
        val secondPass = SequelTracker.detectNewSeasonsInFeed(
            userLibrary = listOf(watchedS1, watchedS2),
            feedCandidates = listOf(futureS3Sub),
            knownUserKeys = setOf(watchedS1.uniqueKey, watchedS2.uniqueKey),
            alreadyDiscoveredKeys = setOf(futureS3Sub.uniqueKey),
        )
        assertTrue(secondPass.isEmpty())
    }

    @Test
    fun searchUtils_expandsAliasesAndSortsByUserOrder() {
        assertEquals("attack on titan", SearchUtils.expandQueryAlias("AOT"))
        assertEquals("jujutsu kaisen", SearchUtils.expandQueryAlias("jjk"))
        assertEquals("chainsaw man", SearchUtils.expandQueryAlias("csm"))
        assertEquals("solo leveling", SearchUtils.expandQueryAlias("SoloLeveling"))
        assertEquals("steel ball run", SearchUtils.expandQueryAlias("sbr"))
        assertEquals("Frieren", SearchUtils.expandQueryAlias("  Frieren  "))

        val lowOld = AnimeItem(id = "1", title = "Alpha", year = 2015, score = "7.10", views = 5_000)
        val highMid = AnimeItem(id = "2", title = "Beta", year = 2021, score = "9.25", views = 20_000)
        val popNew = AnimeItem(id = "3", title = "Gamma", year = 2025, score = "8.40", views = 900_000)
        val pool = listOf(lowOld, highMid, popNew)

        assertEquals(
            listOf("2", "3", "1"),
            SearchUtils.sortByUserOrder(pool, "", SearchSortOrder.SCORE).map { it.id },
        )
        assertEquals(
            listOf("3", "2", "1"),
            SearchUtils.sortByUserOrder(pool, "", SearchSortOrder.RECENT).map { it.id },
        )
        assertEquals(
            listOf("3", "2", "1"),
            SearchUtils.sortByUserOrder(pool, "", SearchSortOrder.POPULAR).map { it.id },
        )
    }

    @Test
    fun bugReportHelper_buildsEncodedGitHubIssueUrlAndDiagnostics() {
        val url = BugReportHelper.buildGitHubIssueUrl(
            kind = ReportKind.BUG,
            rawTitle = "Player freeze su PiP",
            description = "Succede aprendo l'episodio 3",
            activeDomain = "animeunity.cx",
            repo = "Carloj005/aw-android",
            versionName = "1.4.0",
            versionCode = 10,
            androidRelease = "15",
            sdkInt = 35,
            deviceLabel = "Google Pixel 9",
        )
        assertTrue(url.startsWith("https://github.com/Carloj005/aw-android/issues/new?"))
        assertTrue(url.contains("labels=bug"))
        assertTrue(url.contains("title=%5Bbug%5D+Player+freeze+su+PiP"))
        assertTrue(url.contains("AW+Anime+v1.4.0"))
        assertTrue(url.contains("animeunity.cx"))

        val body = BugReportHelper.formatDiagnosticBody(
            description = "Dettaglio errore",
            activeDomain = "animeunity.cx",
            versionName = "1.4.0",
            versionCode = 10,
            androidRelease = "15",
            sdkInt = 35,
            deviceLabel = "Pixel 9",
        )
        assertTrue(body.contains("Dettaglio errore"))
        assertTrue(body.contains("AW Anime v1.4.0 (build 10)"))
        assertTrue(body.contains("Android**: 15 (API 35)"))
        assertTrue(body.contains("Pixel 9"))
    }

    @Test
    fun appUpdater_parsesReleaseNotesStrippingFullChangelogLinksAndRawMarkdown() {
        val rawGitHubAutoNotes = """
            ## What's Changed
            **Full Changelog**: https://github.com/Carloj005/aw-android/compare/v1.3.2...v1.4.0
        """.trimIndent()
        val fallbackEntries = AppUpdater.parseChangelogEntries(rawGitHubAutoNotes, "v1.4.0")
        assertEquals(1, fallbackEntries.size)
        assertFalse(fallbackEntries[0].text.contains("Full Changelog", ignoreCase = true))
        assertTrue(fallbackEntries[0].text.contains("v1.4.0"))

        val richNotes = """
            ✨ Novità
            • Calendario personalizzato: mostra solo gli anime seguiti.
            🛠️ Correzioni
            - **Fix Suite TV**: apre direttamente `com.nicolasbordeaux.suitetv`.
            **Full Changelog**: https://github.com/Carloj005/aw-android/compare/v1.3.2...v1.4.0
        """.trimIndent()
        val entries = AppUpdater.parseChangelogEntries(richNotes, "v1.4.0")
        assertEquals(4, entries.size)
        assertTrue(entries[0].isSectionHeader)
        assertEquals("✨ Novità", entries[0].text)
        assertEquals("Calendario personalizzato", entries[1].title)
        assertEquals("mostra solo gli anime seguiti.", entries[1].text)
        assertTrue(entries[2].isSectionHeader)
        assertEquals("🛠️ Correzioni", entries[2].text)
        assertEquals("Fix Suite TV", entries[3].title)
        assertEquals("apre direttamente com.nicolasbordeaux.suitetv.", entries[3].text)
    }

    @Test
    fun sequelTracker_calendarLanguageFilterExcludesSubWhenUserOnlyWatchesIta() {
        val jojo7Ita = AnimeItem(
            id = "7808",
            title = "Le Bizzarre Avventure di JoJo: Steel Ball Run (ITA)",
            year = 2026,
            isDub = true,
        )
        val jojo7Sub = AnimeItem(
            id = "7808",
            title = "Le Bizzarre Avventure di JoJo: Steel Ball Run",
            year = 2026,
            isDub = false,
        )
        val jojo8Sub = AnimeItem(
            id = "9900",
            title = "Le Bizzarre Avventure di JoJo: JoJolion",
            year = 2028,
            isDub = false,
        )
        val jojo8Ita = AnimeItem(
            id = "9900",
            title = "Le Bizzarre Avventure di JoJo: JoJolion (ITA)",
            year = 2028,
            isDub = true,
        )

        val profiles = SequelTracker.buildUserFranchiseProfiles(listOf(jojo7Ita))
        val knownIds = setOf(jojo7Ita.id)

        // Same anime in SUB must NEVER appear in personalized Calendar
        assertFalse(SequelTracker.isCalendarFranchiseSequel(jojo7Sub, profiles, knownIds))
        // Future season in SUB must NOT appear when user only follows ITA
        assertFalse(SequelTracker.isCalendarFranchiseSequel(jojo8Sub, profiles, knownIds))
        // Future season in ITA MUST appear
        assertTrue(SequelTracker.isCalendarFranchiseSequel(jojo8Ita, profiles, knownIds))
    }

    @Test
    fun suiteTvIntegration_cleansArcSubtitlesBuildsDirectUrlsAndImportsJsonFormats() {
        assertEquals("Tougen Anki", SuiteTvIntegration.cleanTitleForSuiteTv("Tougen Anki: Nikko Kegon Falls Arc"))
        assertEquals(
            "Le Bizzarre Avventure di JoJo",
            SuiteTvIntegration.cleanTitleForSuiteTv("Le Bizzarre Avventure di JoJo: Steel Ball Run 2nd - 3rd Stage (ITA)"),
        )
        assertEquals("Solo Leveling", SuiteTvIntegration.cleanTitleForSuiteTv("Solo Leveling 2: Arise from the Shadow"))
        assertEquals("Mob Psycho 100", SuiteTvIntegration.cleanTitleForSuiteTv("Mob Psycho 100"))
        assertEquals("Re:Zero", SuiteTvIntegration.cleanTitleForSuiteTv("Re:Zero - Starting Life in Another World"))
        assertEquals("https://www.suitetv.app/it/series/449843", SuiteTvIntegration.buildDirectSeriesUrl(449843))

        // 1. Trakt v2 JSON import
        val traktJson = """
            [
              {
                "watched_at": "2026-11-20T18:00:00.000Z",
                "action": "watch",
                "type": "episode",
                "episode": { "season": 2, "number": 1 },
                "show": { "title": "Solo Leveling", "year": 2025, "ids": { "tvdb": 389597 } }
              },
              {
                "watched_at": "2026-11-21T18:00:00.000Z",
                "action": "watch",
                "type": "episode",
                "episode": { "season": 2, "number": 2 },
                "show": { "title": "Solo Leveling", "year": 2025, "ids": { "tvdb": 389597 } }
              }
            ]
        """.trimIndent()
        val traktParsed = SuiteTvIntegration.parseImportedSuiteTvJson(traktJson)
        assertEquals(1, traktParsed.size)
        assertEquals("Solo Leveling", traktParsed[0].title)
        assertEquals(2, traktParsed[0].seasonNumber)
        assertEquals(389597, traktParsed[0].tvdbId)
        assertEquals(setOf(1, 2), traktParsed[0].watchedEpisodes)

        // 2. Suite TV / TV Time Liberator JSON import (skips unwatched and specials)
        val tvTimeJson = """
            {
              "shows": [
                {
                  "title": "Tougen Anki",
                  "id": { "tvdb": 449843 },
                  "episodes": [
                    { "number": 1, "special": false, "is_watched": true, "watched_at": "2026-10-01 20:00:00" },
                    { "number": 2, "special": false, "is_watched": true, "watched_at": "2026-10-08 20:00:00" },
                    { "number": 3, "special": false, "is_watched": false },
                    { "number": 1, "special": true, "is_watched": true }
                  ]
                }
              ]
            }
        """.trimIndent()
        val tvTimeParsed = SuiteTvIntegration.parseImportedSuiteTvJson(tvTimeJson)
        assertEquals(1, tvTimeParsed.size)
        assertEquals("Tougen Anki", tvTimeParsed[0].title)
        assertEquals(449843, tvTimeParsed[0].tvdbId)
        assertEquals(setOf(1, 2), tvTimeParsed[0].watchedEpisodes)
    }

    @Test
    fun suiteTvIntegration_roundTripsNativeSuiteExportZipAndParsesOfficialNdjsonSchema() {
        assertEquals(
            "Le Bizzarre Avventure di JoJo",
            SuiteTvIntegration.cleanTitleForSuiteTv("Le Bizzarre Avventure di JoJo (2012)"),
        )

        val sl1 = AnimeItem(id = "4290", title = "Solo Leveling", year = 2024, type = "TV")
        val sl2 = AnimeItem(id = "5801", title = "Solo Leveling 2: Arise from the Shadow", year = 2025, type = "TV")
        val movie = AnimeItem(id = "9001", title = "Suzume", year = 2022, type = "Movie")

        val history = listOf(
            WatchHistoryEntry(
                anime = sl1,
                currentEpisodeNum = "2",
                currentVideoId = "v2",
                completed = true,
                updatedAt = 1_722_130_792_000L,
                episodesProgress = mapOf(
                    "1" to EpisodeProgress("1", "v1", 0L, 1_440_000L, completed = true, updatedAt = 1_722_130_792_000L),
                    "2" to EpisodeProgress("2", "v2", 0L, 1_440_000L, completed = true, updatedAt = 1_722_130_800_000L),
                ),
            ),
            WatchHistoryEntry(
                anime = sl2,
                currentEpisodeNum = "1",
                currentVideoId = "v21",
                completed = true,
                updatedAt = 1_736_000_000_000L,
                episodesProgress = mapOf(
                    "1" to EpisodeProgress("1", "v21", 0L, 1_440_000L, completed = true, updatedAt = 1_736_000_000_000L),
                ),
            ),
            WatchHistoryEntry(
                anime = movie,
                currentEpisodeNum = "1",
                currentVideoId = "vm1",
                completed = true,
                updatedAt = 1_740_000_000_000L,
                episodesProgress = mapOf(
                    "1" to EpisodeProgress("1", "vm1", 0L, 7_200_000L, completed = true, updatedAt = 1_740_000_000_000L),
                ),
            ),
        )

        val targets = mapOf(
            sl1.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 389597, tvdbSeason = 1, tmdbId = 127532, canonicalTitle = "Solo Leveling"),
            sl2.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 389597, tvdbSeason = 2, tmdbId = 127532, canonicalTitle = "Solo Leveling"),
            movie.uniqueKey to ResolvedSuiteTvTarget(tvdbId = 335579, tmdbId = 916224, canonicalTitle = "Suzume"),
        )

        val exported = SuiteTvIntegration.buildNativeSuiteTvZip(
            history = history,
            favorites = listOf(sl2),
            resolvedTargetsByKey = targets,
            appVersion = "1.4.2",
            appBuild = 12,
        )
        assertEquals(1, exported.showCount)
        assertEquals(3, exported.episodeCount)
        assertEquals(1, exported.movieCount)

        val reimported = SuiteTvIntegration.parseImportedSuiteTvBytes(exported.zipBytes)
        val importedSl1 = reimported.firstOrNull { !it.isMovie && it.tvdbId == 389597 && it.seasonNumber == 1 }
        val importedSl2 = reimported.firstOrNull { !it.isMovie && it.tvdbId == 389597 && it.seasonNumber == 2 }
        val importedMovie = reimported.firstOrNull { it.isMovie && it.tvdbId == 335579 }

        assertNotNull(importedSl1)
        assertEquals(setOf(1, 2), importedSl1!!.watchedEpisodes)
        assertTrue(importedSl1.isFavorite)
        assertEquals(1_722_130_800_000L, importedSl1.episodeTimestampsMs[2])

        assertNotNull(importedSl2)
        assertEquals(setOf(1), importedSl2!!.watchedEpisodes)

        assertNotNull(importedMovie)
        assertEquals(916224, importedMovie!!.tmdbId)
        assertEquals(setOf(1), importedMovie.watchedEpisodes)

        // Official Suite TV shows.ndjson line with Season 0 specials (must skip season 0, keep season 1 & 2)
        val rawNdjson = """
            {"id":"show:tvdb:389597","tvdbId":389597,"realTmdbId":null,"title":"Solo Leveling","isFavorite":false,"isWatchlisted":false,"isStopped":false,"isHidden":false,"watched":[{"season":0,"number":1,"watchedAt":1722130792000},{"season":1,"number":1,"watchedAt":1722130792000},{"season":2,"number":1,"watchedAt":1736000000000}]}
        """.trimIndent()
        val parsedNdjson = SuiteTvIntegration.parseImportedSuiteTvBytes(rawNdjson.toByteArray())
        assertEquals(2, parsedNdjson.size)
        assertEquals(listOf(1, 2), parsedNdjson.map { it.seasonNumber })
    }

    @Test
    fun animeUnityParser_fallsBackToImageVariantsWhenPrimaryImagesMissing() {
        val raw = """
            {
              "id": 266,
              "slug": "yu-gi-oh-duel-monsters",
              "title": "Yu-Gi-Oh! Duel Monsters",
              "type": "TV",
              "total_episodes": 224,
              "images": { "poster": null, "banner": "" },
              "image_variants": {
                "poster": {
                  "240": "https://img.animeunity.cx/anime/yugioh-240.jpg",
                  "384": "https://img.animeunity.cx/anime/yugioh-poster.jpg"
                },
                "banner": {
                  "640": "https://img.animeunity.cx/anime/yugioh-banner.jpg"
                }
              },
              "variants": [{ "language": "ita", "episodes_count": 224 }]
            }
        """.trimIndent()
        val obj = Json.parseToJsonElement(raw).jsonObject
        val parsed = AnimeUnityParser.parseAnimeVariants(obj)
        assertEquals(1, parsed.size)
        assertEquals("https://img.animeunity.cx/anime/yugioh-poster.jpg", parsed[0].posterUrl)
        assertEquals("https://img.animeunity.cx/anime/yugioh-banner.jpg", parsed[0].bannerUrl)
        assertEquals(224, parsed[0].releasedEpisodes)
    }

    @Test
    fun historyRepository_mergeImportHealsPartialContinuousImportAndBlankPoster() = runTest {
        val tempDir = Files.createTempDirectory("aw_hist_heal_test").toFile()
        try {
            val repo = HistoryRepository(tempDir)
            val partialAnime = AnimeItem(
                id = "266",
                title = "Yu-Gi-Oh! Duel Monsters (ITA)",
                isDub = true,
                posterUrl = "",
                totalEpisodes = 224,
                releasedEpisodes = 224,
            )
            val partialEps = (1..47).associate { ep ->
                ep.toString() to EpisodeProgress(
                    episodeNum = ep.toString(),
                    videoId = "",
                    completed = true,
                    updatedAt = 1_750_000_000_000L,
                )
            }
            val stalePartial = WatchHistoryEntry(
                anime = partialAnime,
                currentEpisodeNum = "47",
                currentVideoId = "",
                completed = true,
                isAtLatestEpisode = false,
                updatedAt = 1_760_000_000_000L, // Even if touched more recently than Suite TV export
                episodesProgress = partialEps,
            )
            repo.mergeImport(listOf(stalePartial))
            assertTrue(repo.getEntry("266_ita")!!.shouldShowInContinueWatching)

            val fullAnime = partialAnime.copy(posterUrl = "https://img.animeunity.cx/anime/yugioh.jpg")
            val fullEps = (1..224).associate { ep ->
                ep.toString() to EpisodeProgress(
                    episodeNum = ep.toString(),
                    videoId = "",
                    completed = true,
                    updatedAt = 1_720_000_000_000L,
                )
            }
            val healedFull = WatchHistoryEntry(
                anime = fullAnime,
                currentEpisodeNum = "224",
                currentVideoId = "",
                completed = true,
                isAtLatestEpisode = true,
                updatedAt = 1_720_000_000_000L,
                episodesProgress = fullEps,
            )
            repo.mergeImport(listOf(healedFull))

            val merged = repo.getEntry("266_ita")!!
            assertEquals("224", merged.currentEpisodeNum)
            assertEquals(224, merged.episodesProgress.size)
            assertTrue(merged.isAtLatestEpisode)
            assertTrue(merged.isCaughtUp)
            assertFalse(merged.shouldShowInContinueWatching)
            assertEquals("https://img.animeunity.cx/anime/yugioh.jpg", merged.anime.posterUrl)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun memoryCookieJar_clearWipesStoredCookies() {
        val jar = MemoryCookieJar()
        val url = "https://animeunity.cx/".toHttpUrl()
        val cookie = Cookie.Builder()
            .name("animeunity_session")
            .value("abc123")
            .domain("animeunity.cx")
            .path("/")
            .build()
        jar.saveFromResponse(url, listOf(cookie))
        assertEquals(1, jar.loadForRequest(url).size)

        jar.clear()
        assertTrue(jar.loadForRequest(url).isEmpty())
    }

    @Test
    fun watchHistoryEntry_caughtUpRespectsReleasedEpisodesAndHideFromContinueWatching() = runTest {
        val tempDir = Files.createTempDirectory("aw_hist_hide_test").toFile()
        try {
            // Ongoing anime with 10/11 released episodes (e.g. JoJo Steel Ball Run): finishing Ep 10 is caught up!
            val ongoingAnime = AnimeItem(
                id = "7808",
                title = "Le Bizzarre Avventure di JoJo: Steel Ball Run 2nd - 3rd Stage (ITA)",
                isDub = true,
                releasedEpisodes = 10,
                totalEpisodes = 11,
            )
            val atLatestReleased = WatchHistoryEntry(
                anime = ongoingAnime,
                currentEpisodeNum = "10",
                currentVideoId = "",
                completed = true,
                isAtLatestEpisode = false,
            )
            assertTrue(atLatestReleased.isCaughtUp)
            assertFalse(atLatestReleased.shouldShowInContinueWatching)

            // When Ep 11 releases, it automatically reappears in Continue Watching
            val ep11Released = atLatestReleased.copy(anime = ongoingAnime.copy(releasedEpisodes = 11))
            assertFalse(ep11Released.isCaughtUp)
            assertTrue(ep11Released.shouldShowInContinueWatching)

            // Stopped/dropped anime (e.g. Azur Lane Ep 1/12) hidden via 1-tap dismiss or Suite TV isStopped
            val repo = HistoryRepository(tempDir)
            val droppedAnime = AnimeItem(id = "3672", title = "Azur Lane", releasedEpisodes = 12, totalEpisodes = 12)
            repo.mergeImport(
                listOf(
                    WatchHistoryEntry(
                        anime = droppedAnime,
                        currentEpisodeNum = "1",
                        currentVideoId = "",
                        completed = true,
                        isAtLatestEpisode = false,
                        hiddenFromContinueWatching = false,
                        updatedAt = 1_654_383_643_000L,
                    )
                )
            )
            assertTrue(repo.getEntry("3672_sub")!!.shouldShowInContinueWatching)

            // Re-importing with hiddenFromContinueWatching = true (Suite TV isStopped) hides it
            repo.mergeImport(
                listOf(
                    WatchHistoryEntry(
                        anime = droppedAnime,
                        currentEpisodeNum = "1",
                        currentVideoId = "",
                        completed = true,
                        isAtLatestEpisode = false,
                        hiddenFromContinueWatching = true,
                        updatedAt = 1_654_383_643_000L,
                    )
                )
            )
            assertFalse(repo.getEntry("3672_sub")!!.shouldShowInContinueWatching)

            // Watching Ep 2 later restores it to Continue Watching, and hideFromContinueWatching hides it again
            repo.updateProgress(droppedAnime, "2", "v2", positionMs = 300_000L, durationMs = 1_440_000L)
            assertTrue(repo.getEntry("3672_sub")!!.shouldShowInContinueWatching)
            repo.hideFromContinueWatching("3672_sub")
            assertFalse(repo.getEntry("3672_sub")!!.shouldShowInContinueWatching)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun historyRepository_syncHealsPoisonedOngoingTotalAndHandlesEpisodeZero() = runTest {
        assertEquals("high school dxd", SearchUtils.normalizeSearchText("High School D×D"))
        assertEquals("High School DxD", SuiteTvIntegration.cleanTitleForSuiteTv("High School D×D"))

        val tempDir = Files.createTempDirectory("aw_hist_ep0_heal_test").toFile()
        try {
            val repo = HistoryRepository(tempDir)

            // 1. Poisoned Steel Ball Run (v1.4.3 stored releasedEpisodes=11 == totalEpisodes=11 while only 10 aired)
            val poisonedSbr = WatchHistoryEntry(
                anime = AnimeItem(
                    id = "7808",
                    title = "Le Bizzarre Avventure di JoJo: Steel Ball Run 2nd - 3rd Stage (ITA)",
                    isDub = true,
                    releasedEpisodes = 11,
                    totalEpisodes = 11,
                ),
                currentEpisodeNum = "10",
                currentVideoId = "",
                completed = true,
                isAtLatestEpisode = false,
            )
            repo.mergeImport(listOf(poisonedSbr))
            assertTrue(repo.getEntry("7808_ita")!!.shouldShowInContinueWatching)

            // Home/Calendar sees live released=10, latest="10" -> heals releasedEpisodes 11 -> 10 and marks caught up
            repo.syncKnownEpisodeAvailability("7808_ita", availableEpisodes = 10, lastEpisodeNum = "10")
            val healedSbr = repo.getEntry("7808_ita")!!
            assertEquals(10, healedSbr.anime.releasedEpisodes)
            assertTrue(healedSbr.isAtLatestEpisode)
            assertFalse(healedSbr.shouldShowInContinueWatching)

            // 2. High School DxD Hero (nums = 0..12, eps.size = 13, lastEpisodeNum = "12")
            val dxdEps = (1..12).associate { ep ->
                ep.toString() to EpisodeProgress(ep.toString(), "", completed = true, updatedAt = 1_700_000_000_000L)
            }
            val dxdEntry = WatchHistoryEntry(
                anime = AnimeItem(
                    id = "208",
                    title = "High School DxD Hero",
                    releasedEpisodes = 12,
                    totalEpisodes = 13,
                ),
                currentEpisodeNum = "12",
                currentVideoId = "",
                completed = true,
                isAtLatestEpisode = true,
                episodesProgress = dxdEps,
            )
            repo.mergeImport(listOf(dxdEntry))

            // Opening DetailScreen (eps.size=13 with Ep. 0) must NOT regress to uncaught-up and must mark Ep. 0 watched
            repo.syncKnownEpisodeAvailability(
                uniqueKey = "208_sub",
                availableEpisodes = 13,
                lastEpisodeNum = "12",
                authoritative = true,
                hasEpisodeZero = true,
            )
            val syncedDxd = repo.getEntry("208_sub")!!
            assertTrue(syncedDxd.isAtLatestEpisode)
            assertFalse(syncedDxd.shouldShowInContinueWatching)
            assertEquals(true, syncedDxd.episodesProgress["0"]?.completed)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun historyRepository_syncAvailabilityFromFeedsSurfacesNewWeeklyEpisodesAtFrontAndSyncsDubVariant() = runTest {
        val tempDir = Files.createTempDirectory("aw_weekly_home_sync_test").toFile()
        try {
            val repo = HistoryRepository(tempDir)
            val weekAgo = 1_764_000_000_000L
            val yesterday = weekAgo + 6L * 86_400_000L
            val todayNow = weekAgo + 7L * 86_400_000L

            val tougenSub = AnimeItem(
                id = "7783",
                title = "Tougen Anki: Nikko Kegon Falls Arc",
                isDub = false,
                status = "In corso",
                releasedEpisodes = 9,
                totalEpisodes = 12,
            )
            val tougenIta = tougenSub.copy(
                title = "Tougen Anki: Nikko Kegon Falls Arc (ITA)",
                isDub = true,
                releasedEpisodes = 2,
            )
            val otherInProgress = AnimeItem(
                id = "5001",
                title = "Frieren",
                releasedEpisodes = 28,
                totalEpisodes = 28,
            )
            val dismissedOngoing = AnimeItem(
                id = "7789",
                title = "Psyren",
                status = "In corso",
                releasedEpisodes = 6,
            )

            repo.mergeImport(
                listOf(
                    WatchHistoryEntry(
                        anime = tougenSub,
                        currentEpisodeNum = "9",
                        currentVideoId = "v9",
                        completed = true,
                        isAtLatestEpisode = true,
                        updatedAt = weekAgo,
                    ),
                    WatchHistoryEntry(
                        anime = tougenIta,
                        currentEpisodeNum = "2",
                        currentVideoId = "vi2",
                        completed = true,
                        isAtLatestEpisode = true,
                        updatedAt = weekAgo,
                    ),
                    WatchHistoryEntry(
                        anime = otherInProgress,
                        currentEpisodeNum = "4",
                        currentVideoId = "vf4",
                        progressMs = 300_000L,
                        durationMs = 1_440_000L,
                        completed = false,
                        updatedAt = yesterday,
                    ),
                    WatchHistoryEntry(
                        anime = dismissedOngoing,
                        currentEpisodeNum = "6",
                        currentVideoId = "vp6",
                        completed = true,
                        isAtLatestEpisode = true,
                        hiddenFromContinueWatching = true,
                        updatedAt = weekAgo,
                    ),
                )
            )
            assertFalse(repo.getEntry("7783_sub")!!.shouldShowInContinueWatching)
            assertFalse(repo.getEntry("7783_ita")!!.shouldShowInContinueWatching)

            // Real AnimeUnity /api/calendar shape: single SUB entry carries BOTH jpn (10) and ita (3) variants
            val calendarJson = Json.parseToJsonElement(
                """
                {
                  "Venerdì - 11/12": [
                    {
                      "anime": {
                        "id": 7783,
                        "slug": "tougen-anki-nikko-kegon-falls-arc",
                        "title": "Tougen Anki: Nikko Kegon Falls Arc",
                        "type": "tv",
                        "total_episodes": 12,
                        "variants": [
                          { "language": "ita", "status": "ongoing", "episodes_count": 3 },
                          { "language": "jpn", "status": "ongoing", "episodes_count": 10 }
                        ]
                      },
                      "isDub": false,
                      "airedEpisodes": [],
                      "airingDay": "friday",
                      "nextEpisodeNumber": "11",
                      "isAired": false
                    }
                  ]
                }
                """.trimIndent()
            ).jsonObject
            val calendarDays = AnimeUnityParser.parseCalendarPayload(calendarJson)
            val parsedCalAnime = calendarDays[0].entries[0].anime
            assertEquals(10, parsedCalAnime.subReleasedEpisodes)
            assertEquals(3, parsedCalAnime.dubReleasedEpisodes)

            // Feed also contains an older episode (Ep. 9) after Ep. 10 -> must NEVER hide 7783_sub!
            val feedWithOlderEp = listOf(
                tougenSub.copy(releasedEpisodes = 10, latestEpisodeNum = "10", subReleasedEpisodes = 10),
                tougenSub.copy(releasedEpisodes = 10, latestEpisodeNum = "9", subReleasedEpisodes = 10),
                dismissedOngoing.copy(releasedEpisodes = 7, latestEpisodeNum = "7", subReleasedEpisodes = 7),
            )

            repo.syncAvailabilityFromFeeds(
                animeItems = feedWithOlderEp,
                calendarDays = calendarDays,
                nowMs = todayNow,
            )

            val subAfter = repo.getEntry("7783_sub")!!
            assertTrue(subAfter.shouldShowInContinueWatching)
            assertFalse(subAfter.isAtLatestEpisode)
            assertTrue(subAfter.hasFreshNewEpisode)
            assertEquals(10, subAfter.anime.releasedEpisodes)
            assertEquals("10", subAfter.nextAvailableEpisodeLabel)
            assertEquals(weekAgo, subAfter.updatedAt) // Never corrupts watch timestamp
            assertEquals(todayNow, subAfter.continueWatchingSortKey)

            val itaAfter = repo.getEntry("7783_ita")!!
            assertTrue(itaAfter.shouldShowInContinueWatching)
            assertTrue(itaAfter.hasFreshNewEpisode)
            assertEquals(3, itaAfter.anime.releasedEpisodes)
            assertEquals("3", itaAfter.nextAvailableEpisodeLabel)

            // Newly released weekly episodes sort ahead of yesterday's mid-series anime in Home
            val homeOrder = repo.history.value
                .filter { it.shouldShowInContinueWatching }
                .sortedByDescending { it.continueWatchingSortKey }
                .map { it.uniqueKey }
            assertEquals(listOf("7783_sub", "7783_ita", "5001_sub"), homeOrder)

            // Dismissed/hidden series remains hidden even when a new episode drops
            assertFalse(repo.getEntry("7789_sub")!!.shouldShowInContinueWatching)

            // Direct non-authoritative call with older Ep. 9 after Ep. 10 must also not revert to caught-up
            repo.syncKnownEpisodeAvailability("7783_sub", availableEpisodes = 10, lastEpisodeNum = "9", nowMs = todayNow)
            assertTrue(repo.getEntry("7783_sub")!!.shouldShowInContinueWatching)

            // Extended season where releasedEpisodes exceeds stale totalEpisodes is not trapped caught-up
            val extended = WatchHistoryEntry(
                anime = AnimeItem(id = "999", title = "Extended Show", releasedEpisodes = 13, totalEpisodes = 12),
                currentEpisodeNum = "12",
                currentVideoId = "v12",
                completed = true,
                isAtLatestEpisode = false,
            )
            assertFalse(extended.isCaughtUp)
            assertTrue(extended.shouldShowInContinueWatching)

            // Completing Ep. 10 clears newEpisodeDetectedAt and hides Tougen Anki until next Friday
            repo.updateProgress(
                anime = subAfter.anime,
                episodeNum = "10",
                videoId = "v10",
                positionMs = 1_420_000L,
                durationMs = 1_440_000L,
                isAtLatestEpisode = true,
            )
            val caughtUpAgain = repo.getEntry("7783_sub")!!
            assertEquals(0L, caughtUpAgain.newEpisodeDetectedAt)
            assertFalse(caughtUpAgain.hasFreshNewEpisode)
            assertFalse(caughtUpAgain.shouldShowInContinueWatching)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun searchUtils_filterLibraryItemsSupportsAliasesTyposGenresAndAudioTags() {
        val library = listOf(
            AnimeItem(id = "1", title = "Tougen Anki: Nikko Kegon Falls Arc", slug = "tougen-anki-nikko", genres = listOf("Azione", "Fantasy")),
            AnimeItem(id = "2", title = "Attack on Titan", titleJa = "Shingeki no Kyojin", genres = listOf("Azione", "Drammatico")),
            AnimeItem(id = "3", title = "Le Bizzarre Avventure di JoJo: Steel Ball Run", isDub = false),
            AnimeItem(id = "4", title = "Le Bizzarre Avventure di JoJo: Steel Ball Run (ITA)", isDub = true),
            AnimeItem(id = "5", title = "High School D×D Hero", isDub = false),
            AnimeItem(id = "6", title = "Bleach", isDub = false),
        )

        // Blank query returns exact original order
        assertEquals(library.map { it.uniqueKey }, SearchUtils.filterLibraryItems(library, "   ") { it }.map { it.uniqueKey })

        // Acronym alias expansion ("aot" -> "attack on titan", "sbr" -> "steel ball run")
        assertEquals(listOf("2_sub"), SearchUtils.filterLibraryItems(library, "aot") { it }.map { it.uniqueKey })
        assertEquals(listOf("3_sub", "4_ita"), SearchUtils.filterLibraryItems(library, "sbr") { it }.map { it.uniqueKey })

        // Unicode multiplication sign normalization
        assertEquals(listOf("5_sub"), SearchUtils.filterLibraryItems(library, "dxd") { it }.map { it.uniqueKey })

        // Multi-token + audio language filter ("jojo ita" only returns ITA variant)
        assertEquals(listOf("4_ita"), SearchUtils.filterLibraryItems(library, "jojo ita") { it }.map { it.uniqueKey })

        // Single-letter query "s" must NOT falsely match "Bleach" just because it is SUB
        val singleS = SearchUtils.filterLibraryItems(library, "s") { it }.map { it.uniqueKey }
        assertFalse("6_sub" in singleS)
        assertTrue("3_sub" in singleS)

        // Genre match
        assertEquals(listOf("1_sub"), SearchUtils.filterLibraryItems(library, "fantasy") { it }.map { it.uniqueKey })

        // Fuzzy typo tolerance
        assertEquals(listOf("1_sub"), SearchUtils.filterLibraryItems(library, "tougn anki") { it }.map { it.uniqueKey })
    }
}
