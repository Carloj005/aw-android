package com.carloj005.awanime.data.model

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
enum class AvatarPreset(
    val label: String,
    val symbol: String,
    val primaryHex: Long,
    val secondaryHex: Long,
) {
    SHADOW_HUNTER("Shadow", "⚔️", 0xFF6750A4L, 0xFF21005DL),
    SHONEN_FLAME("Flame", "🔥", 0xFFD84315L, 0xFF7F0000L),
    SAKURA_SPIRIT("Sakura", "🌸", 0xFFC2185BL, 0xFF6A004FL),
    CYBER_MECHA("Mecha", "⚡", 0xFF00838FL, 0xFF00363AL),
    MOON_MAGE("Luna", "🌙", 0xFF3949ABL, 0xFF1A237EL),
    PIRATE_KING("Grand Line", "🏴‍☠️", 0xFFB71C1CL, 0xFF4E342EL),
    STAR_IDOL("Oshi", "⭐", 0xFF7B1FA2L, 0xFF4A0072L),
    DARK_ALCHEMIST("Alchemist", "✦", 0xFF2E7D32L, 0xFF1B5E20L),
}

@Serializable
data class FavoriteCharacterInfo(
    val name: String = "",
    val showTitle: String = "",
    val imageUrl: String? = null,
)

@Serializable
data class UserProfile(
    val hasCompletedOnboarding: Boolean = false,
    val displayName: String = "",
    val username: String = "",
    val bio: String = "",
    val avatarPreset: AvatarPreset = AvatarPreset.SHADOW_HUNTER,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
    val showcaseAnimeKeys: List<String> = emptyList(),
    val favoriteCharacter: FavoriteCharacterInfo? = null,
    val updatedAtMs: Long = 0L,
)

data class GenreDnaItem(
    val genre: String,
    val seriesCount: Int,
    val minutesWatched: Long,
    val fractionOfTop: Float,
)

data class RatingBucket(
    val rating: Int,
    val count: Int,
    val fractionOfMax: Float,
)

data class ProfileBadge(
    val id: String,
    val iconSymbol: String,
    val title: String,
    val description: String,
    val unlocked: Boolean,
    val progressText: String,
)

data class ProfileExtendedStats(
    val topGenres: List<GenreDnaItem> = emptyList(),
    val ratingBuckets: List<RatingBucket> = emptyList(),
    val badges: List<ProfileBadge> = emptyList(),
    val unlockedBadgeCount: Int = 0,
    val showcaseItems: List<TrackerItem> = emptyList(),
    val isAutoSuggestedShowcase: Boolean = false,
)

