package com.carloj005.awanime.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.integrations.SuiteTvIntegration
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.TrackedNotificationPrefs
import com.carloj005.awanime.data.model.TrackerItem
import com.carloj005.awanime.data.model.TrackerSortOrder
import com.carloj005.awanime.data.model.TrackerStats
import com.carloj005.awanime.data.model.TrackerStatus
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.model.WatchHistoryEntry
import com.carloj005.awanime.data.model.buildTrackerItems
import com.carloj005.awanime.data.model.computeProfileExtendedStats
import com.carloj005.awanime.data.model.computeTrackerStats
import com.carloj005.awanime.data.model.formatTimeMs
import com.carloj005.awanime.data.network.SearchUtils
import com.carloj005.awanime.data.storage.TrackedNotificationsRepository
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.components.LibraryCloudSyncQuickSheet
import com.carloj005.awanime.ui.components.ProfileDnaAndBadgesCard
import com.carloj005.awanime.ui.components.ProfileEditBottomSheet
import com.carloj005.awanime.ui.components.ProfileHeroHeaderCard
import com.carloj005.awanime.ui.components.ProfileShowcaseRow
import com.carloj005.awanime.ui.components.ShowcasePickerBottomSheet
import com.carloj005.awanime.ui.theme.BadgeGreen
import com.carloj005.awanime.ui.theme.BadgeItaCoral
import com.carloj005.awanime.ui.theme.BadgeSubBlue
import com.carloj005.awanime.ui.theme.StarAmber
import java.util.Locale

