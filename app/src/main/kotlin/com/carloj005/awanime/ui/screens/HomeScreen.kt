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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.DiscoveredSequel
import com.carloj005.awanime.data.model.LatestFilter
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.ui.HomeUiState
import com.carloj005.awanime.ui.components.AnimePosterCard
import com.carloj005.awanime.ui.components.ContinueWatchingCard
import com.carloj005.awanime.ui.components.ErrorRetryBox
import com.carloj005.awanime.ui.components.HeroCarouselSection
import com.carloj005.awanime.ui.components.LoadingPlaceholderBox
import com.carloj005.awanime.ui.components.ProfileAvatarView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    history: List<WatchHistoryEntry>,
    favorites: List<AnimeItem>,
    discoveredSequels: List<DiscoveredSequel>,
    hasUpdateAvailable: Boolean,
    onSelectFilter: (LatestFilter) -> Unit,
    onRefresh: () -> Unit,
    onPickRandomAnime: () -> Unit,
    onDismissSequel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onAnimeClick: (AnimeItem) -> Unit,
    onQuickWatch: (AnimeItem) -> Unit,
    onResumeHistory: (WatchHistoryEntry) -> Unit,
    modifier: Modifier = Modifier,
    userProfile: UserProfile = UserProfile(),
    cloudPhotoUrl: String? = null,
    onOpenProfile: () -> Unit = {},
    onOpenFavoritesLibrary: () -> Unit = {},
    onDismissHistory: (String) -> Unit = {},
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val cs = MaterialTheme.colorScheme
    val continueWatching = remember(history) {
        history
            .filter { it.shouldShowInContinueWatching }
            .sortedByDescending { it.continueWatchingSortKey }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Clean Material 3 Top Bar (domain moved to Settings, refresh handled by PullToRefresh)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayCircle,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "AW Anime",
                color = cs.onBackground,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(
                onClick = onPickRandomAnime,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(Icons.Rounded.Casino, contentDescription = "Scegli un anime casuale", modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onOpenProfile),
            ) {
                ProfileAvatarView(
                    avatarUrl = userProfile.avatarUrl ?: cloudPhotoUrl,
                    preset = userProfile.avatarPreset,
                    displayName = userProfile.displayName,
                    size = 36.dp,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(38.dp),
            ) {
                if (hasUpdateAvailable) {
                    BadgedBox(badge = { Badge(containerColor = cs.error) }) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Impostazioni", modifier = Modifier.size(20.dp))
                    }
                } else {
                    Icon(Icons.Rounded.Settings, contentDescription = "Impostazioni", modifier = Modifier.size(20.dp))
                }
            }
        }

        when {
            state.isLoading && state.items.isEmpty() -> {
                LoadingPlaceholderBox(text = "Caricamento catalogo...")
            }

            state.error != null && state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ErrorRetryBox(message = state.error, onRetry = onRefresh)
                }
            }

            else -> {
                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        // Single canonical banner for newly discovered sequels
                        if (discoveredSequels.isNotEmpty()) {
                            val topSequel = discoveredSequels.first()
                            item(span = { GridItemSpan(2) }) {
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = cs.tertiaryContainer),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onAnimeClick(topSequel.newSeason) },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = cs.onTertiaryContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Nuova stagione salvata in Libreria",
                                                color = cs.onTertiaryContainer,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                            Text(
                                                text = topSequel.newSeason.title,
                                                color = cs.onTertiaryContainer,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDismissSequel(topSequel.newSeason.uniqueKey) },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Chiudi",
                                                tint = cs.onTertiaryContainer,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Hero Carousel always anchored cleanly at top of Home
                        if (state.heroCarousel.isNotEmpty()) {
                            item(span = { GridItemSpan(2) }) {
                                HeroCarouselSection(
                                    animes = state.heroCarousel,
                                    onWatchNow = onQuickWatch,
                                    onOpenDetail = onAnimeClick,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                        }

                        // Continue Watching row
                        if (continueWatching.isNotEmpty()) {
                            item(span = { GridItemSpan(2) }) {
                                Column {
                                    Text(
                                        text = "Continua a guardare",
                                        color = cs.onBackground,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(bottom = 10.dp),
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        items(continueWatching.take(20), key = { it.uniqueKey }) { entry ->
                                            ContinueWatchingCard(
                                                entry = entry,
                                                onResume = { onResumeHistory(entry) },
                                                onOpenDetail = { onAnimeClick(entry.anime) },
                                                onDismiss = { onDismissHistory(entry.uniqueKey) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Compact Favorites strip with quick link to Libreria -> Preferiti
                        if (favorites.isNotEmpty()) {
                            item(span = { GridItemSpan(2) }) {
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 6.dp),
                                    ) {
                                        Text(
                                            text = "I tuoi Preferiti",
                                            color = cs.onBackground,
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            onClick = onOpenFavoritesLibrary,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        ) {
                                            Text("Vedi tutti", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        items(favorites.take(10), key = { "fav_${it.uniqueKey}" }) { fav ->
                                            AnimePosterCard(
                                                anime = fav,
                                                onClick = { onAnimeClick(fav) },
                                                modifier = Modifier.width(126.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Catalog header + inline filter chips directly above the grid they filter
                        item(span = { GridItemSpan(2) }) {
                            Column(modifier = Modifier.padding(top = 4.dp)) {
                                val headerText = when (state.selectedFilter) {
                                    LatestFilter.TRENDING -> "Top Anime in Tendenza"
                                    LatestFilter.DUB -> "Ultimi Episodi ITA"
                                    LatestFilter.SUB -> "Ultimi Episodi SUB"
                                    LatestFilter.ALL -> "Ultimi Episodi Usciti"
                                }
                                Text(
                                    text = headerText,
                                    color = cs.onBackground,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(LatestFilter.entries) { filter ->
                                        val selected = state.selectedFilter == filter
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onSelectFilter(filter) },
                                            label = {
                                                Text(
                                                    text = filter.label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                )
                                            },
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

                        items(
                            items = state.items,
                            key = { "${it.uniqueKey}_${it.latestVideoId ?: it.latestEpisodeNum ?: ""}" },
                        ) { anime ->
                            AnimePosterCard(
                                anime = anime,
                                onClick = { onAnimeClick(anime) },
                            )
                        }
                    }
                }
            }
        }
    }
}
