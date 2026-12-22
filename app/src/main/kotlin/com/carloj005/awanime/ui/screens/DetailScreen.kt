package com.carloj005.awanime.ui.screens

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.DownloadEntry
import com.carloj005.awanime.data.model.DownloadStatus
import com.carloj005.awanime.data.model.EpisodeItem
import com.carloj005.awanime.data.model.EpisodeProgress
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.formatTimeMs
import com.carloj005.awanime.data.model.resolveResumeTarget
import com.carloj005.awanime.data.network.AniListScheduleClient
import com.carloj005.awanime.ui.DetailUiState
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.components.ErrorRetryBox
import com.carloj005.awanime.ui.theme.BadgeGreen
import com.carloj005.awanime.ui.theme.BadgeItaCoral
import com.carloj005.awanime.ui.theme.BadgeSubBlue
import com.carloj005.awanime.ui.theme.StarAmber

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    state: DetailUiState,
    historyEntry: WatchHistoryEntry?,
    isFavorite: Boolean,
    isNotificationEnabled: Boolean,
    downloads: List<DownloadEntry>,
    shareBaseUrl: String,
    onBack: () -> Unit,
    onRetry: (AnimeItem) -> Unit,
    onToggleFavorite: (AnimeItem) -> Unit,
    onToggleNotification: (AnimeItem) -> Unit,
    onOpenRelatedAnime: (AnimeItem) -> Unit,
    onOpenSuiteTv: (AnimeItem) -> Unit,
    onSwitchLanguage: (Boolean) -> Unit,
    onPlayEpisode: (AnimeItem, List<EpisodeItem>, Int) -> Unit,
    onDownloadEpisode: (AnimeItem, EpisodeItem) -> Unit,
    modifier: Modifier = Modifier,
    onSetTrackerStatus: (AnimeItem, TrackerStatus?, List<EpisodeItem>) -> Unit = { _, _, _ -> },
    onSaveTrackerMetadata: (AnimeItem, Int?, Int, String) -> Unit = { _, _, _, _ -> },
    onToggleEpisodeWatched: (AnimeItem, EpisodeItem, Boolean, List<EpisodeItem>) -> Unit = { _, _, _, _ -> },
    onMarkEpisodesWatchedUpTo: (AnimeItem, List<EpisodeItem>, Int) -> Unit = { _, _, _ -> },
    onMarkAllSeasonWatched: (AnimeItem, List<EpisodeItem>) -> Unit = { _, _ -> },
    onClearWatchedEpisodes: (AnimeItem) -> Unit = {},
) {
    val anime = state.anime ?: return
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var plotExpanded by remember(anime.uniqueKey) { mutableStateOf(false) }
    var selectedRangeIndex by remember(anime.uniqueKey) { mutableIntStateOf(0) }
    var showTrackerSheet by remember(anime.uniqueKey) { mutableStateOf(false) }
    var showEpisodesMenu by remember(anime.uniqueKey) { mutableStateOf(false) }

    val effectiveStatus = remember(historyEntry, isFavorite) {
        historyEntry?.effectiveTrackerStatus ?: if (isFavorite) TrackerStatus.PLAN_TO_WATCH else null
    }
    val watchedInSeasonCount = remember(state.episodes, historyEntry) {
        val progressMap = historyEntry?.episodesProgress.orEmpty()
        state.episodes.count { progressMap[it.number]?.completed == true }
    }

    if (showTrackerSheet) {
        TrackerEditBottomSheet(
            anime = anime,
            currentStatus = effectiveStatus,
            currentRating = historyEntry?.userRating,
            currentRewatchCount = historyEntry?.rewatchCount ?: 0,
            currentNote = historyEntry?.personalNote.orEmpty(),
            onDismiss = { showTrackerSheet = false },
            onSave = { newStatus, newRating, newRewatch, newNote ->
                if (newStatus != effectiveStatus || historyEntry == null) {
                    onSetTrackerStatus(anime, newStatus, state.episodes)
                }
                onSaveTrackerMetadata(anime, newRating, newRewatch, newNote)
                showTrackerSheet = false
            },
        )
    }

    val chunkSize = 100
    val episodeChunks = remember(state.episodes) {
        if (state.episodes.isEmpty()) emptyList() else state.episodes.chunked(chunkSize)
    }
    val safeChunkIndex = selectedRangeIndex.coerceIn(0, (episodeChunks.size - 1).coerceAtLeast(0))
    val visibleEpisodes = episodeChunks.getOrNull(safeChunkIndex).orEmpty()
    val chunkOffset = safeChunkIndex * chunkSize

    val downloadMap = remember(downloads, anime.id, anime.isDub) {
        downloads
            .filter { it.animeId == anime.id && it.isDub == anime.isDub }
            .associateBy { it.episodeNum }
    }

    val resumeTarget = remember(state.episodes, historyEntry) {
        resolveResumeTarget(state.episodes, historyEntry)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = 36.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Hero Banner + Poster + Metadati
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(290.dp),
                ) {
                    AsyncImage(
                        model = anime.displayBannerUrl,
                        contentDescription = anime.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x66000000),
                                        Color(0x99000000),
                                        cs.background,
                                    ),
                                )
                            ),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x99000000)),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Indietro",
                                tint = Color.White,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = {
                                    val base = shareBaseUrl.trimEnd('/')
                                    val shareUrl = if (anime.slug.isNotBlank()) {
                                        "$base/anime/${anime.id}-${anime.slug}"
                                    } else {
                                        "$base/anime/${anime.id}-x"
                                    }
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, anime.title)
                                        putExtra(Intent.EXTRA_TEXT, "${anime.title}\n$shareUrl")
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(sendIntent, "Condividi anime"))
                                    }
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0x99000000)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "Condividi",
                                    tint = Color.White,
                                )
                            }

                            IconButton(
                                onClick = { onToggleNotification(anime) },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (isNotificationEnabled) cs.primary else Color(0x99000000)),
                            ) {
                                Icon(
                                    imageVector = if (isNotificationEnabled) {
                                        Icons.Rounded.NotificationsActive
                                    } else {
                                        Icons.Rounded.NotificationsOff
                                    },
                                    contentDescription = if (isNotificationEnabled) {
                                        "Disattiva notifiche episodi"
                                    } else {
                                        "Attiva notifiche episodi"
                                    },
                                    tint = if (isNotificationEnabled) cs.onPrimary else Color.White,
                                )
                            }

                            IconButton(
                                onClick = { onToggleFavorite(anime) },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (isFavorite) BadgeItaCoral else Color(0x99000000)),
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isFavorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                                    tint = Color.White,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        AsyncImage(
                            model = anime.displayImageUrl,
                            contentDescription = anime.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(104.dp)
                                .height(150.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(cs.surfaceContainerHigh),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = anime.title,
                                color = cs.onBackground,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BadgePill(
                                    text = if (anime.isDub) "ITA" else "SUB",
                                    backgroundColor = if (anime.isDub) BadgeItaCoral else Color(0xAD000000),
                                )
                                val topMeta = buildList {
                                    if (anime.type.isNotBlank()) add(anime.type)
                                    if (anime.status.isNotBlank()) add(anime.status)
                                    anime.score?.takeIf { it.isNotBlank() }?.let { add("★ $it") }
                                }.joinToString(" • ")
                                if (topMeta.isNotBlank()) {
                                    Text(
                                        text = topMeta,
                                        color = cs.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            val metaLine = buildList {
                                if (anime.season.isNotBlank() && anime.year != null) add("${anime.season} ${anime.year}")
                                else anime.year?.let { add(it.toString()) }
                                anime.runtimeMinutes?.let { add("$it min") }
                                if (anime.studios.isNotEmpty()) add(anime.studios.joinToString(", "))
                            }.joinToString(" • ")
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    color = cs.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Switch lingua SUB / ITA + Unified Action Row (Guarda/Riprendi + Tracker)
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (anime.hasSubVariant && anime.hasDubVariant) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp),
                        ) {
                            SegmentedButton(
                                selected = !anime.isDub,
                                onClick = { onSwitchLanguage(false) },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                            ) {
                                Text("SUB ITA", style = MaterialTheme.typography.labelLarge)
                            }
                            SegmentedButton(
                                selected = anime.isDub,
                                onClick = { onSwitchLanguage(true) },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                            ) {
                                Text("Doppiato ITA", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (resumeTarget != null) {
                            Button(
                                onClick = { onPlayEpisode(anime, state.episodes, resumeTarget.episodeIndex) },
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = resumeTarget.detailCtaLabel(),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        val ratingSuffix = historyEntry?.userRating?.let { " • ★$it" }.orEmpty()
                        val trackerLabel = if (effectiveStatus != null) {
                            "${effectiveStatus.label}$ratingSuffix"
                        } else {
                            "Aggiungi"
                        }
                        FilledTonalButton(
                            onClick = { showTrackerSheet = true },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .then(if (resumeTarget == null) Modifier.fillMaxWidth() else Modifier)
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = if (effectiveStatus != null) Icons.Rounded.CheckCircle else Icons.Rounded.BookmarkAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = trackerLabel,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }
                    }

                    val noteText = historyEntry?.personalNote.orEmpty()
                    val rwCount = historyEntry?.rewatchCount ?: 0
                    if (noteText.isNotBlank() || rwCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        val caption = buildList {
                            if (rwCount > 0) add("Rewatch ×$rwCount")
                            if (noteText.isNotBlank()) add("\"$noteText\"")
                        }.joinToString(" • ")
                        Text(
                            text = caption,
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTrackerSheet = true }
                                .padding(horizontal = 2.dp),
                        )
                    }
                }
            }

            // Card Prossima Stagione (visibile come callout solo a stagione completata; sempre in Stagioni & Correlati)
            state.nextSeason?.takeIf { historyEntry?.isCaughtUp == true }?.let { next ->
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = cs.primaryContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clickable { onOpenRelatedAnime(next) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = next.displayImageUrl,
                                contentDescription = next.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(68.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cs.surfaceContainerHigh),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = cs.onPrimaryContainer,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Stagione completata! Prosegui con:",
                                        color = cs.onPrimaryContainer,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = next.title,
                                    color = cs.onPrimaryContainer,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "Apri prossima stagione",
                                tint = cs.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            // Countdown prossimo episodio / nuova stagione annunciata via AniList (come TV Time / Suite TV)
            state.aniListSchedule?.let { schedule ->
                val nextAiring = schedule.nextAiring
                val nextCountdown = nextAiring?.let { AniListScheduleClient.formatNextEpisodeCountdown(it) }
                if (nextAiring != null && nextCountdown != null) {
                    item(key = "anilist_next_ep") {
                        val whenLabel = AniListScheduleClient.formatNextEpisodeDateTime(nextAiring)
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = cs.secondaryContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = cs.onSecondaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Prossimo episodio: $nextCountdown",
                                        color = cs.onSecondaryContainer,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "$whenLabel • fonte AniList",
                                        color = cs.onSecondaryContainer.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }

                val sequel = schedule.upcomingSequel
                val alreadyShownOnAnimeUnity = sequel != null &&
                    state.nextSeason != null &&
                    historyEntry?.isCaughtUp == true &&
                    state.nextSeason.anilistId == sequel.anilistId
                if (sequel != null && !alreadyShownOnAnimeUnity) {
                    item(key = "anilist_upcoming_sequel") {
                        val releaseText = AniListScheduleClient.formatSequelReleaseLabel(sequel)
                        val isMovie = sequel.format.equals("MOVIE", ignoreCase = true)
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = cs.tertiaryContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, "https://anilist.co/anime/${sequel.anilistId}".toUri())
                                        )
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Event,
                                    contentDescription = null,
                                    tint = cs.onTertiaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isMovie) "Film sequel annunciato" else "Nuova stagione annunciata",
                                        color = cs.onTertiaryContainer.copy(alpha = 0.85f),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = sequel.title,
                                        color = cs.onTertiaryContainer,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "$releaseText • AniList",
                                        color = cs.onTertiaryContainer.copy(alpha = 0.85f),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Apri su AniList",
                                    tint = cs.onTertiaryContainer.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Generi, Trama & Link Esterni (senza card pesante esterna; chip esterni uniformi)
            item {
                val hasSuiteTvApp = remember(context) { SuiteTvIntegration.isSuiteTvInstalled(context) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    if (anime.genres.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = if (anime.plot.isNotBlank()) 10.dp else 4.dp),
                        ) {
                            items(anime.genres) { genre ->
                                BadgePill(
                                    text = genre,
                                    backgroundColor = cs.surfaceContainerHigh,
                                    contentColor = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (anime.plot.isNotBlank()) {
                        Text(
                            text = anime.plot,
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (plotExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { plotExpanded = !plotExpanded },
                        )
                        Text(
                            text = if (plotExpanded) "Mostra meno" else "Leggi tutta la trama",
                            color = cs.primary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clickable { plotExpanded = !plotExpanded },
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AssistChip(
                            onClick = { onOpenSuiteTv(anime) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Tv,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = if (hasSuiteTvApp) "Suite TV" else "Suite TV Web",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                )
                            },
                            shape = CircleShape,
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = cs.surfaceContainer,
                                labelColor = cs.onSurface,
                                trailingIconContentColor = cs.onSurfaceVariant,
                            ),
                            border = null,
                        )
                        if (anime.anilistId > 0) {
                            AssistChip(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, "https://anilist.co/anime/${anime.anilistId}".toUri())
                                        )
                                    }
                                },
                                label = { Text("AniList", style = MaterialTheme.typography.labelMedium) },
                                trailingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(13.dp))
                                },
                                shape = CircleShape,
                                colors = AssistChipDefaults.assistChipColors(containerColor = cs.surfaceContainer),
                                border = null,
                            )
                        }
                        if (anime.malId > 0) {
                            AssistChip(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, "https://myanimelist.net/anime/${anime.malId}".toUri())
                                        )
                                    }
                                },
                                label = { Text("MyAnimeList", style = MaterialTheme.typography.labelMedium) },
                                trailingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(13.dp))
                                },
                                shape = CircleShape,
                                colors = AssistChipDefaults.assistChipColors(containerColor = cs.surfaceContainer),
                                border = null,
                            )
                        }
                    }
                }
            }

            // Carosello "Stagioni & Correlati"
            if (state.relatedAnimes.size > 1) {
                item {
                    Column(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                        Text(
                            text = "Stagioni & Correlati",
                            color = cs.onBackground,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(state.relatedAnimes, key = { "rel_${it.uniqueKey}" }) { rel ->
                                val isCurrent = rel.id == anime.id
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isCurrent) cs.primaryContainer else cs.surfaceContainer,
                                    ),
                                    border = if (isCurrent) BorderStroke(1.5.dp, cs.primary) else null,
                                    modifier = Modifier
                                        .width(126.dp)
                                        .clickable(enabled = !isCurrent) { onOpenRelatedAnime(rel) },
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(145.dp),
                                        ) {
                                            AsyncImage(
                                                model = rel.displayImageUrl,
                                                contentDescription = rel.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (isCurrent) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(6.dp),
                                                ) {
                                                    BadgePill(
                                                        text = "Attuale",
                                                        backgroundColor = cs.primary,
                                                        contentColor = cs.onPrimary,
                                                    )
                                                }
                                            }
                                        }
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            Text(
                                                text = rel.title,
                                                color = if (isCurrent) cs.onPrimaryContainer else cs.onSurface,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                lineHeight = 15.sp,
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = listOfNotNull(rel.year?.toString(), rel.type).joinToString(" • "),
                                                color = if (isCurrent) {
                                                    cs.onPrimaryContainer.copy(alpha = 0.8f)
                                                } else {
                                                    cs.onSurfaceVariant
                                                },
                                                fontSize = 10.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Header Episodi + Selettore Range + Azioni Tracker rapide
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Episodi (${state.episodes.size})",
                                color = cs.onBackground,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            if (state.episodes.isNotEmpty() && watchedInSeasonCount > 0) {
                                BadgePill(
                                    text = "$watchedInSeasonCount/${state.episodes.size} visti",
                                    backgroundColor = BadgeGreen.copy(alpha = 0.18f),
                                    contentColor = BadgeGreen,
                                )
                            }
                        }
                        if (state.episodes.isNotEmpty()) {
                            Box {
                                IconButton(
                                    onClick = { showEpisodesMenu = true },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Azioni tracker episodi",
                                        tint = cs.onSurfaceVariant,
                                    )
                                }
                                DropdownMenu(
                                    expanded = showEpisodesMenu,
                                    onDismissRequest = { showEpisodesMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Segna tutta la stagione vista", fontWeight = FontWeight.SemiBold) },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.DoneAll, contentDescription = null, tint = BadgeGreen)
                                        },
                                        onClick = {
                                            showEpisodesMenu = false
                                            onMarkAllSeasonWatched(anime, state.episodes)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Azzera episodi visti") },
                                        enabled = watchedInSeasonCount > 0 || (historyEntry?.episodesProgress?.isNotEmpty() == true),
                                        onClick = {
                                            showEpisodesMenu = false
                                            onClearWatchedEpisodes(anime)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (episodeChunks.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(episodeChunks) { idx, chunk ->
                                val label = "${chunk.first().number} - ${chunk.last().number}"
                                FilterChip(
                                    selected = idx == safeChunkIndex,
                                    onClick = { selectedRangeIndex = idx },
                                    label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                                    shape = CircleShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = cs.primaryContainer,
                                        selectedLabelColor = cs.onPrimaryContainer,
                                        containerColor = cs.surfaceContainer,
                                        labelColor = cs.onSurfaceVariant,
                                    ),
                                    border = null,
                                )
                            }
                        }
                    }
                }
            }

            when {
                state.isLoading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = cs.primary)
                        }
                    }
                }

                state.error != null && state.episodes.isEmpty() -> {
                    item {
                        ErrorRetryBox(message = state.error, onRetry = { onRetry(anime) })
                    }
                }

                state.episodes.isEmpty() -> {
                    item {
                        Text(
                            text = "Nessun episodio ancora disponibile per questa lingua.",
                            color = cs.onSurfaceVariant,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }

                else -> {
                    itemsIndexed(
                        items = visibleEpisodes,
                        key = { _, ep -> "${ep.videoId}_${ep.number}" },
                    ) { localIdx, episode ->
                        val globalIdx = chunkOffset + localIdx
                        val epProgress = historyEntry?.episodesProgress?.get(episode.number)
                        val dlEntry = downloadMap[episode.number]
                        EpisodeRow(
                            episode = episode,
                            progress = epProgress,
                            downloadEntry = dlEntry,
                            onPlay = { onPlayEpisode(anime, state.episodes, globalIdx) },
                            onToggleWatched = {
                                val currentlyWatched = epProgress?.completed == true
                                onToggleEpisodeWatched(anime, episode, !currentlyWatched, state.episodes)
                            },
                            onMarkWatchedUpToHere = {
                                onMarkEpisodesWatchedUpTo(anime, state.episodes, globalIdx)
                            },
                            onDownload = { onDownloadEpisode(anime, episode) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: EpisodeItem,
    progress: EpisodeProgress?,
    downloadEntry: DownloadEntry?,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit,
    onMarkWatchedUpToHere: () -> Unit,
    onDownload: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var rowMenuOpen by remember(episode.number) { mutableStateOf(false) }
    val isWatched = progress?.completed == true

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .clickable(onClick = onPlay),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(
                            if (isWatched) BadgeGreen.copy(alpha = 0.16f)
                            else cs.surfaceContainerHigh
                        )
                        .clickable(onClick = onToggleWatched),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isWatched) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = "Segna episodio come non visto",
                            tint = BadgeGreen,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Text(
                            text = episode.number,
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Episodio ${episode.number}",
                            color = cs.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (episode.isFiller) {
                            Spacer(Modifier.width(6.dp))
                            BadgePill(
                                text = "FILLER",
                                backgroundColor = cs.surfaceContainerHigh,
                                contentColor = cs.onSurfaceVariant,
                            )
                        }
                    }
                    val subtitle = buildList {
                        if (episode.runtimeSeconds > 0) add("${episode.runtimeSeconds / 60} min")
                        if (progress != null && !progress.completed && progress.positionMs > 0L) {
                            add("Riprendi ${formatTimeMs(progress.positionMs)}")
                        } else if (isWatched) {
                            add("Visto")
                        }
                        if (downloadEntry?.status == DownloadStatus.COMPLETED) {
                            add("Offline")
                        }
                    }.joinToString(" • ")

                    if (subtitle.isNotBlank()) {
                        Text(text = subtitle, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }

                when (downloadEntry?.status) {
                    DownloadStatus.COMPLETED -> {
                        Icon(
                            Icons.Rounded.DownloadDone,
                            contentDescription = "Scaricato offline",
                            tint = BadgeGreen,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(20.dp),
                        )
                    }

                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                        Box(
                            modifier = Modifier.size(34.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                progress = { downloadEntry.progressFraction.coerceAtLeast(0.08f) },
                                color = cs.primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    else -> {
                        IconButton(onClick = onDownload, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = "Scarica episodio",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = { rowMenuOpen = true },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "Opzioni episodio",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = rowMenuOpen,
                        onDismissRequest = { rowMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (isWatched) "Segna come non visto" else "Segna come visto") },
                            onClick = {
                                rowMenuOpen = false
                                onToggleWatched()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Segna visti fino a Ep. ${episode.number}", fontWeight = FontWeight.SemiBold) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DoneAll, contentDescription = null, tint = BadgeGreen)
                            },
                            onClick = {
                                rowMenuOpen = false
                                onMarkWatchedUpToHere()
                            },
                        )
                    }
                }
            }

            if (progress != null && progress.fraction > 0f && !progress.completed) {
                Spacer(Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = cs.primary,
                    trackColor = cs.surfaceContainerHigh,
                )
            }
        }
    }
}