private data class FranchiseTrackerGroup(
    val franchiseKey: String,
    val displayTitle: String,
    val seasons: List<TrackerItem>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
    history: List<WatchHistoryEntry>,
    favorites: List<AnimeItem>,
    favoriteKeys: Set<String>,
    watchingKeys: Set<String>,
    notifPrefs: TrackedNotificationPrefs,
    selectedStatus: TrackerStatus?,
    onSelectStatus: (TrackerStatus?) -> Unit,
    favoritesOnly: Boolean,
    onToggleFavoritesOnly: () -> Unit,
    groupByFranchise: Boolean,
    onToggleGroupByFranchise: () -> Unit,
    sortOrder: TrackerSortOrder,
    onSortOrderChange: (TrackerSortOrder) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onResume: (WatchHistoryEntry) -> Unit,
    onOpenDetail: (AnimeItem) -> Unit,
    onIncrementEpisode: (AnimeItem) -> Unit,
    onSetStatus: (AnimeItem, TrackerStatus?) -> Unit,
    onSaveMetadata: (AnimeItem, Int?, Int, String) -> Unit,
    onToggleFavorite: (AnimeItem) -> Unit,
    onToggleNotification: (AnimeItem) -> Unit,
    onRemoveFromTracker: (String) -> Unit,
    userProfile: UserProfile = UserProfile(),
    hasUpdateAvailable: Boolean = false,
    onSaveProfile: (String, String, String, AvatarPreset, String?, String?, FavoriteCharacterInfo?) -> Unit = { _, _, _, _, _, _, _ -> },
    onPickGalleryAvatar: (Uri, (String?) -> Unit) -> Unit = { _, cb -> cb(null) },
    onSaveShowcaseKeys: (List<String>) -> Unit = {},
    onShareProfileCard: (TrackerStats, com.carloj005.awanime.data.model.ProfileExtendedStats) -> Unit = { _, _ -> },
    cloudState: CloudAccountUiState = CloudAccountUiState(),
    onSignInGoogle: () -> Unit = {},
    onSignInEmail: (String, String) -> Unit = { _, _ -> },
    onSignUpEmail: (String, String, String) -> Unit = { _, _, _ -> },
    onResetPassword: (String) -> Unit = {},
    onSyncCloudNow: () -> Unit = {},
    onOpenAccountSettings: () -> Unit = {},
    onClearCloudError: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val trimmedQuery = searchQuery.trim()
    val isSearching = trimmedQuery.isNotEmpty()

    var editingItem by remember { mutableStateOf<TrackerItem?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var expandedFranchises by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showCloudSyncSheet by remember { mutableStateOf(false) }
    var showProfileEditSheet by remember { mutableStateOf(false) }
    var showShowcasePicker by remember { mutableStateOf(false) }
    var statsDnaExpanded by remember { mutableStateOf(false) }

    val allTrackerItems = remember(history, favorites) {
        buildTrackerItems(history = history, favorites = favorites)
    }
    val stats = remember(allTrackerItems) {
        computeTrackerStats(allTrackerItems)
    }
    val extendedStats = remember(allTrackerItems, userProfile, stats) {
        computeProfileExtendedStats(allTrackerItems, userProfile, stats)
    }
    val searchFilteredItems = remember(allTrackerItems, trimmedQuery) {
        SearchUtils.filterLibraryItems(
            items = allTrackerItems,
            rawQuery = trimmedQuery,
            extraTextSelector = { "${it.entry.personalNote} ${it.status.label}" },
        ) { it.anime }
    }
    val favoriteMatchCount = remember(searchFilteredItems) {
        searchFilteredItems.count { it.isFavorite }
    }
    val baseFilteredItems = remember(searchFilteredItems, favoritesOnly) {
        if (favoritesOnly) searchFilteredItems.filter { it.isFavorite } else searchFilteredItems
    }
    val countsByStatus = remember(baseFilteredItems) {
        TrackerStatus.entries.associateWith { st -> baseFilteredItems.count { it.status == st } }
    }
    val visibleItems = remember(baseFilteredItems, selectedStatus, sortOrder) {
        val scoped = if (selectedStatus != null) {
            baseFilteredItems.filter { it.status == selectedStatus }
        } else {
            baseFilteredItems
        }
        sortTrackerItems(scoped, sortOrder)
    }
    val franchiseGroups = remember(visibleItems, groupByFranchise) {
        if (!groupByFranchise) emptyList() else groupTrackerItemsByFranchise(visibleItems)
    }

    if (showCloudSyncSheet) {
        LibraryCloudSyncQuickSheet(
            cloudState = cloudState,
            onDismiss = { showCloudSyncSheet = false },
            onSignInGoogle = onSignInGoogle,
            onSignInEmail = onSignInEmail,
            onSignUpEmail = onSignUpEmail,
            onResetPassword = onResetPassword,
            onSyncNow = onSyncCloudNow,
            onOpenAccountSettings = onOpenAccountSettings,
            onClearError = onClearCloudError,
        )
    }

    if (showProfileEditSheet) {
        ProfileEditBottomSheet(
            profile = userProfile,
            cloudPhotoUrl = cloudState.user?.photoUrl,
            libraryAnime = remember(allTrackerItems) { allTrackerItems.map { it.anime } },
            onDismiss = { showProfileEditSheet = false },
            onPickGalleryAvatar = onPickGalleryAvatar,
            onSave = { name, handle, bio, preset, avatarUrl, bannerUrl, favChar ->
                onSaveProfile(name, handle, bio, preset, avatarUrl, bannerUrl, favChar)
                showProfileEditSheet = false
            },
        )
    }

    if (showShowcasePicker) {
        ShowcasePickerBottomSheet(
            allItems = allTrackerItems,
            initialKeys = userProfile.showcaseAnimeKeys,
            onDismiss = { showShowcasePicker = false },
            onSave = { keys ->
                onSaveShowcaseKeys(keys)
                showShowcasePicker = false
            },
        )
    }

    editingItem?.let { item ->
        TrackerEditBottomSheet(
            anime = item.anime,
            currentStatus = item.status,
            currentRating = item.entry.userRating,
            currentRewatchCount = item.entry.rewatchCount,
            currentNote = item.entry.personalNote,
            onDismiss = { editingItem = null },
            onSave = { newStatus, newRating, newRewatch, newNote ->
                if (newStatus != item.status) {
                    onSetStatus(item.anime, newStatus)
                }
                onSaveMetadata(item.anime, newRating, newRewatch, newNote)
                editingItem = null
            },
            onRemove = {
                onRemoveFromTracker(item.uniqueKey)
                editingItem = null
            },
        )
    }

    val bannerFallback = remember(extendedStats, allTrackerItems) {
        extendedStats.showcaseItems.firstOrNull()?.anime?.displayBannerUrl
            ?: allTrackerItems.firstOrNull()?.anime?.displayBannerUrl
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        if (!isSearching) {
            item(key = "profile_hero") {
                ProfileHeroHeaderCard(
                    profile = userProfile,
                    cloudState = cloudState,
                    hasUpdateAvailable = hasUpdateAvailable,
                    bannerFallbackUrl = bannerFallback,
                    totalAnimeCount = allTrackerItems.size,
                    onEditProfile = { showProfileEditSheet = true },
                    onOpenCloudSheet = { showCloudSyncSheet = true },
                    onShareProfileCard = { onShareProfileCard(stats, extendedStats) },
                    onOpenSettings = onOpenAccountSettings,
                )
            }

            if (extendedStats.showcaseItems.isNotEmpty()) {
                item(key = "profile_showcase") {
                    ProfileShowcaseRow(
                        showcaseItems = extendedStats.showcaseItems,
                        isAutoSuggested = extendedStats.isAutoSuggestedShowcase,
                        onEditShowcase = { showShowcasePicker = true },
                        onOpenAnime = {
                            keyboard?.hide()
                            onOpenDetail(it)
                        },
                    )
                }
            }

            item(key = "profile_stats_dna") {
                ProfileDnaAndBadgesCard(
                    stats = stats,
                    extendedStats = extendedStats,
                    expanded = statsDnaExpanded,
                    onToggleExpanded = { statsDnaExpanded = !statsDnaExpanded },
                )
            }
        }

        if (allTrackerItems.isNotEmpty() || searchQuery.isNotEmpty()) {
            stickyHeader(key = "library_sticky_controls") {
                Surface(
                    color = cs.background,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 2.dp),
                        ) {
                            Text(
                                text = "La mia Libreria",
                                color = cs.onBackground,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            BadgePill(
                                text = "${visibleItems.size} / ${allTrackerItems.size}",
                                backgroundColor = cs.surfaceContainerHigh,
                                contentColor = cs.onSurfaceVariant,
                            )
                        }

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = {
                                Text(
                                    text = "Cerca in libreria (titolo, sigla, genere, nota)...",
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
                            modifier = Modifier.fillMaxWidth(),
                        )

                        // Row 1: 5 Tracker status lists + Tutti
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            items(TrackerStatus.entries) { st ->
                                val count = countsByStatus[st] ?: 0
                                val selected = selectedStatus == st
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectStatus(st) },
                                    label = {
                                        Text(
                                            text = "${st.label} ($count)",
                                            fontSize = 12.sp,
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
                            item {
                                val selected = selectedStatus == null
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectStatus(null) },
                                    label = {
                                        Text(
                                            text = "Tutti (${baseFilteredItems.size})",
                                            fontSize = 12.sp,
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

                        // Row 2: Preferiti filter, Raggruppa stagioni toggle, Sort order menu
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = favoritesOnly,
                                    onClick = onToggleFavoritesOnly,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (favoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = null,
                                            tint = if (favoritesOnly) BadgeItaCoral else cs.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "Preferiti ($favoriteMatchCount)",
                                            fontSize = 11.sp,
                                            fontWeight = if (favoritesOnly) FontWeight.Bold else FontWeight.Medium,
                                        )
                                    },
                                    shape = CircleShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = cs.secondaryContainer,
                                        selectedLabelColor = cs.onSecondaryContainer,
                                        containerColor = cs.surfaceContainerLow,
                                        labelColor = cs.onSurfaceVariant,
                                    ),
                                    border = null,
                                )
                            }
                            item {
                                FilterChip(
                                    selected = groupByFranchise,
                                    onClick = onToggleGroupByFranchise,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Layers,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "Raggruppa stagioni",
                                            fontSize = 11.sp,
                                            fontWeight = if (groupByFranchise) FontWeight.Bold else FontWeight.Medium,
                                        )
                                    },
                                    shape = CircleShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = cs.secondaryContainer,
                                        selectedLabelColor = cs.onSecondaryContainer,
                                        containerColor = cs.surfaceContainerLow,
                                        labelColor = cs.onSurfaceVariant,
                                    ),
                                    border = null,
                                )
                            }
                            item {
                                Box {
                                    FilterChip(
                                        selected = sortOrder != TrackerSortOrder.RECENT,
                                        onClick = { sortMenuExpanded = true },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = sortOrder.label,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        },
                                        shape = CircleShape,
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = cs.tertiaryContainer,
                                            selectedLabelColor = cs.onTertiaryContainer,
                                            containerColor = cs.surfaceContainerLow,
                                            labelColor = cs.onSurfaceVariant,
                                        ),
                                        border = null,
                                    )
                                    DropdownMenu(
                                        expanded = sortMenuExpanded,
                                        onDismissRequest = { sortMenuExpanded = false },
                                    ) {
                                        TrackerSortOrder.entries.forEach { order ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = order.label,
                                                        fontWeight = if (order == sortOrder) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (order == sortOrder) cs.primary else cs.onSurface,
                                                    )
                                                },
                                                onClick = {
                                                    onSortOrderChange(order)
                                                    sortMenuExpanded = false
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        when {
            allTrackerItems.isEmpty() -> {
                item(key = "empty_library") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CollectionsBookmark,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "La tua Libreria è vuota",
                            color = cs.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Inizia un episodio o aggiungi un anime al Tracker dalla sua scheda per tenere traccia di tutto.",
                            color = cs.onSurfaceVariant,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            visibleItems.isEmpty() -> {
                item(key = "empty_filter") {
                    val otherTabMatches = baseFilteredItems.size
                    TrackerEmptyFilterBox(
                        selectedStatus = selectedStatus,
                        query = trimmedQuery,
                        favoritesOnly = favoritesOnly,
                        otherTabMatches = otherTabMatches,
                        onShowAll = { onSelectStatus(null) },
                        onClearFavoritesOnly = onToggleFavoritesOnly,
                        onClearSearch = { onSearchQueryChange("") },
                    )
                }
            }

            groupByFranchise -> {
                items(franchiseGroups, key = { "grp_${it.franchiseKey}_${it.seasons.first().uniqueKey}" }) { group ->
                    if (group.seasons.size == 1) {
                        val item = group.seasons.first()
                        TrackerAnimeCard(
                            item = item,
                            showStatusPill = selectedStatus == null,
                            isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = item.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            ),
                            onResume = {
                                keyboard?.hide()
                                onResume(item.entry)
                            },
                            onOpenDetail = {
                                keyboard?.hide()
                                onOpenDetail(item.anime)
                            },
                            onIncrementEpisode = { onIncrementEpisode(item.anime) },
                            onToggleNotification = { onToggleNotification(item.anime) },
                            onToggleFavorite = { onToggleFavorite(item.anime) },
                            onEditTracker = { editingItem = item },
                        )
                    } else {
                        val expanded = group.franchiseKey in expandedFranchises
                        FranchiseTrackerCard(
                            group = group,
                            expanded = expanded,
                            showStatusPill = selectedStatus == null,
                            favoriteKeys = favoriteKeys,
                            watchingKeys = watchingKeys,
                            notifPrefs = notifPrefs,
                            onToggleExpand = {
                                expandedFranchises = if (expanded) {
                                    expandedFranchises - group.franchiseKey
                                } else {
                                    expandedFranchises + group.franchiseKey
                                }
                            },
                            onResume = {
                                keyboard?.hide()
                                onResume(it)
                            },
                            onOpenDetail = {
                                keyboard?.hide()
                                onOpenDetail(it)
                            },
                            onIncrementEpisode = onIncrementEpisode,
                            onToggleNotification = onToggleNotification,
                            onToggleFavorite = onToggleFavorite,
                            onEditTracker = { editingItem = it },
                        )
                    }
                }
            }

            selectedStatus == TrackerStatus.WATCHING -> {
                val readyToWatch = visibleItems.filter { !it.entry.isWaitingForNewEpisode }
                val waitingForNext = visibleItems.filter { it.entry.isWaitingForNewEpisode }
                if (readyToWatch.isNotEmpty()) {
                    item(key = "hdr_ready") {
                        TrackerSectionHeader(
                            title = "Episodi da vedere",
                            count = readyToWatch.size,
                            accentColor = cs.primary,
                        )
                    }
                    items(readyToWatch, key = { "ready_${it.uniqueKey}" }) { item ->
                        TrackerAnimeCard(
                            item = item,
                            showStatusPill = false,
                            isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = item.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            ),
                            onResume = {
                                keyboard?.hide()
                                onResume(item.entry)
                            },
                            onOpenDetail = {
                                keyboard?.hide()
                                onOpenDetail(item.anime)
                            },
                            onIncrementEpisode = { onIncrementEpisode(item.anime) },
                            onToggleNotification = { onToggleNotification(item.anime) },
                            onToggleFavorite = { onToggleFavorite(item.anime) },
                            onEditTracker = { editingItem = item },
                        )
                    }
                }

                if (waitingForNext.isNotEmpty()) {
                    item(key = "hdr_waiting") {
                        TrackerSectionHeader(
                            title = "In pari — in attesa uscita",
                            count = waitingForNext.size,
                            accentColor = BadgeGreen,
                            modifier = Modifier.padding(top = if (readyToWatch.isNotEmpty()) 6.dp else 0.dp),
                        )
                    }
                    items(waitingForNext, key = { "wait_${it.uniqueKey}" }) { item ->
                        TrackerAnimeCard(
                            item = item,
                            showStatusPill = false,
                            isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = item.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            ),
                            onResume = {
                                keyboard?.hide()
                                onResume(item.entry)
                            },
                            onOpenDetail = {
                                keyboard?.hide()
                                onOpenDetail(item.anime)
                            },
                            onIncrementEpisode = { onIncrementEpisode(item.anime) },
                            onToggleNotification = { onToggleNotification(item.anime) },
                            onToggleFavorite = { onToggleFavorite(item.anime) },
                            onEditTracker = { editingItem = item },
                        )
                    }
                }
            }

            else -> {
                items(visibleItems, key = { "flat_${it.uniqueKey}" }) { item ->
                    TrackerAnimeCard(
                        item = item,
                        showStatusPill = selectedStatus == null,
                        isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                            prefs = notifPrefs,
                            uniqueKey = item.uniqueKey,
                            favoriteKeys = favoriteKeys,
                            watchingKeys = watchingKeys,
                        ),
                        onResume = {
                            keyboard?.hide()
                            onResume(item.entry)
                        },
                        onOpenDetail = {
                            keyboard?.hide()
                            onOpenDetail(item.anime)
                        },
                        onIncrementEpisode = { onIncrementEpisode(item.anime) },
                        onToggleNotification = { onToggleNotification(item.anime) },
                        onToggleFavorite = { onToggleFavorite(item.anime) },
                        onEditTracker = { editingItem = item },
                    )
                }
            }
        }
    }
}

