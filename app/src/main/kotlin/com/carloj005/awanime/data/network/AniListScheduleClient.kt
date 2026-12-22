package com.carloj005.awanime.data.network

import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AnimeStatus
import com.carloj005.awanime.data.storage.JsonFileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

@Serializable
data class AniListDate(
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null,
) {
    fun toLocalDateOrNull(): LocalDate? {
        val y = year?.takeIf { it in 1900..2200 } ?: return null
        val m = month?.takeIf { it in 1..12 } ?: return null
        val d = day?.takeIf { it in 1..31 } ?: return null
        return runCatching { LocalDate.of(y, m, d) }.getOrNull()
    }
}

@Serializable
data class AniListNextAiring(
    val episode: Int,
    val airingAtSeconds: Long,
)

@Serializable
data class AniListUpcomingSequel(
    val anilistId: Int,
    val title: String,
    val format: String = "TV",
    val status: String = "NOT_YET_RELEASED",
    val season: String? = null,
    val seasonYear: Int? = null,
    val startDate: AniListDate? = null,
    val episodes: Int? = null,
)

@Serializable
data class AniListScheduleInfo(
    val anilistId: Int,
    val malId: Int = 0,
    val status: String = "",
    val episodes: Int? = null,
    val nextAiring: AniListNextAiring? = null,
    val upcomingSequel: AniListUpcomingSequel? = null,
    val fetchedAtMs: Long = 0L,
)

/**
 * Fetches live airing countdowns (`nextAiringEpisode`) and announced future sequels
 * (`relations` -> `SEQUEL` with `NOT_YET_RELEASED` / `RELEASING`) from AniList's public
 * read-only GraphQL API (no API key required), backed by a TTL disk cache via [JsonFileStore].
 */