fun computeProfileExtendedStats(
    items: List<TrackerItem>,
    profile: UserProfile,
    stats: TrackerStats = computeTrackerStats(items),
): ProfileExtendedStats {
    // 1. Showcase items (up to 3 pinned "Anime del Cuore" or smart auto-suggested showcase)
    val byKey = items.associateBy { it.uniqueKey }
    val explicitShowcase = profile.showcaseAnimeKeys
        .mapNotNull { byKey[it] }
        .distinctBy { it.anime.id.ifBlank { it.uniqueKey } }
        .take(3)

    val showcaseItems: List<TrackerItem>
    val isAutoSuggested: Boolean
    if (explicitShowcase.isNotEmpty()) {
        showcaseItems = explicitShowcase
        isAutoSuggested = false
    } else {
        showcaseItems = items
            .distinctBy { it.anime.id.ifBlank { it.uniqueKey } }
            .sortedWith(
                compareByDescending<TrackerItem> { it.isFavorite }
                    .thenByDescending { it.entry.userRating ?: 0 }
                    .thenByDescending { it.status == TrackerStatus.COMPLETED }
                    .thenByDescending { it.watchedEpisodesCount }
            )
            .take(3)
        isAutoSuggested = showcaseItems.isNotEmpty()
    }

    // 2. Deduplicated genre DNA & rating histogram
    val dedupGroups = deduplicateTrackerItemsByAnimeId(items)
    val genreMinutes = LinkedHashMap<String, Long>()
    val genreCounts = LinkedHashMap<String, Int>()
    val ratingCounts = IntArray(11) // index 1..10

    for (group in dedupGroups) {
        val lead = group.first()
        val rating = group.sortedByDescending { it.entry.metaUpdatedAt }
            .firstNotNullOfOrNull { it.entry.userRating?.takeIf { r -> r in 1..10 } }
        if (rating != null) {
            ratingCounts[rating]++
        }

        val watchedUnits = group.sumOf { it.watchedEpisodesCount }.coerceAtLeast(1)
        val defaultEpMin = lead.anime.runtimeMinutes?.takeIf { it > 0 }?.toLong()
            ?: if (lead.anime.type.equals("Movie", ignoreCase = true)) 95L else 24L
        val approxSeriesMinutes = if (group.any { it.watchedEpisodesCount > 0 || it.status == TrackerStatus.COMPLETED }) {
            watchedUnits * defaultEpMin
        } else {
            0L
        }
        val genres = group.flatMap { it.anime.genres }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        for (genre in genres) {
            genreCounts[genre] = (genreCounts[genre] ?: 0) + 1
            genreMinutes[genre] = (genreMinutes[genre] ?: 0L) + approxSeriesMinutes
        }
    }

    val topGenresRaw = genreCounts.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Int>> { genreMinutes[it.key] ?: 0L }
                .thenByDescending { it.value }
                .thenBy { it.key.lowercase(Locale.ROOT) }
        )
        .take(5)
    val topWeight = topGenresRaw.firstOrNull()?.let {
        maxOf(genreMinutes[it.key] ?: 0L, it.value.toLong())
    }?.coerceAtLeast(1L) ?: 1L
    val topGenres = topGenresRaw.map { (genre, count) ->
        val mins = genreMinutes[genre] ?: 0L
        val weight = if ((genreMinutes[topGenresRaw.first().key] ?: 0L) > 0L) mins else count.toLong()
        GenreDnaItem(
            genre = genre,
            seriesCount = count,
            minutesWatched = mins,
            fractionOfTop = (weight.toFloat() / topWeight.toFloat()).coerceIn(0.08f, 1f),
        )
    }

    val maxRatingBucket = (1..10).maxOf { ratingCounts[it] }.coerceAtLeast(1)
    val ratingBuckets = (1..10).map { score ->
        val c = ratingCounts[score]
        RatingBucket(
            rating = score,
            count = c,
            fractionOfMax = if (c == 0) 0f else (c.toFloat() / maxRatingBucket.toFloat()).coerceIn(0.08f, 1f),
        )
    }

    // 3. 10 unlockable milestone badges
    val totalHours = (stats.totalWatchMinutes / 60L).toInt()
    val totalRewatches = dedupGroups.sumOf { grp -> grp.maxOfOrNull { it.entry.rewatchCount } ?: 0 }
    val notedSeriesCount = dedupGroups.count { grp -> grp.any { it.entry.personalNote.isNotBlank() } }

    fun badge(
        id: String,
        icon: String,
        title: String,
        desc: String,
        current: Int,
        target: Int,
        unit: String = "",
    ): ProfileBadge {
        val unlocked = current >= target
        val suffix = if (unit.isNotBlank()) " $unit" else ""
        return ProfileBadge(
            id = id,
            iconSymbol = icon,
            title = title,
            description = desc,
            unlocked = unlocked,
            progressText = "${current.coerceAtMost(target)}/$target$suffix",
        )
    }

    val badges = listOf(
        badge("first_ep", "🎬", "Primo Passo", "Guarda il tuo primo episodio anime", stats.totalEpisodesWatched, 1, "ep"),
        badge("ep_100", "🔥", "Maratoneta", "Raggiungi 100 episodi visti", stats.totalEpisodesWatched, 100, "ep"),
        badge("ep_500", "⚡", "Veterano", "Raggiungi 500 episodi visti", stats.totalEpisodesWatched, 500, "ep"),
        badge("ep_1500", "👑", "Leggenda", "Raggiungi 1.500 episodi visti", stats.totalEpisodesWatched, 1500, "ep"),
        badge("series_10", "📚", "Collezionista", "Completa 10 serie o film", stats.completedSeriesCount, 10),
        badge("series_50", "🏆", "Maestro Otaku", "Completa 50 serie o film", stats.completedSeriesCount, 50),
        badge("hours_100", "⏱️", "100 Ore Anime", "Supera 100 ore di visione", totalHours, 100, "h"),
        badge("hours_500", "🌌", "500 Ore Anime", "Supera 500 ore di visione", totalHours, 500, "h"),
        badge("critic_10", "⭐", "Critico", "Assegna almeno 10 voti personali", stats.ratedCount, 10),
        badge("rewatch_1", "🔁", "Fedelissimo", "Riguarda una serie (Rewatch +1)", maxOf(totalRewatches, if (notedSeriesCount >= 5) 1 else 0), 1),
    )

    return ProfileExtendedStats(
        topGenres = topGenres,
        ratingBuckets = ratingBuckets,
        badges = badges,
        unlockedBadgeCount = badges.count { it.unlocked },
        showcaseItems = showcaseItems,
        isAutoSuggestedShowcase = isAutoSuggested,
    )
}
