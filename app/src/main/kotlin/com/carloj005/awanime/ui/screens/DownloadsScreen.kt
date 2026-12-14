package com.carloj005.awanime.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.model.DownloadEntry
import com.carloj005.awanime.data.model.DownloadStatus
import com.carloj005.awanime.data.model.formatBytes
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.theme.BadgeGreen
import com.carloj005.awanime.ui.theme.BadgeItaCoral
import com.carloj005.awanime.ui.theme.BadgeSubBlue

private enum class DownloadsFilter(val label: String) {
    ALL("Tutti"),
    ACTIVE("In corso"),
    COMPLETED("Completati"),
}

private data class DownloadSeriesGroup(
    val groupKey: String,
    val animeTitle: String,
    val posterUrl: String?,
    val isDub: Boolean,
    val entries: List<DownloadEntry>,
    val storedBytes: Long,
    val hasActive: Boolean,
    val latestUpdateMs: Long,
)

@Composable
fun DownloadsScreen(
    downloads: List<DownloadEntry>,
    onPlayOffline: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var selectedFilterName by rememberSaveable { mutableStateOf(DownloadsFilter.ALL.name) }
    val selectedFilter = runCatching { DownloadsFilter.valueOf(selectedFilterName) }
        .getOrDefault(DownloadsFilter.ALL)

    val totalStored = remember(downloads) {
        downloads
            .filter { it.status == DownloadStatus.COMPLETED }
            .sumOf { it.totalBytes }
    }
    val hasActive = remember(downloads) {
        downloads.any { it.status != DownloadStatus.COMPLETED }
    }
    val hasCompleted = remember(downloads) {
        downloads.any { it.status == DownloadStatus.COMPLETED }
    }

    val filteredDownloads = remember(downloads, selectedFilter) {
        when (selectedFilter) {
            DownloadsFilter.ALL -> downloads
            DownloadsFilter.ACTIVE -> downloads.filter { it.status != DownloadStatus.COMPLETED }
            DownloadsFilter.COMPLETED -> downloads.filter { it.status == DownloadStatus.COMPLETED }
        }
    }

    val seriesGroups = remember(filteredDownloads) {
        filteredDownloads
            .groupBy { "${it.animeId}_${if (it.isDub) "ita" else "sub"}" }
            .map { (groupKey, items) ->
                val sortedEps = items.sortedWith(
                    compareBy<DownloadEntry> { it.episodeNum.toDoubleOrNull() ?: Double.MAX_VALUE }
                        .thenBy { it.episodeNum },
                )
                val first = sortedEps.first()
                DownloadSeriesGroup(
                    groupKey = groupKey,
                    animeTitle = first.animeTitle,
                    posterUrl = items.firstOrNull { !it.posterUrl.isNullOrBlank() }?.posterUrl,
                    isDub = first.isDub,
                    entries = sortedEps,
                    storedBytes = items.filter { it.status == DownloadStatus.COMPLETED }.sumOf { it.totalBytes },
                    hasActive = items.any {
                        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                    },
                    latestUpdateMs = items.maxOfOrNull { it.updatedAt } ?: 0L,
                )
            }
            .sortedWith(
                compareByDescending<DownloadSeriesGroup> { it.hasActive }
                    .thenByDescending { it.latestUpdateMs },
            )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .padding(top = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Download Offline",
                color = cs.onBackground,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            if (totalStored > 0L) {
                BadgePill(
                    text = formatBytes(totalStored),
                    backgroundColor = cs.secondaryContainer,
                    contentColor = cs.onSecondaryContainer,
                )
            }
        }

        if (downloads.isNotEmpty() && hasActive && hasCompleted) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
            ) {
                items(DownloadsFilter.entries) { filter ->
                    val selected = selectedFilter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { selectedFilterName = filter.name },
                        label = {
                            Text(
                                text = filter.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.primaryContainer,
                            selectedLabelColor = cs.onPrimaryContainer,
                            containerColor = cs.surfaceContainerLow,
                            labelColor = cs.onSurfaceVariant,
                        ),
                        border = null,
                    )
                }
            }
        }

        if (seriesGroups.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Downloading,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (downloads.isEmpty()) {
                            "Nessun episodio scaricato"
                        } else {
                            "Nessun download in questa sezione"
                        },
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (downloads.isEmpty()) {
                            "Apri un anime e tocca l'icona download accanto a un episodio"
                        } else {
                            "Cambia filtro per vedere tutti gli episodi"
                        },
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(seriesGroups, key = { it.groupKey }) { group ->
                    DownloadSeriesCard(
                        group = group,
                        onPlay = onPlayOffline,
                        onRetry = onRetry,
                        onCancel = onCancel,
                        onDelete = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadSeriesCard(
    group: DownloadSeriesGroup,
    onPlay: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val epCountLabel = if (group.entries.size == 1) "1 episodio" else "${group.entries.size} episodi"
    val summaryMeta = buildList {
        add(epCountLabel)
        if (group.storedBytes > 0L) add(formatBytes(group.storedBytes))
    }.joinToString(" • ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = group.posterUrl,
                    contentDescription = group.animeTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(48.dp)
                        .height(68.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(cs.surfaceContainerHigh),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.animeTitle,
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BadgePill(
                            text = if (group.isDub) "ITA" else "SUB",
                            backgroundColor = if (group.isDub) BadgeItaCoral else BadgeSubBlue,
                        )
                        Text(
                            text = summaryMeta,
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            group.entries.forEach { entry ->
                HorizontalDivider(
                    color = cs.outlineVariant.copy(alpha = 0.35f),
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                DownloadEpisodeRow(
                    entry = entry,
                    onPlay = { onPlay(entry) },
                    onRetry = { onRetry(entry) },
                    onCancel = { onCancel(entry.key) },
                    onDelete = { onDelete(entry.key) },
                )
            }
        }
    }
}

@Composable
private fun DownloadEpisodeRow(
    entry: DownloadEntry,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = entry.status == DownloadStatus.COMPLETED, onClick = onPlay)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Episodio ${entry.episodeNum}",
                color = cs.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))

            when (entry.status) {
                DownloadStatus.QUEUED -> {
                    Text("In coda...", color = cs.onSurfaceVariant, fontSize = 12.sp)
                }

                DownloadStatus.DOWNLOADING -> {
                    val sizeText = if (entry.totalBytes > 0L) {
                        "${formatBytes(entry.bytesDownloaded)} / ${formatBytes(entry.totalBytes)} (${(entry.progressFraction * 100).toInt()}%)"
                    } else {
                        formatBytes(entry.bytesDownloaded)
                    }
                    Text(sizeText, color = cs.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(5.dp))
                    LinearProgressIndicator(
                        progress = { entry.progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = cs.primary,
                        trackColor = cs.surfaceContainerHigh,
                    )
                }

                DownloadStatus.COMPLETED -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = BadgeGreen,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Offline • ${formatBytes(entry.totalBytes)}",
                            color = BadgeGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                DownloadStatus.FAILED -> {
                    Text(
                        text = entry.errorMessage ?: "Download fallito",
                        color = cs.error,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        when (entry.status) {
            DownloadStatus.COMPLETED -> {
                FilledTonalIconButton(
                    onClick = onPlay,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Guarda offline",
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Elimina",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            DownloadStatus.FAILED -> {
                FilledTonalIconButton(
                    onClick = onRetry,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Riprova",
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Elimina",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Annulla",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
