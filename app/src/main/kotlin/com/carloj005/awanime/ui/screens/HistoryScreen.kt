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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.formatTimeMs
import com.carloj005.awanime.data.network.SearchUtils
import com.carloj005.awanime.data.storage.TrackedNotificationsRepository
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.theme.BadgeGreen
import com.carloj005.awanime.ui.theme.BadgeItaCoral
import com.carloj005.awanime.ui.theme.BadgeSubBlue
import com.carloj005.awanime.ui.theme.StarAmber

@Composable
fun HistoryScreen(
    history: List<WatchHistoryEntry>,
    favorites: List<AnimeItem>,
    favoriteKeys: Set<String>,
    watchingKeys: Set<String>,
    notifPrefs: TrackedNotificationPrefs,
    selectedSection: Int,
    onSelectSection: (Int) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onResume: (WatchHistoryEntry) -> Unit,
    onOpenDetail: (AnimeItem) -> Unit,
    onToggleNotification: (AnimeItem) -> Unit,
    onOpenSuiteTv: (AnimeItem) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val trimmedQuery = searchQuery.trim()
    val isSearching = trimmedQuery.isNotEmpty()

    val filteredHistory = remember(history, trimmedQuery) {
        SearchUtils.filterLibraryItems(history, trimmedQuery) { it.anime }
    }
    val filteredFavorites = remember(favorites, trimmedQuery) {
        SearchUtils.filterLibraryItems(favorites, trimmedQuery) { it }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .padding(top = 12.dp),
    ) {
        Text(
            text = "La mia Libreria",
            color = cs.onBackground,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (history.isNotEmpty() || favorites.isNotEmpty() || searchQuery.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = "Cerca nella libreria (titolo, sigla, genere)...",
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.primary)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Pulisci ricerca",
                                tint = cs.onSurfaceVariant,
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = cs.surfaceContainerHigh,
                    unfocusedContainerColor = cs.surfaceContainer,
                    focusedBorderColor = cs.primary,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = cs.onSurface,
                    unfocusedTextColor = cs.onSurface,
                    cursorColor = cs.primary,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { keyboard?.hide() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            SegmentedButton(
                selected = selectedSection == 0,
                onClick = { onSelectSection(0) },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) {
                Text(
                    text = "Cronologia (${filteredHistory.size})",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            SegmentedButton(
                selected = selectedSection == 1,
                onClick = { onSelectSection(1) },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) {
                Text(
                    text = "Preferiti (${filteredFavorites.size})",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (selectedSection == 0) {
            when {
                history.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(60.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("Nessun anime nella cronologia", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text("Gli episodi che guardi appariranno qui", color = cs.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                }

                isSearching && filteredHistory.isEmpty() -> {
                    LibraryEmptySearchBox(
                        query = trimmedQuery,
                        sectionName = "Cronologia",
                        otherSectionName = "Preferiti",
                        otherSectionCount = filteredFavorites.size,
                        onSwitchSection = { onSelectSection(1) },
                        onClearSearch = { onSearchQueryChange("") },
                    )
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filteredHistory, key = { it.uniqueKey }) { entry ->
                            val notifOn = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = entry.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            )
                            HistoryCard(
                                entry = entry,
                                isNotificationEnabled = notifOn,
                                onResume = {
                                    keyboard?.hide()
                                    onResume(entry)
                                },
                                onOpenDetail = {
                                    keyboard?.hide()
                                    onOpenDetail(entry.anime)
                                },
                                onToggleNotification = { onToggleNotification(entry.anime) },
                                onOpenSuiteTv = { onOpenSuiteTv(entry.anime) },
                                onRemove = { onRemoveHistory(entry.uniqueKey) },
                            )
                        }
                    }
                }
            }
        } else {
            when {
                favorites.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(60.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("Nessun anime nei preferiti", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text("Tocca il cuore nella scheda di un anime per aggiungerlo", color = cs.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                }

                isSearching && filteredFavorites.isEmpty() -> {
                    LibraryEmptySearchBox(
                        query = trimmedQuery,
                        sectionName = "Preferiti",
                        otherSectionName = "Cronologia",
                        otherSectionCount = filteredHistory.size,
                        onSwitchSection = { onSelectSection(0) },
                        onClearSearch = { onSearchQueryChange("") },
                    )
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filteredFavorites, key = { "fav_${it.uniqueKey}" }) { anime ->
                            val notifOn = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = anime.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            )
                            FavoriteCard(
                                anime = anime,
                                isNotificationEnabled = notifOn,
                                onOpenDetail = {
                                    keyboard?.hide()
                                    onOpenDetail(anime)
                                },
                                onToggleNotification = { onToggleNotification(anime) },
                                onOpenSuiteTv = { onOpenSuiteTv(anime) },
                                onRemove = { onRemoveFavorite(anime.uniqueKey) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryEmptySearchBox(
    query: String,
    sectionName: String,
    otherSectionName: String,
    otherSectionCount: Int,
    onSwitchSection: () -> Unit,
    onClearSearch: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Nessun risultato in $sectionName per \"$query\"",
                color = cs.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (otherSectionCount > 0) {
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onSwitchSection, shape = CircleShape) {
                    Text(
                        text = "Vedi $otherSectionCount in $otherSectionName",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onClearSearch) {
                Text("Pulisci ricerca", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FavoriteCard(
    anime: AnimeItem,
    isNotificationEnabled: Boolean,
    onOpenDetail: () -> Unit,
    onToggleNotification: () -> Unit,
    onOpenSuiteTv: () -> Unit,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = anime.displayImageUrl,
                contentDescription = anime.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(70.dp)
                    .height(100.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.surfaceContainerHigh),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = anime.title,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgePill(
                        text = if (anime.isDub) "ITA" else "SUB",
                        backgroundColor = if (anime.isDub) BadgeItaCoral else BadgeSubBlue,
                    )
                    BadgePill(
                        text = anime.status,
                        backgroundColor = cs.surfaceContainerHigh,
                        contentColor = cs.onSurfaceVariant,
                    )
                    anime.score?.let { sc ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = StarAmber, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(sc, color = cs.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = onToggleNotification,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = if (isNotificationEnabled) {
                                Icons.Rounded.NotificationsActive
                            } else {
                                Icons.Rounded.NotificationsOff
                            },
                            contentDescription = if (isNotificationEnabled) {
                                "Disattiva notifiche"
                            } else {
                                "Attiva notifiche"
                            },
                            tint = if (isNotificationEnabled) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onOpenSuiteTv,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tv,
                            contentDescription = "Apri su Suite TV",
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Rimuovi dai preferiti",
                    tint = cs.error,
                )
            }
        }
    }
}

@Composable
private fun HistoryCard(
    entry: WatchHistoryEntry,
    isNotificationEnabled: Boolean,
    onResume: () -> Unit,
    onOpenDetail: () -> Unit,
    onToggleNotification: () -> Unit,
    onOpenSuiteTv: () -> Unit,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = entry.anime.displayImageUrl,
                contentDescription = entry.anime.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(74.dp)
                    .height(106.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.surfaceContainerHigh),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.anime.title,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Rimuovi",
                            tint = cs.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgePill(
                        text = if (entry.anime.isDub) "ITA" else "SUB",
                        backgroundColor = if (entry.anime.isDub) BadgeItaCoral else BadgeSubBlue,
                    )
                    val epLabel = if (entry.completed) {
                        "Ep. ${entry.currentEpisodeNum} completato"
                    } else {
                        "Ep. ${entry.currentEpisodeNum} • ${formatTimeMs(entry.progressMs)}" +
                            if (entry.durationMs > 0L) " / ${formatTimeMs(entry.durationMs)}" else ""
                    }
                    Text(text = epLabel, color = cs.onSurfaceVariant, fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { entry.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                    color = if (entry.completed) BadgeGreen else cs.primary,
                    trackColor = cs.surfaceContainerHigh,
                )
                Spacer(Modifier.height(10.dp))
                val hasNextEpisode = !entry.isCaughtUp
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onResume,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        shape = CircleShape,
                        modifier = Modifier.height(36.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when {
                                !entry.completed -> "Riprendi"
                                hasNextEpisode -> "Prossimo ep."
                                else -> "Riguarda Ep. ${entry.currentEpisodeNum}"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onToggleNotification,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (isNotificationEnabled) {
                                Icons.Rounded.NotificationsActive
                            } else {
                                Icons.Rounded.NotificationsOff
                            },
                            contentDescription = if (isNotificationEnabled) {
                                "Disattiva notifiche"
                            } else {
                                "Attiva notifiche"
                            },
                            tint = if (isNotificationEnabled) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onOpenSuiteTv,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tv,
                            contentDescription = "Segna su Suite TV",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
