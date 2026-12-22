package com.carloj005.awanime

import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.network.AniListDate
import com.carloj005.awanime.data.network.AniListNextAiring
import com.carloj005.awanime.data.network.AniListScheduleClient
import com.carloj005.awanime.data.network.AniListScheduleInfo
import com.carloj005.awanime.data.network.AniListUpcomingSequel
import com.carloj005.awanime.data.storage.HistoryRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class AniListScheduleV197Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parseBatchMediaResponse extracts nextAiring and best future anime sequel ignoring manga and finished`() {
        val sampleJson = """
            {
              "data": {
                "Page": {
                  "media": [
                    {
                      "id": 204650,
                      "idMal": 63181,
                      "status": "FINISHED",
                      "episodes": 12,
                      "nextAiringEpisode": null,
                      "relations": {
                        "edges": [
                          {
                            "relationType": "PREQUEL",
                            "node": {
                              "id": 177474,
                              "type": "ANIME",
                              "format": "TV",
                              "status": "FINISHED",
                              "season": "SUMMER",
                              "seasonYear": 2025,
                              "startDate": { "year": 2025, "month": 7, "day": 11 },
                              "episodes": 24,
                              "title": { "romaji": "Tougen Anki", "english": "TOUGEN ANKI" }
                            }
                          },
                          {
                            "relationType": "SEQUEL",
                            "node": {
                              "id": 999001,
                              "type": "MANGA",
                              "format": "MANGA",
                              "status": "NOT_YET_RELEASED",
                              "season": null,
                              "seasonYear": null,
                              "startDate": { "year": 2027, "month": 1, "day": 1 },
                              "episodes": null,
                              "title": { "romaji": "Manga Sequel", "english": "Manga Sequel" }
                            }
                          },
                          {
                            "relationType": "SEQUEL",
                            "node": {
                              "id": 999002,
                              "type": "ANIME",
                              "format": "MOVIE",
                              "status": "NOT_YET_RELEASED",
                              "season": "SPRING",
                              "seasonYear": 2027,
                              "startDate": { "year": 2027, "month": 4, "day": 10 },
                              "episodes": 1,
                              "title": { "romaji": "Movie Sequel", "english": "Movie Sequel" }
                            }
                          },
                          {
                            "relationType": "SEQUEL",
                            "node": {
                              "id": 999003,
                              "type": "ANIME",
                              "format": "TV",
                              "status": "NOT_YET_RELEASED",
                              "season": "SUMMER",
                              "seasonYear": 2027,
                              "startDate": { "year": 2027, "month": 7, "day": 5 },
                              "episodes": 12,
                              "title": { "romaji": "Tougen Anki S3", "english": "Tougen Anki Season 3" }
                            }
                          },
                          {
                            "relationType": "SEQUEL",
                            "node": {
                              "id": 999004,
                              "type": "ANIME",
                              "format": "TV",
                              "status": "FINISHED",
                              "season": "WINTER",
                              "seasonYear": 2026,
                              "startDate": { "year": 2026, "month": 1, "day": 5 },
                              "episodes": 12,
                              "title": { "romaji": "Already Done", "english": "Already Done" }
                            }
                          }
                        ]
                      }
                    },
                    {
                      "id": 21,
                      "idMal": 21,
                      "status": "RELEASING",
                      "episodes": null,
                      "nextAiringEpisode": {
                        "episode": 1181,
                        "airingAt": 1798985760
                      },
                      "relations": { "edges": [] }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = AniListScheduleClient.parseBatchMediaResponse(sampleJson, nowMs = 1_000_000L)
        assertEquals(2, parsed.size)

        val tougen = parsed.first { it.anilistId == 204650 }
        assertEquals(63181, tougen.malId)
        assertEquals("FINISHED", tougen.status)
        assertEquals(12, tougen.episodes)
        assertNull(tougen.nextAiring)
        // Prefers mainline TV sequel over MOVIE and ignores MANGA & FINISHED
        val seq = tougen.upcomingSequel
        assertNotNull(seq)
        assertEquals(999003, seq!!.anilistId)
        assertEquals("Tougen Anki Season 3", seq.title)
        assertEquals(AniListDate(2027, 7, 5), seq.startDate)

        val op = parsed.first { it.anilistId == 21 }
        assertEquals("RELEASING", op.status)
        assertEquals(AniListNextAiring(1181, 1798985760L), op.nextAiring)
        assertNull(op.upcomingSequel)

        // Lookup by anilistId and malId fallback
        val map = parsed.associateBy { it.anilistId }
        assertEquals(204650, AniListScheduleClient.lookup(map, AnimeItem(id = "1", title = "T", anilistId = 204650))?.anilistId)
        assertEquals(204650, AniListScheduleClient.lookup(map, AnimeItem(id = "1", title = "T", anilistId = 0, malId = 63181))?.anilistId)
        assertNull(AniListScheduleClient.lookup(map, AnimeItem(id = "1", title = "T", anilistId = 0, malId = 0)))
    }

    @Test
    fun `countdown and sequel release formatters cover exact dates, partial dates, seasons and TBA`() {
        val nowSec = 1_800_000_000L
        assertEquals(
            "Ep. 5 tra 3g 4h",
            AniListScheduleClient.formatNextEpisodeCountdown(
                AniListNextAiring(5, nowSec + 3 * 86_400L + 4 * 3_600L + 120L),
                nowSec,
            ),
        )
        assertEquals(
            "Ep. 5 tra 2g",
            AniListScheduleClient.formatNextEpisodeCountdown(
                AniListNextAiring(5, nowSec + 2 * 86_400L + 10L),
                nowSec,
            ),
        )
        assertEquals(
            "Ep. 5 tra 5h 20m",
            AniListScheduleClient.formatNextEpisodeCountdown(
                AniListNextAiring(5, nowSec + 5 * 3_600L + 20 * 60L),
                nowSec,
            ),
        )
        assertEquals(
            "Ep. 5 tra 12m",
            AniListScheduleClient.formatNextEpisodeCountdown(
                AniListNextAiring(5, nowSec + 12 * 60L),
                nowSec,
            ),
        )
        assertEquals(
            "Ep. 5 in uscita ora",
            AniListScheduleClient.formatNextEpisodeCountdown(
                AniListNextAiring(5, nowSec - 600L),
                nowSec,
            ),
        )
        assertNull(
            AniListScheduleClient.formatNextEpisodeCountdown(
                AniListNextAiring(5, nowSec - 20 * 3_600L),
                nowSec,
            ),
        )
        assertEquals(
            "Ep. 11 tra 4g",
            AniListScheduleClient.compactNextEpisodeBadge(
                AniListNextAiring(11, nowSec + 4 * 86_400L + 3_600L),
                nowSec,
            ),
        )

        val today = LocalDate.of(2026, 12, 22)
        val exactFuture = AniListUpcomingSequel(
            anilistId = 1,
            title = "S2",
            startDate = AniListDate(2027, 1, 5),
        )
        assertTrue(AniListScheduleClient.formatSequelReleaseLabel(exactFuture, today).startsWith("Tra 14 giorni"))
        assertEquals("Nuova stag. tra 14g", AniListScheduleClient.compactSequelBadge(exactFuture, today))

        val tomorrow = exactFuture.copy(startDate = AniListDate(2026, 12, 23))
        assertTrue(AniListScheduleClient.formatSequelReleaseLabel(tomorrow, today).startsWith("Domani"))
        assertEquals("Nuova stag. domani", AniListScheduleClient.compactSequelBadge(tomorrow, today))

        val sameDay = exactFuture.copy(startDate = AniListDate(2026, 12, 22))
        assertTrue(AniListScheduleClient.formatSequelReleaseLabel(sameDay, today).startsWith("Oggi"))
        assertEquals("Nuova stag. oggi", AniListScheduleClient.compactSequelBadge(sameDay, today))

        val monthOnly = exactFuture.copy(startDate = AniListDate(2027, 4, null), season = "SPRING", seasonYear = 2027)
        assertEquals("Aprile 2027", AniListScheduleClient.formatSequelReleaseLabel(monthOnly, today))
        assertEquals("Nuova stag. Prim. 2027", AniListScheduleClient.compactSequelBadge(monthOnly, today))

        val seasonOnly = exactFuture.copy(startDate = null, season = "FALL", seasonYear = 2027)
        assertEquals("Autunno 2027", AniListScheduleClient.formatSequelReleaseLabel(seasonOnly, today))
        assertEquals("Nuova stag. Aut. 2027", AniListScheduleClient.compactSequelBadge(seasonOnly, today))

        val yearOnly = exactFuture.copy(startDate = AniListDate(2028, null, null), season = null, seasonYear = null)
        assertEquals("Nel 2028", AniListScheduleClient.formatSequelReleaseLabel(yearOnly, today))
        assertEquals("Nuova stag. 2028", AniListScheduleClient.compactSequelBadge(yearOnly, today))

        val tbaMovie = exactFuture.copy(format = "MOVIE", startDate = null, season = null, seasonYear = null)
        assertEquals("Annunciato (data da definire)", AniListScheduleClient.formatSequelReleaseLabel(tbaMovie, today))
        assertEquals("Film sequel annunciato", AniListScheduleClient.compactSequelBadge(tbaMovie, today))
    }

    @Test
    fun `isEntryFresh enforces airing expiry and finished 24h TTL`() {
        val nowMs = 1_800_000_000_000L
        val airingFresh = AniListScheduleInfo(
            anilistId = 1,
            status = "RELEASING",
            nextAiring = AniListNextAiring(3, (nowMs / 1000L) + 3600L),
            fetchedAtMs = nowMs - 30_000L,
        )
        assertTrue(AniListScheduleClient.isEntryFresh(airingFresh, nowMs))

        val airingPassed = airingFresh.copy(
            nextAiring = AniListNextAiring(3, (nowMs / 1000L) - 600L),
        )
        assertFalse(AniListScheduleClient.isEntryFresh(airingPassed, nowMs))

        val finishedCached = AniListScheduleInfo(
            anilistId = 2,
            status = "FINISHED",
            fetchedAtMs = nowMs - 12L * 3_600_000L,
        )
        assertTrue(AniListScheduleClient.isEntryFresh(finishedCached, nowMs))
        assertFalse(AniListScheduleClient.isEntryFresh(finishedCached.copy(fetchedAtMs = nowMs - 25L * 3_600_000L), nowMs))
    }

    @Test
    fun `syncKnownEpisodeAvailability promotes finished 12 of 12 WATCHING entry to COMPLETED`() = runTest {
        val dir = tempFolder.newFolder("hist_v197")
        val repo = HistoryRepository(dir)
        repo.awaitLoaded()

        val anime = AnimeItem(
            id = "7783",
            title = "Tougen Anki: Nikko Kegon Falls Arc",
            status = "In corso",
            releasedEpisodes = 12,
            totalEpisodes = 12,
        )
        val eps12 = (1..12).associate { n ->
            n.toString() to EpisodeProgress(n.toString(), "v$n", completed = true, updatedAt = 1_000L)
        }
        repo.mergeImport(
            listOf(
                WatchHistoryEntry(
                    anime = anime,
                    currentEpisodeNum = "12",
                    currentVideoId = "v12",
                    completed = true,
                    isAtLatestEpisode = true,
                    trackerStatus = TrackerStatus.WATCHING,
                    episodesProgress = eps12,
                )
            )
        )

        repo.syncKnownEpisodeAvailability(
            uniqueKey = anime.uniqueKey,
            availableEpisodes = 12,
            lastEpisodeNum = "12",
            authoritative = true,
            freshStatus = "Finito",
            freshTotalEpisodes = 12,
        )
        val updated = repo.getEntry(anime.uniqueKey)!!
        assertEquals("Finito", updated.anime.status)
        assertEquals(TrackerStatus.COMPLETED, updated.effectiveTrackerStatus)
        assertFalse(updated.isWaitingForNewEpisode)
    }
}