class AniListScheduleClient(
    private val httpClient: OkHttpClient,
    filesDir: File? = null,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        const val GRAPHQL_URL = "https://graphql.anilist.co"
        private const val BATCH_SIZE = 40
        private const val BATCH_DELAY_MS = 350L
        private const val TTL_AIRING_MS = 6L * 60 * 60 * 1000L
        private const val TTL_SEQUEL_MS = 12L * 60 * 60 * 1000L
        private const val TTL_FINISHED_NO_SEQUEL_MS = 24L * 60 * 60 * 1000L
        private const val PAST_AIRING_GRACE_SECONDS = 12L * 60 * 60L

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val DATE_SHORT_IT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)
        private val DATE_TIME_IT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ITALIAN)

        private val MAINLINE_ANIME_FORMATS = setOf("TV", "TV_SHORT", "ONA")
        private val ALLOWED_SEQUEL_FORMATS = setOf("TV", "TV_SHORT", "ONA", "MOVIE")

        private val SEASON_IT = mapOf(
            "WINTER" to "Inverno",
            "SPRING" to "Primavera",
            "SUMMER" to "Estate",
            "FALL" to "Autunno",
        )

        private val SEASON_SHORT_IT = mapOf(
            "WINTER" to "Inv.",
            "SPRING" to "Prim.",
            "SUMMER" to "Est.",
            "FALL" to "Aut.",
        )

        private val SEASON_ORDER = mapOf(
            "WINTER" to 1,
            "SPRING" to 2,
            "SUMMER" to 3,
            "FALL" to 4,
        )

        private const val BATCH_QUERY_BY_ID =
            """query(${'$'}ids:[Int]){Page(perPage:50){media(id_in:${'$'}ids,type:ANIME){id idMal status episodes nextAiringEpisode{episode airingAt} relations{edges{relationType node{id type format status season seasonYear startDate{year month day} episodes title{romaji english}}}}}}}"""

        private const val BATCH_QUERY_BY_MAL =
            """query(${'$'}ids:[Int]){Page(perPage:50){media(idMal_in:${'$'}ids,type:ANIME){id idMal status episodes nextAiringEpisode{episode airingAt} relations{edges{relationType node{id type format status season seasonYear startDate{year month day} episodes title{romaji english}}}}}}}"""

        fun lookup(
            schedulesByAniListId: Map<Int, AniListScheduleInfo>,
            anime: AnimeItem,
        ): AniListScheduleInfo? {
            if (anime.anilistId > 0) {
                schedulesByAniListId[anime.anilistId]?.let { return it }
            }
            if (anime.malId > 0) {
                return schedulesByAniListId.values.firstOrNull { it.malId == anime.malId }
            }
            return null
        }

        internal fun isEntryFresh(entry: AniListScheduleInfo, nowMs: Long): Boolean {
            val ageMs = nowMs - entry.fetchedAtMs
            if (ageMs < 0L) return false
            val next = entry.nextAiring
            if (next != null) {
                val nowSec = nowMs / 1000L
                if (nowSec > next.airingAtSeconds + 300L) return false
                return ageMs < TTL_AIRING_MS
            }
            if (entry.upcomingSequel != null) {
                return ageMs < TTL_SEQUEL_MS
            }
            return if (entry.status.equals("FINISHED", ignoreCase = true)) {
                ageMs < TTL_FINISHED_NO_SEQUEL_MS
            } else {
                ageMs < TTL_AIRING_MS
            }
        }

        fun formatNextEpisodeCountdown(
            next: AniListNextAiring,
            nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
        ): String? {
            val diff = next.airingAtSeconds - nowEpochSeconds
            if (diff <= 0L) {
                return if (diff >= -PAST_AIRING_GRACE_SECONDS) {
                    "Ep. ${next.episode} in uscita ora"
                } else {
                    null
                }
            }
            val days = diff / 86_400L
            val hours = (diff % 86_400L) / 3_600L
            val minutes = (diff % 3_600L) / 60L
            return when {
                days >= 1L && hours > 0L -> "Ep. ${next.episode} tra ${days}g ${hours}h"
                days >= 1L -> "Ep. ${next.episode} tra ${days}g"
                hours >= 1L && minutes > 0L -> "Ep. ${next.episode} tra ${hours}h ${minutes}m"
                hours >= 1L -> "Ep. ${next.episode} tra ${hours}h"
                else -> "Ep. ${next.episode} tra ${minutes.coerceAtLeast(1L)}m"
            }
        }

        fun formatNextEpisodeDateTime(
            next: AniListNextAiring,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): String {
            return Instant.ofEpochSecond(next.airingAtSeconds)
                .atZone(zoneId)
                .format(DATE_TIME_IT)
                .replaceFirstChar { it.titlecase(Locale.ITALIAN) }
        }

        fun compactNextEpisodeBadge(
            next: AniListNextAiring,
            nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
        ): String? {
            val diff = next.airingAtSeconds - nowEpochSeconds
            if (diff <= 0L) {
                return if (diff >= -PAST_AIRING_GRACE_SECONDS) "Ep. ${next.episode} oggi" else null
            }
            val days = diff / 86_400L
            val hours = (diff % 86_400L) / 3_600L
            val minutes = (diff % 3_600L) / 60L
            return when {
                days >= 1L -> "Ep. ${next.episode} tra ${days}g"
                hours >= 1L -> "Ep. ${next.episode} tra ${hours}h"
                else -> "Ep. ${next.episode} tra ${minutes.coerceAtLeast(1L)}m"
            }
        }

        fun formatSequelReleaseLabel(
            sequel: AniListUpcomingSequel,
            today: LocalDate = LocalDate.now(),
        ): String {
            val exactDate = sequel.startDate?.toLocalDateOrNull()
            if (exactDate != null) {
                val days = ChronoUnit.DAYS.between(today, exactDate)
                val formatted = exactDate.format(DATE_SHORT_IT)
                return when {
                    days > 1L -> "Tra $days giorni ($formatted)"
                    days == 1L -> "Domani ($formatted)"
                    days == 0L -> "Oggi ($formatted)"
                    else -> "Dal $formatted"
                }
            }

            val y = sequel.startDate?.year?.takeIf { it in 1900..2200 } ?: sequel.seasonYear
            val m = sequel.startDate?.month?.takeIf { it in 1..12 }
            if (y != null && m != null) {
                val monthName = Month.of(m).getDisplayName(TextStyle.FULL_STANDALONE, Locale.ITALIAN)
                    .replaceFirstChar { it.titlecase(Locale.ITALIAN) }
                return "$monthName $y"
            }

            val seasonIt = sequel.season?.uppercase(Locale.ROOT)?.let { SEASON_IT[it] }
            if (seasonIt != null && sequel.seasonYear != null) {
                return "$seasonIt ${sequel.seasonYear}"
            }
            if (y != null) {
                return "Nel $y"
            }
            return if (sequel.format.equals("MOVIE", ignoreCase = true)) {
                "Annunciato (data da definire)"
            } else {
                "Annunciata (data da definire)"
            }
        }

        fun compactSequelBadge(
            sequel: AniListUpcomingSequel,
            today: LocalDate = LocalDate.now(),
        ): String {
            val isMovie = sequel.format.equals("MOVIE", ignoreCase = true)
            val prefix = if (isMovie) "Film sequel" else "Nuova stag."
            val exactDate = sequel.startDate?.toLocalDateOrNull()
            if (exactDate != null) {
                val days = ChronoUnit.DAYS.between(today, exactDate)
                return when {
                    days > 1L -> "$prefix tra ${days}g"
                    days == 1L -> "$prefix domani"
                    days == 0L -> "$prefix oggi"
                    else -> "$prefix in uscita"
                }
            }

            val seasonShort = sequel.season?.uppercase(Locale.ROOT)?.let { SEASON_SHORT_IT[it] }
            val sYear = sequel.seasonYear ?: sequel.startDate?.year
            if (seasonShort != null && sYear != null) {
                return "$prefix $seasonShort $sYear"
            }

            val m = sequel.startDate?.month?.takeIf { it in 1..12 }
            val y = sequel.startDate?.year
            if (m != null && y != null) {
                val monthShort = Month.of(m).getDisplayName(TextStyle.SHORT_STANDALONE, Locale.ITALIAN)
                    .replaceFirstChar { it.titlecase(Locale.ITALIAN) }
                return "$prefix $monthShort $y"
            }
            if (y != null) return "$prefix $y"
            return if (isMovie) "$prefix annunciato" else "$prefix annunciata"
        }

        internal fun parseBatchMediaResponse(
            rawJson: String,
            nowMs: Long,
            parser: Json = Json { ignoreUnknownKeys = true; isLenient = true },
        ): List<AniListScheduleInfo> {
            val root = runCatching { parser.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return emptyList()
            val data = root["data"] as? JsonObject ?: return emptyList()
            val page = data["Page"] as? JsonObject ?: return emptyList()
            val mediaArr = page["media"] as? JsonArray ?: return emptyList()

            return mediaArr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val alId = obj.intVal("id")?.takeIf { it > 0 } ?: return@mapNotNull null
                val malId = obj.intVal("idMal")?.takeIf { it > 0 } ?: 0
                val status = obj.str("status").orEmpty().uppercase(Locale.ROOT)
                val episodes = obj.intVal("episodes")?.takeIf { it > 0 }

                val nextObj = obj["nextAiringEpisode"] as? JsonObject
                val nextAiring = if (nextObj != null) {
                    val ep = nextObj.intVal("episode")
                    val airingAt = nextObj.longVal("airingAt")
                    if (ep != null && ep > 0 && airingAt != null && airingAt > 0L) {
                        AniListNextAiring(episode = ep, airingAtSeconds = airingAt)
                    } else {
                        null
                    }
                } else {
                    null
                }

                val upcomingSequel = extractBestUpcomingSequel(obj["relations"] as? JsonObject)
                AniListScheduleInfo(
                    anilistId = alId,
                    malId = malId,
                    status = status,
                    episodes = episodes,
                    nextAiring = nextAiring,
                    upcomingSequel = upcomingSequel,
                    fetchedAtMs = nowMs,
                )
            }
        }

        private fun extractBestUpcomingSequel(relations: JsonObject?): AniListUpcomingSequel? {
            val edges = relations?.get("edges") as? JsonArray ?: return null
            val candidates = ArrayList<AniListUpcomingSequel>(2)

            for (edgeEl in edges) {
                val edge = edgeEl as? JsonObject ?: continue
                if (!edge.str("relationType").equals("SEQUEL", ignoreCase = true)) continue
                val node = edge["node"] as? JsonObject ?: continue
                if (!node.str("type").equals("ANIME", ignoreCase = true)) continue

                val format = node.str("format").orEmpty().uppercase(Locale.ROOT)
                if (format !in ALLOWED_SEQUEL_FORMATS) continue

                val nodeStatus = node.str("status").orEmpty().uppercase(Locale.ROOT)
                if (nodeStatus != "NOT_YET_RELEASED" && nodeStatus != "RELEASING") continue

                val seqId = node.intVal("id")?.takeIf { it > 0 } ?: continue
                val titleObj = node["title"] as? JsonObject
                val title = titleObj?.str("english")?.takeIf { it.isNotBlank() }
                    ?: titleObj?.str("romaji")?.takeIf { it.isNotBlank() }
                    ?: continue

                val startObj = node["startDate"] as? JsonObject
                val startDate = startObj?.let {
                    AniListDate(
                        year = it.intVal("year")?.takeIf { y -> y > 0 },
                        month = it.intVal("month")?.takeIf { m -> m > 0 },
                        day = it.intVal("day")?.takeIf { d -> d > 0 },
                    )
                }?.takeIf { it.year != null || it.month != null || it.day != null }

                candidates.add(
                    AniListUpcomingSequel(
                        anilistId = seqId,
                        title = title.trim(),
                        format = format,
                        status = nodeStatus,
                        season = node.str("season")?.uppercase(Locale.ROOT)?.takeIf { it.isNotBlank() },
                        seasonYear = node.intVal("seasonYear")?.takeIf { it > 0 },
                        startDate = startDate,
                        episodes = node.intVal("episodes")?.takeIf { it > 0 },
                    )
                )
            }

            return candidates.minWithOrNull(
                compareBy<AniListUpcomingSequel>(
                    { if (it.format in MAINLINE_ANIME_FORMATS) 0 else 1 },
                    { if (it.status == "NOT_YET_RELEASED") 0 else 1 },
                    { it.startDate?.year ?: it.seasonYear ?: 9999 },
                    { it.startDate?.month ?: it.season?.let { s -> (SEASON_ORDER[s] ?: 4) * 3 } ?: 13 },
                    { it.startDate?.day ?: 32 },
                )
            )
        }
    }

    private val cacheStore = filesDir?.let { dir ->
        JsonFileStore(
            file = File(dir, "anilist_schedule_cache.json"),
            serializer = MapSerializer(Int.serializer(), AniListScheduleInfo.serializer()),
            defaultValue = emptyMap(),
            ioDispatcher = ioDispatcher,
        )
    }

    private val fetchMutex = Mutex()

    val schedules: StateFlow<Map<Int, AniListScheduleInfo>>? = cacheStore?.state

    suspend fun awaitLoaded(): Map<Int, AniListScheduleInfo> {
        return cacheStore?.awaitLoaded() ?: emptyMap()
    }

    suspend fun fetchSingleSchedule(
        anime: AnimeItem,
        forceRefresh: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): AniListScheduleInfo? = withContext(Dispatchers.IO) {
        if (anime.anilistId <= 0 && anime.malId <= 0) return@withContext null
        val cachedMap = awaitLoaded()
        val existing = lookup(cachedMap, anime)
        if (!forceRefresh && existing != null && isEntryFresh(existing, nowMs)) {
            return@withContext existing
        }

        val fetchedList = if (anime.anilistId > 0) {
            executeBatchQuery(BATCH_QUERY_BY_ID, listOf(anime.anilistId), nowMs)
        } else {
            executeBatchQuery(BATCH_QUERY_BY_MAL, listOf(anime.malId), nowMs)
        }
        val fetched = fetchedList.firstOrNull() ?: return@withContext existing
        cacheResults(listOf(fetched))
        fetched
    }

    suspend fun prefetchSchedules(
        animeItems: List<AnimeItem>,
        maxLookups: Int = 80,
        nowMs: Long = System.currentTimeMillis(),
    ): Unit = withContext(Dispatchers.IO) {
        if (animeItems.isEmpty()) return@withContext
        fetchMutex.withLock {
            val cachedMap = awaitLoaded()
            val staleAniListIds = animeItems
                .asSequence()
                .map { it.anilistId }
                .filter { it > 0 }
                .distinct()
                .filter { id ->
                    val cached = cachedMap[id]
                    cached == null || !isEntryFresh(cached, nowMs)
                }
                .take(maxLookups)
                .toList()

            val chunks = staleAniListIds.chunked(BATCH_SIZE)
            for ((idx, chunk) in chunks.withIndex()) {
                if (idx > 0) delay(BATCH_DELAY_MS)
                val fetched = executeBatchQuery(BATCH_QUERY_BY_ID, chunk, nowMs)
                if (fetched.isNotEmpty()) {
                    cacheResults(fetched)
                } else if (wasLastRequestRateLimited) {
                    break
                }
            }

            // Fallback batch for entries that only have malId
            val remainingBudget = (maxLookups - staleAniListIds.size).coerceAtLeast(0)
            if (remainingBudget > 0 && !wasLastRequestRateLimited) {
                val cachedMalIds = cachedMap.values.filter { it.malId > 0 && isEntryFresh(it, nowMs) }
                    .map { it.malId }.toSet()
                val staleMalIds = animeItems
                    .asSequence()
                    .filter { it.anilistId <= 0 && it.malId > 0 }
                    .map { it.malId }
                    .distinct()
                    .filter { it !in cachedMalIds }
                    .take(remainingBudget)
                    .toList()
                for ((idx, chunk) in staleMalIds.chunked(BATCH_SIZE).withIndex()) {
                    if (idx > 0) delay(BATCH_DELAY_MS)
                    val fetched = executeBatchQuery(BATCH_QUERY_BY_MAL, chunk, nowMs)
                    if (fetched.isNotEmpty()) cacheResults(fetched)
                    else if (wasLastRequestRateLimited) break
                }
            }
        }
    }

    @Volatile
    private var wasLastRequestRateLimited = false

    private fun executeBatchQuery(
        query: String,
        ids: List<Int>,
        nowMs: Long,
    ): List<AniListScheduleInfo> {
        if (ids.isEmpty()) return emptyList()
        wasLastRequestRateLimited = false
        val bodyObj = buildJsonObject {
            put("query", query)
            putJsonObject("variables") {
                putJsonArray("ids") {
                    for (id in ids) add(id)
                }
            }
        }
        val payload = json.encodeToString(JsonObject.serializer(), bodyObj)
        val req = Request.Builder()
            .url(GRAPHQL_URL)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", AnimeUnityClient.USER_AGENT)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    wasLastRequestRateLimited = true
                    return emptyList()
                }
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                parseBatchMediaResponse(body, nowMs, json)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun cacheResults(results: List<AniListScheduleInfo>) {
        cacheStore?.update { current ->
            val next = LinkedHashMap(current)
            for (info in results) {
                next[info.anilistId] = info
            }
            // Bound disk cache to 600 most recently fetched entries
            if (next.size > 600) {
                val sorted = next.entries.sortedByDescending { it.value.fetchedAtMs }.take(600)
                LinkedHashMap<Int, AniListScheduleInfo>(sorted.size).apply {
                    for (e in sorted) put(e.key, e.value)
                }
            } else {
                next
            }
        }
    }

    fun buildStatusFromAniList(info: AniListScheduleInfo): String? = when (info.status) {
        "FINISHED" -> AnimeStatus.COMPLETED.label
        "RELEASING" -> AnimeStatus.ONGOING.label
        "NOT_YET_RELEASED" -> AnimeStatus.UPCOMING.label
        else -> null
    }
}