private fun sortTrackerItems(items: List<TrackerItem>, order: TrackerSortOrder): List<TrackerItem> {
    return when (order) {
        TrackerSortOrder.RECENT -> items.sortedWith(
            compareByDescending<TrackerItem> {
                maxOf(
                    it.entry.continueWatchingSortKey,
                    it.entry.statusUpdatedAt,
                    it.entry.metaUpdatedAt,
                )
            }.thenBy { it.anime.title.lowercase(Locale.ROOT) }
        )
        TrackerSortOrder.TITLE -> items.sortedBy { it.anime.title.lowercase(Locale.ROOT) }
        TrackerSortOrder.MY_RATING -> items.sortedWith(
            compareByDescending<TrackerItem> { it.entry.userRating ?: -1 }
                .thenByDescending { it.entry.updatedAt }
                .thenBy { it.anime.title.lowercase(Locale.ROOT) }
        )
        TrackerSortOrder.PROGRESS -> items.sortedWith(
            compareByDescending<TrackerItem> { it.trackerProgressFraction }
                .thenByDescending { it.watchedEpisodesCount }
                .thenBy { it.anime.title.lowercase(Locale.ROOT) }
        )
    }
}

private fun groupTrackerItemsByFranchise(items: List<TrackerItem>): List<FranchiseTrackerGroup> {
    val buckets = LinkedHashMap<String, MutableList<TrackerItem>>()
    for (item in items) {
        val fKey = SearchUtils.extractFranchiseKey(item.anime.title).ifBlank { item.uniqueKey }
        buckets.getOrPut(fKey) { mutableListOf() }.add(item)
    }
    return buckets.map { (fKey, list) ->
        val ordered = if (list.size > 1) {
            val orderMap = SearchUtils.sortAnimeItems(list.map { it.anime })
                .mapIndexed { idx, a -> a.uniqueKey to idx }
                .toMap()
            list.sortedBy { orderMap[it.uniqueKey] ?: Int.MAX_VALUE }
        } else {
            list
        }
        val cleanTitle = SuiteTvIntegration.cleanTitleForSuiteTv(ordered.first().anime.title)
            .ifBlank { ordered.first().anime.title }
        FranchiseTrackerGroup(
            franchiseKey = fKey,
            displayTitle = cleanTitle,
            seasons = ordered,
        )
    }
}

@Composable
private fun TrackerStatsCard(
    stats: TrackerStats,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TrackerStatCell(
                value = stats.formattedWatchTime(),
                label = "Tempo",
                modifier = Modifier.weight(1f),
            )
            TrackerStatCell(
                value = stats.totalEpisodesWatched.toString(),
                label = "Episodi",
                modifier = Modifier.weight(1f),
            )
            TrackerStatCell(
                value = stats.completedSeriesCount.toString(),
                label = "Completati",
                modifier = Modifier.weight(1f),
            )
            TrackerStatCell(
                value = stats.averageRating?.let { String.format(Locale.US, "%.1f ★", it) } ?: "—",
                label = "Media voto",
                valueColor = if (stats.averageRating != null) StarAmber else cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TrackerStatCell(
    value: String,
    label: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Text(
            text = value,
            color = valueColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
        Text(
            text = label,
            color = cs.onSurfaceVariant,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun TrackerSectionHeader(
    title: String,
    count: Int,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.padding(horizontal = 2.dp, vertical = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(accentColor),
        )
        Text(
            text = "$title ($count)",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun FranchiseTrackerCard(
    group: FranchiseTrackerGroup,
    expanded: Boolean,
    showStatusPill: Boolean,
    favoriteKeys: Set<String>,
    watchingKeys: Set<String>,
    notifPrefs: TrackedNotificationPrefs,
    onToggleExpand: () -> Unit,
    onResume: (WatchHistoryEntry) -> Unit,
    onOpenDetail: (AnimeItem) -> Unit,
    onIncrementEpisode: (AnimeItem) -> Unit,
    onToggleNotification: (AnimeItem) -> Unit,
    onToggleFavorite: (AnimeItem) -> Unit,
    onEditTracker: (TrackerItem) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val lead = group.seasons.lastOrNull { it.status == TrackerStatus.WATCHING } ?: group.seasons.last()
    val totalWatched = group.seasons.sumOf { it.watchedEpisodesCount }
    val totalTarget = group.seasons.sumOf { it.targetEpisodesCount }
    val ratings = group.seasons.mapNotNull { it.entry.userRating }
    val avgRating = ratings.takeIf { it.isNotEmpty() }?.average()

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = lead.anime.displayImageUrl,
                    contentDescription = group.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(56.dp)
                        .height(80.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.surfaceContainer),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.displayTitle,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BadgePill(
                            text = "${group.seasons.size} stagioni",
                            backgroundColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                        )
                        if (totalTarget > 0) {
                            Text(
                                text = "$totalWatched/$totalTarget ep",
                                color = cs.onSurfaceVariant,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (avgRating != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = StarAmber,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1f", avgRating),
                                    color = cs.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    if (totalTarget > 0) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (totalWatched.toFloat() / totalTarget.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = if (totalWatched >= totalTarget) BadgeGreen else cs.primary,
                            trackColor = cs.surfaceContainer,
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Comprimi" else "Espandi",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                ) {
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                    group.seasons.forEach { seasonItem ->
                        TrackerAnimeCard(
                            item = seasonItem,
                            showStatusPill = showStatusPill,
                            isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = seasonItem.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            ),
                            onResume = { onResume(seasonItem.entry) },
                            onOpenDetail = { onOpenDetail(seasonItem.anime) },
                            onIncrementEpisode = { onIncrementEpisode(seasonItem.anime) },
                            onToggleNotification = { onToggleNotification(seasonItem.anime) },
                            onToggleFavorite = { onToggleFavorite(seasonItem.anime) },
                            onEditTracker = { onEditTracker(seasonItem) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerAnimeCard(
    item: TrackerItem,
    showStatusPill: Boolean,
    isNotificationEnabled: Boolean,
    onResume: () -> Unit,
    onOpenDetail: () -> Unit,
    onIncrementEpisode: () -> Unit,
    onToggleNotification: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEditTracker: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val entry = item.entry
    val anime = item.anime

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
                    .width(72.dp)
                    .height(106.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.surfaceContainerHigh),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = anime.title,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onEditTracker, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Modifica stato, voto e note",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BadgePill(
                        text = if (anime.isDub) "ITA" else "SUB",
                        backgroundColor = if (anime.isDub) BadgeItaCoral else BadgeSubBlue,
                    )
                    if (showStatusPill) {
                        BadgePill(
                            text = item.status.label,
                            backgroundColor = cs.surfaceContainerHigh,
                            contentColor = cs.onSurfaceVariant,
                        )
                    }
                    if (entry.hasFreshNewEpisode) {
                        BadgePill(
                            text = entry.nextAvailableEpisodeLabel?.let { "Nuovo • Ep. $it" } ?: "Nuovo ep.",
                            backgroundColor = cs.primary,
                            contentColor = cs.onPrimary,
                        )
                    } else if (entry.isWaitingForNewEpisode) {
                        val targetLabel = if (item.targetEpisodesCount > 0) {
                            "In pari • ${item.watchedEpisodesCount}/${item.targetEpisodesCount}"
                        } else {
                            "In pari"
                        }
                        BadgePill(
                            text = targetLabel,
                            backgroundColor = BadgeGreen.copy(alpha = 0.2f),
                            contentColor = BadgeGreen,
                        )
                    }
                    entry.userRating?.let { rating ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(StarAmber.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Star,
                                contentDescription = null,
                                tint = StarAmber,
                                modifier = Modifier.size(11.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "$rating/10",
                                color = cs.onSurface,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (entry.rewatchCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.tertiaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Repeat,
                                contentDescription = null,
                                tint = cs.onTertiaryContainer,
                                modifier = Modifier.size(11.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "×${entry.rewatchCount}",
                                color = cs.onTertiaryContainer,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(5.dp))

                val progressText = when {
                    !entry.hasStartedWatching && item.status == TrackerStatus.PLAN_TO_WATCH -> {
                        if (item.targetEpisodesCount > 0) "Da iniziare • ${item.targetEpisodesCount} ep" else "Da iniziare"
                    }
                    !entry.completed && entry.progressMs > 0L && entry.currentEpisodeNum.isNotBlank() -> {
                        "Ep. ${entry.currentEpisodeNum} • ${formatTimeMs(entry.progressMs)}" +
                            if (entry.durationMs > 0L) " / ${formatTimeMs(entry.durationMs)}" else ""
                    }
                    item.targetEpisodesCount > 0 -> {
                        "${item.watchedEpisodesCount} / ${item.targetEpisodesCount} ep visti"
                    }
                    item.watchedEpisodesCount > 0 -> {
                        "${item.watchedEpisodesCount} ep visti"
                    }
                    else -> anime.status
                }
                Text(
                    text = progressText,
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (entry.personalNote.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "\"${entry.personalNote}\"",
                        color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontStyle = FontStyle.Italic,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(6.dp))

                LinearProgressIndicator(
                    progress = { item.trackerProgressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                    color = if (item.status == TrackerStatus.COMPLETED || entry.isWaitingForNewEpisode) BadgeGreen else cs.primary,
                    trackColor = cs.surfaceContainerHigh,
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val primaryCta = when {
                        !entry.hasStartedWatching -> "Inizia"
                        !entry.completed -> "Riprendi"
                        !entry.isCaughtUp -> "Prossimo"
                        else -> "Riguarda"
                    }
                    Button(
                        onClick = onResume,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        shape = CircleShape,
                        modifier = Modifier.height(34.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(primaryCta, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    if (item.canIncrementNextEpisode) {
                        FilledTonalButton(
                            onClick = onIncrementEpisode,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            shape = CircleShape,
                            modifier = Modifier.height(34.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("1 ep.", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    FilledTonalIconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (item.isFavorite) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                            tint = if (item.isFavorite) BadgeItaCoral else cs.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(17.dp),
                        )
                    }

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
                            contentDescription = if (isNotificationEnabled) "Disattiva notifiche" else "Attiva notifiche",
                            tint = if (isNotificationEnabled) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackerEmptyFilterBox(
    selectedStatus: TrackerStatus?,
    query: String,
    favoritesOnly: Boolean,
    otherTabMatches: Int,
    onShowAll: () -> Unit,
    onClearFavoritesOnly: () -> Unit,
    onClearSearch: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Icon(
                imageVector = if (query.isNotEmpty()) Icons.Rounded.Search else Icons.Rounded.CollectionsBookmark,
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(54.dp),
            )
            Spacer(Modifier.height(12.dp))
            val msg = when {
                query.isNotEmpty() && selectedStatus != null ->
                    "Nessun risultato in \"${selectedStatus.label}\" per \"$query\""
                query.isNotEmpty() ->
                    "Nessun risultato nella libreria per \"$query\""
                favoritesOnly && selectedStatus != null ->
                    "Nessun preferito in \"${selectedStatus.label}\""
                selectedStatus != null ->
                    "Nessun anime in \"${selectedStatus.label}\""
                else -> "Nessun anime trovato con questi filtri"
            }
            Text(
                text = msg,
                color = cs.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (selectedStatus != null && otherTabMatches > 0) {
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onShowAll, shape = CircleShape) {
                    Text("Mostra tutti ($otherTabMatches)", fontWeight = FontWeight.SemiBold)
                }
            }
            if (favoritesOnly) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onClearFavoritesOnly) {
                    Text("Disattiva filtro Preferiti", fontWeight = FontWeight.SemiBold)
                }
            }
            if (query.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onClearSearch) {
                    Text("Pulisci ricerca", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TrackerEditBottomSheet(
    anime: AnimeItem,
    currentStatus: TrackerStatus?,
    currentRating: Int?,
    currentRewatchCount: Int,
    currentNote: String,
    onDismiss: () -> Unit,
    onSave: (status: TrackerStatus, rating: Int?, rewatchCount: Int, note: String) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedStatus by remember(anime.uniqueKey, currentStatus) {
        mutableStateOf(currentStatus ?: TrackerStatus.PLAN_TO_WATCH)
    }
    var selectedRating by remember(anime.uniqueKey, currentRating) {
        mutableStateOf(currentRating)
    }
    var rewatchCount by remember(anime.uniqueKey, currentRewatchCount) {
        mutableIntStateOf(currentRewatchCount.coerceIn(0, 99))
    }
    var note by remember(anime.uniqueKey, currentNote) {
        mutableStateOf(currentNote)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(
                    text = "Tracker Anime",
                    color = cs.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = anime.title,
                    color = cs.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 1. Stato di visione
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Stato",
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TrackerStatus.entries.forEach { st ->
                        val active = selectedStatus == st
                        FilterChip(
                            selected = active,
                            onClick = { selectedStatus = st },
                            label = {
                                Text(
                                    text = st.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.primaryContainer,
                                selectedLabelColor = cs.onPrimaryContainer,
                                containerColor = cs.surfaceContainerHigh,
                                labelColor = cs.onSurfaceVariant,
                            ),
                            border = null,
                        )
                    }
                }
            }

            // 2. Voto personale 1..10 ★
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Il mio voto",
                        color = cs.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (selectedRating != null) {
                        TextButton(
                            onClick = { selectedRating = null },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text("Rimuovi voto", fontSize = 12.sp)
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (1..10).forEach { score ->
                        val active = selectedRating == score
                        FilterChip(
                            selected = active,
                            onClick = { selectedRating = if (active) null else score },
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (active) {
                                        Icon(
                                            Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = StarAmber,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Spacer(Modifier.width(2.dp))
                                    }
                                    Text(
                                        text = score.toString(),
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    )
                                }
                            },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.primaryContainer,
                                selectedLabelColor = cs.onPrimaryContainer,
                                containerColor = cs.surfaceContainerHigh,
                                labelColor = cs.onSurface,
                            ),
                            border = null,
                        )
                    }
                }
            }

            // 3. Contatore Rewatch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Rewatch completati",
                        color = cs.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Quante volte hai rivisto questa serie",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = { if (rewatchCount > 0) rewatchCount-- },
                        enabled = rewatchCount > 0,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Diminuisci rewatch", modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = rewatchCount.toString(),
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    FilledTonalIconButton(
                        onClick = { if (rewatchCount < 99) rewatchCount++ },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Aumenta rewatch", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // 4. Nota personale
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 500) note = it },
                label = { Text("Nota personale (opzionale)") },
                placeholder = { Text("Es. Animazioni assurde, finale top...") },
                supportingText = { Text("${note.length}/500") },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // 5. Azioni salvataggio / rimozione
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onRemove != null) {
                    TextButton(onClick = onRemove) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = cs.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Rimuovi", color = cs.error, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text("Annulla")
                    }
                    Button(
                        onClick = { onSave(selectedStatus, selectedRating, rewatchCount, note) },
                        shape = CircleShape,
                    ) {
                        Text("Salva", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
