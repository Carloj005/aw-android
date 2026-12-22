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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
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
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.carloj005.awanime.data.model.ProfileExtendedStats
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
import com.carloj005.awanime.data.network.AniListScheduleClient
import com.carloj005.awanime.data.network.AniListScheduleInfo
import com.carloj005.awanime.data.network.SearchUtils
import com.carloj005.awanime.data.storage.TrackedNotificationsRepository
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.components.LibraryCloudSyncQuickSheet
import com.carloj005.awanime.ui.components.ProfileAvatarView
import com.carloj005.awanime.ui.components.ProfileDnaAndBadgesCard
import com.carloj005.awanime.ui.components.ProfileEditBottomSheet
import com.carloj005.awanime.ui.components.ProfileHeroHeaderCard
import com.carloj005.awanime.ui.components.ProfileShowcaseRow
import com.carloj005.awanime.ui.components.ShowcasePickerBottomSheet
import com.carloj005.awanime.ui.theme.BadgeGreen
import com.carloj005.awanime.ui.theme.BadgeItaCoral
import com.carloj005.awanime.ui.theme.StarAmber
import java.util.Locale

private data class FranchiseTrackerGroup(
    val franchiseKey: String,
    val displayTitle: String,
    val seasons: List<TrackerItem>,
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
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
    modifier: Modifier = Modifier,
    selectedSubTab: Int = 0,
    onSelectSubTab: (Int) -> Unit = {},
    userProfile: UserProfile = UserProfile(),
    hasUpdateAvailable: Boolean = false,
    onSaveProfile: (String, String, String, AvatarPreset, String?, String?, FavoriteCharacterInfo?) -> Unit = { _, _, _, _, _, _, _ -> },
    onPickGalleryAvatar: (Uri, (String?) -> Unit) -> Unit = { _, cb -> cb(null) },
    onSaveShowcaseKeys: (List<String>) -> Unit = {},
    onShareProfileCard: (TrackerStats, ProfileExtendedStats) -> Unit = { _, _ -> },
    cloudState: CloudAccountUiState = CloudAccountUiState(),
    onSignInGoogle: () -> Unit = {},
    onSignInEmail: (String, String) -> Unit = { _, _ -> },
    onSignUpEmail: (String, String, String) -> Unit = { _, _, _ -> },
    onResetPassword: (String) -> Unit = {},
    onSyncCloudNow: () -> Unit = {},
    onOpenAccountSettings: () -> Unit = {},
    onClearCloudError: () -> Unit = {},
    aniListSchedules: Map<Int, AniListScheduleInfo> = emptyMap(),
    onPrefetchSchedules: () -> Unit = {},
) {
    LaunchedEffect(Unit) {
        onPrefetchSchedules()
    }
    val cs = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val trimmedQuery = searchQuery.trim()
    val isSearching = trimmedQuery.isNotEmpty()

    var editingItem by remember { mutableStateOf<TrackerItem?>(null) }
    var viewMenuExpanded by remember { mutableStateOf(false) }
    var expandedFranchises by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showCloudSyncSheet by remember { mutableStateOf(false) }
    var showProfileEditSheet by remember { mutableStateOf(false) }
    var showShowcasePicker by remember { mutableStateOf(false) }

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
        val isFavLive = item.uniqueKey in favoriteKeys
        val isNotifLive = TrackedNotificationsRepository.isEnabledForAnime(
            prefs = notifPrefs,
            uniqueKey = item.uniqueKey,
            favoriteKeys = favoriteKeys,
            watchingKeys = watchingKeys,
        )
        TrackerEditBottomSheet(
            anime = item.anime,
            currentStatus = item.status,
            currentRating = item.entry.userRating,
            currentRewatchCount = item.entry.rewatchCount,
            currentNote = item.entry.personalNote,
            isFavorite = isFavLive,
            isNotificationEnabled = isNotifLive,
            onToggleFavorite = { onToggleFavorite(item.anime) },
            onToggleNotification = { onToggleNotification(item.anime) },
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

    val displayName = userProfile.displayName.ifBlank {
        cloudState.user?.displayName?.takeIf { it.isNotBlank() } ?: "Profilo Anime"
    }
    val subTab = selectedSubTab.coerceIn(0, 1)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Compact Profile Identity Top Bar (~64dp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { showProfileEditSheet = true },
            ) {
                ProfileAvatarView(
                    avatarUrl = userProfile.avatarUrl ?: cloudState.user?.photoUrl,
                    preset = userProfile.avatarPreset,
                    displayName = displayName,
                    size = 40.dp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showCloudSyncSheet = true },
            ) {
                Text(
                    text = displayName,
                    color = cs.onBackground,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val isCloudSignedIn = cloudState.user != null
                    Icon(
                        imageVector = if (isCloudSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = if (isCloudSignedIn) BadgeGreen else cs.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                    val subtitle = when {
                        cloudState.isSyncing -> "Sincronizzazione..."
                        isCloudSignedIn -> if (userProfile.username.isNotBlank()) "@${userProfile.username} • Cloud" else "Cloud attivo"
                        userProfile.username.isNotBlank() -> "@${userProfile.username} • Locale"
                        else -> "Profilo locale • Tocca per Cloud"
                    }
                    Text(
                        text = subtitle,
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = { showProfileEditSheet = true }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Edit, contentDescription = "Modifica profilo", tint = cs.onSurfaceVariant, modifier = Modifier.size(19.dp))
            }
            IconButton(
                onClick = { onShareProfileCard(stats, extendedStats) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = "Condividi scheda profilo", tint = cs.onSurfaceVariant, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onOpenAccountSettings, modifier = Modifier.size(36.dp)) {
                if (hasUpdateAvailable) {
                    BadgedBox(badge = { Badge(containerColor = cs.error) }) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Impostazioni", tint = cs.onSurfaceVariant, modifier = Modifier.size(19.dp))
                    }
                } else {
                    Icon(Icons.Rounded.Settings, contentDescription = "Impostazioni", tint = cs.onSurfaceVariant, modifier = Modifier.size(19.dp))
                }
            }
        }

        // Clean 2-Way Sub-Tab Architecture: Libreria vs Profilo & Statistiche
        PrimaryTabRow(
            selectedTabIndex = subTab,
            containerColor = cs.background,
            contentColor = cs.primary,
        ) {
            Tab(
                selected = subTab == 0,
                onClick = { onSelectSubTab(0) },
                text = {
                    Text(
                        text = "Libreria (${allTrackerItems.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (subTab == 0) FontWeight.Bold else FontWeight.Medium,
                    )
                },
            )
            Tab(
                selected = subTab == 1,
                onClick = { onSelectSubTab(1) },
                text = {
                    Text(
                        text = "Profilo & Stats",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (subTab == 1) FontWeight.Bold else FontWeight.Medium,
                    )
                },
            )
        }

        if (subTab == 1) {
            // Dedicated Profile & Statistics Dashboard (spacious, always expanded)
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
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
                            onOpenAnime = { onOpenDetail(it) },
                        )
                    }
                }

                item(key = "profile_stats_dna") {
                    ProfileDnaAndBadgesCard(
                        stats = stats,
                        extendedStats = extendedStats,
                        expanded = true,
                        onToggleExpanded = {},
                        collapsible = false,
                    )
                }
            }
        } else {
            // Libreria Tab — Anime cards immediately visible above the fold with slim 2-row sticky filter bar
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (allTrackerItems.isNotEmpty() || searchQuery.isNotEmpty()) {
                    stickyHeader(key = "library_sticky_controls") {
                        Surface(
                            color = cs.background,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                            ) {
                                // Row 1: Compact Search + Favorites toggle + View/Sort menu
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = onSearchQueryChange,
                                        placeholder = {
                                            Text(
                                                text = "Cerca titolo, genere o nota...",
                                                color = cs.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.primary, modifier = Modifier.size(19.dp))
                                        },
                                        trailingIcon = {
                                            if (searchQuery.isNotEmpty()) {
                                                IconButton(onClick = { onSearchQueryChange("") }) {
                                                    Icon(
                                                        Icons.Rounded.Close,
                                                        contentDescription = "Pulisci ricerca",
                                                        tint = cs.onSurfaceVariant,
                                                        modifier = Modifier.size(18.dp),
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
                                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                                        modifier = Modifier.weight(1f),
                                    )

                                    FilledTonalIconButton(
                                        onClick = onToggleFavoritesOnly,
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = if (favoritesOnly) cs.primaryContainer else cs.surfaceContainer,
                                            contentColor = if (favoritesOnly) cs.primary else cs.onSurfaceVariant,
                                        ),
                                        modifier = Modifier.size(44.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (favoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "Solo preferiti",
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }

                                    Box {
                                        val hasActiveViewOption = groupByFranchise || sortOrder != TrackerSortOrder.RECENT
                                        FilledTonalIconButton(
                                            onClick = { viewMenuExpanded = true },
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = if (hasActiveViewOption) cs.primaryContainer else cs.surfaceContainer,
                                                contentColor = if (hasActiveViewOption) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                            ),
                                            modifier = Modifier.size(44.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tune,
                                                contentDescription = "Ordina e vista libreria",
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = viewMenuExpanded,
                                            onDismissRequest = { viewMenuExpanded = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "Raggruppa stagioni",
                                                        fontWeight = if (groupByFranchise) FontWeight.Bold else FontWeight.Normal,
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                                                },
                                                trailingIcon = {
                                                    if (groupByFranchise) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                                                    }
                                                },
                                                onClick = {
                                                    onToggleGroupByFranchise()
                                                    viewMenuExpanded = false
                                                },
                                            )
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                            TrackerSortOrder.entries.forEach { order ->
                                                val active = sortOrder == order
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "Ordina: ${order.label}",
                                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                        )
                                                    },
                                                    trailingIcon = {
                                                        if (active) {
                                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                                                        }
                                                    },
                                                    onClick = {
                                                        onSortOrderChange(order)
                                                        viewMenuExpanded = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                // Row 2: Single uniform Status FilterChip strip
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(TrackerStatus.entries) { st ->
                                        val count = countsByStatus[st] ?: 0
                                        val selected = selectedStatus == st
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onSelectStatus(st) },
                                            label = {
                                                Text(
                                                    text = "${st.label} ($count)",
                                                    style = MaterialTheme.typography.labelMedium,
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
                                                    style = MaterialTheme.typography.labelMedium,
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
                    }
                }

                when {
                    allTrackerItems.isEmpty() -> {
                        item {
                            EmptyLibraryPlaceholder(
                                title = "La tua Libreria è vuota",
                                subtitle = "Gli anime che guardi, salvi nei Preferiti o importi da Suite TV appariranno qui organizzati per stato.",
                            )
                        }
                    }

                    visibleItems.isEmpty() -> {
                        val alternativeStatus = if (selectedStatus != null) {
                            TrackerStatus.entries.firstOrNull { (countsByStatus[it] ?: 0) > 0 }
                        } else {
                            null
                        }
                        item {
                            EmptyFilterPlaceholder(
                                isSearching = isSearching,
                                query = trimmedQuery,
                                selectedStatus = selectedStatus,
                                favoritesOnly = favoritesOnly,
                                alternativeStatus = alternativeStatus,
                                alternativeCount = alternativeStatus?.let { countsByStatus[it] ?: 0 } ?: 0,
                                onJumpToStatus = { st -> onSelectStatus(st) },
                                onResetFilters = {
                                    if (favoritesOnly) onToggleFavoritesOnly()
                                    if (selectedStatus != null) onSelectStatus(null)
                                    if (isSearching) onSearchQueryChange("")
                                },
                                onClearSearch = { onSearchQueryChange("") },
                            )
                        }
                    }

                    groupByFranchise -> {
                        items(franchiseGroups, key = { "grp_${it.franchiseKey}" }) { group ->
                            if (group.seasons.size == 1) {
                                val single = group.seasons.first()
                                TrackerAnimeCard(
                                    item = single,
                                    showStatusPill = selectedStatus == null,
                                    aniListSchedule = AniListScheduleClient.lookup(aniListSchedules, single.anime),
                                    isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                                        prefs = notifPrefs,
                                        uniqueKey = single.uniqueKey,
                                        favoriteKeys = favoriteKeys,
                                        watchingKeys = watchingKeys,
                                    ),
                                    onResume = {
                                        keyboard?.hide()
                                        onResume(single.entry)
                                    },
                                    onOpenDetail = {
                                        keyboard?.hide()
                                        onOpenDetail(single.anime)
                                    },
                                    onIncrementEpisode = { onIncrementEpisode(single.anime) },
                                    onEditTracker = { editingItem = single },
                                )
                            } else {
                                val isExpanded = group.franchiseKey in expandedFranchises
                                FranchiseTrackerCard(
                                    group = group,
                                    expanded = isExpanded,
                                    showStatusPill = selectedStatus == null,
                                    favoriteKeys = favoriteKeys,
                                    watchingKeys = watchingKeys,
                                    notifPrefs = notifPrefs,
                                    aniListSchedules = aniListSchedules,
                                    onToggleExpand = {
                                        expandedFranchises = if (isExpanded) {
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
                                    onEditTracker = { editingItem = it },
                                )
                            }
                        }
                    }

                    selectedStatus == TrackerStatus.WATCHING -> {
                        val readyItems = visibleItems.filter { !it.entry.isWaitingForNewEpisode }
                        val waitingItems = visibleItems.filter { it.entry.isWaitingForNewEpisode }

                        if (readyItems.isNotEmpty() && waitingItems.isNotEmpty()) {
                            item(key = "hdr_watching_ready") {
                                TrackerSectionHeader(
                                    title = "Da guardare ora",
                                    count = readyItems.size,
                                    accentColor = cs.primary,
                                )
                            }
                        }
                        items(readyItems, key = { "tr_${it.uniqueKey}" }) { item ->
                            TrackerAnimeCard(
                                item = item,
                                showStatusPill = false,
                                aniListSchedule = AniListScheduleClient.lookup(aniListSchedules, item.anime),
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
                                onEditTracker = { editingItem = item },
                            )
                        }
                        if (waitingItems.isNotEmpty()) {
                            item(key = "hdr_watching_waiting") {
                                TrackerSectionHeader(
                                    title = "In pari — in attesa uscita",
                                    count = waitingItems.size,
                                    accentColor = BadgeGreen,
                                    modifier = Modifier.padding(top = if (readyItems.isNotEmpty()) 6.dp else 0.dp),
                                )
                            }
                            items(waitingItems, key = { "tr_wait_${it.uniqueKey}" }) { item ->
                                TrackerAnimeCard(
                                    item = item,
                                    showStatusPill = false,
                                    aniListSchedule = AniListScheduleClient.lookup(aniListSchedules, item.anime),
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
                                    onEditTracker = { editingItem = item },
                                )
                            }
                        }
                    }

                    else -> {
                        items(visibleItems, key = { "tr_${it.uniqueKey}" }) { item ->
                            TrackerAnimeCard(
                                item = item,
                                showStatusPill = selectedStatus == null,
                                aniListSchedule = AniListScheduleClient.lookup(aniListSchedules, item.anime),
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
                                onEditTracker = { editingItem = item },
                            )
                        }
                    }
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
            style = MaterialTheme.typography.titleSmall,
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
    aniListSchedules: Map<Int, AniListScheduleInfo>,
    onToggleExpand: () -> Unit,
    onResume: (WatchHistoryEntry) -> Unit,
    onOpenDetail: (AnimeItem) -> Unit,
    onIncrementEpisode: (AnimeItem) -> Unit,
    onEditTracker: (TrackerItem) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val lead = group.seasons.lastOrNull { it.status == TrackerStatus.WATCHING } ?: group.seasons.last()
    val totalWatched = group.seasons.sumOf { it.watchedEpisodesCount }
    val totalTarget = group.seasons.sumOf { it.targetEpisodesCount }
    val ratings = group.seasons.mapNotNull { it.entry.userRating }
    val avgRating = ratings.takeIf { it.isNotEmpty() }?.average()

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = lead.anime.displayImageUrl,
                    contentDescription = group.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(54.dp)
                        .height(78.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(cs.surfaceContainerHigh),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.displayTitle,
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    val meta = buildList {
                        add("${group.seasons.size} stagioni")
                        if (totalTarget > 0) add("$totalWatched/$totalTarget ep")
                        if (avgRating != null) add("★ ${String.format(Locale.US, "%.1f", avgRating)}")
                    }.joinToString(" • ")
                    Text(
                        text = meta,
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (totalTarget > 0) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (totalWatched.toFloat() / totalTarget.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = if (totalWatched >= totalTarget) BadgeGreen else cs.primary,
                            trackColor = cs.surfaceContainerHigh,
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
                            aniListSchedule = AniListScheduleClient.lookup(aniListSchedules, seasonItem.anime),
                            isNotificationEnabled = TrackedNotificationsRepository.isEnabledForAnime(
                                prefs = notifPrefs,
                                uniqueKey = seasonItem.uniqueKey,
                                favoriteKeys = favoriteKeys,
                                watchingKeys = watchingKeys,
                            ),
                            onResume = { onResume(seasonItem.entry) },
                            onOpenDetail = { onOpenDetail(seasonItem.anime) },
                            onIncrementEpisode = { onIncrementEpisode(seasonItem.anime) },
                            onEditTracker = { onEditTracker(seasonItem) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackerAnimeCard(
    item: TrackerItem,
    showStatusPill: Boolean,
    isNotificationEnabled: Boolean,
    onResume: () -> Unit,
    onOpenDetail: () -> Unit,
    onIncrementEpisode: () -> Unit,
    onEditTracker: () -> Unit,
    aniListSchedule: AniListScheduleInfo? = null,
) {
    val cs = MaterialTheme.colorScheme
    val entry = item.entry
    val anime = item.anime

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(62.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.surfaceContainerHigh),
            ) {
                AsyncImage(
                    model = anime.displayImageUrl,
                    contentDescription = anime.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (anime.isDub) {
                    BadgePill(
                        text = "ITA",
                        backgroundColor = BadgeItaCoral,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = anime.title,
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(3.dp))

                // Quiet 1-line inline metadata (replaces 5-badge FlowRow spam)
                val progressText = when {
                    item.targetEpisodesCount > 0 -> "${item.watchedEpisodesCount}/${item.targetEpisodesCount} ep"
                    item.watchedEpisodesCount > 0 -> "${item.watchedEpisodesCount} ep"
                    else -> "Non iniziato"
                }
                val metaParts = buildList {
                    add(if (anime.isDub) "ITA" else "SUB")
                    if (showStatusPill) add(item.status.label)
                    add(progressText)
                    if (entry.hasFreshNewEpisode && entry.nextAvailableEpisodeLabel != null) {
                        add("Nuovo Ep. ${entry.nextAvailableEpisodeLabel}")
                    } else if (entry.isWaitingForNewEpisode) {
                        add("In pari")
                    }
                    entry.userRating?.let { add("★ $it") }
                    if (entry.rewatchCount > 0) add("×${entry.rewatchCount}")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        color = if (entry.hasFreshNewEpisode) cs.primary else cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.isFavorite) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Preferito",
                            tint = cs.primary,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    if (isNotificationEnabled) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = "Notifiche attive",
                            tint = cs.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }

                if (item.targetEpisodesCount > 0 || item.trackerProgressFraction > 0f) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { item.trackerProgressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = when (item.status) {
                            TrackerStatus.COMPLETED -> BadgeGreen
                            TrackerStatus.DROPPED -> cs.error
                            TrackerStatus.ON_HOLD -> cs.tertiary
                            else -> cs.primary
                        },
                        trackColor = cs.surfaceContainerHigh,
                    )
                }

                val scheduleBadge: Pair<Boolean, String>? = remember(aniListSchedule, item.status) {
                    if (aniListSchedule == null) return@remember null
                    val nextAir = aniListSchedule.nextAiring
                    if (nextAir != null && item.status == TrackerStatus.WATCHING) {
                        val txt = AniListScheduleClient.compactNextEpisodeBadge(nextAir)
                        if (txt != null) return@remember (true to txt)
                    }
                    val seq = aniListSchedule.upcomingSequel
                    if (seq != null) {
                        return@remember (false to AniListScheduleClient.compactSequelBadge(seq))
                    }
                    null
                }
                if (scheduleBadge != null) {
                    val (isNextEp, label) = scheduleBadge
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isNextEp) Icons.Rounded.Schedule else Icons.Rounded.Event,
                            contentDescription = null,
                            tint = if (isNextEp) cs.primary else cs.tertiary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = label,
                            color = if (isNextEp) cs.primary else cs.tertiary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (entry.personalNote.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = entry.personalNote,
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            // Compact trailing actions (Play, optional +1, Edit sheet with Fav/Bell)
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (item.canIncrementNextEpisode) {
                        FilledTonalButton(
                            onClick = onIncrementEpisode,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text("+1", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                    FilledTonalIconButton(
                        onClick = {
                            if (entry.hasStartedWatching) onResume() else onOpenDetail()
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                        ),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = if (entry.hasStartedWatching) "Riprendi" else "Guarda",
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(
                        onClick = onEditTracker,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Modifica stato, voto, preferito e notifiche",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryPlaceholder(
    title: String,
    subtitle: String,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.CollectionsBookmark,
            contentDescription = null,
            tint = cs.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            color = cs.onSurface,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            color = cs.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EmptyFilterPlaceholder(
    isSearching: Boolean,
    query: String,
    selectedStatus: TrackerStatus?,
    favoritesOnly: Boolean,
    alternativeStatus: TrackerStatus?,
    alternativeCount: Int,
    onJumpToStatus: (TrackerStatus) -> Unit,
    onResetFilters: () -> Unit,
    onClearSearch: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val title = when {
            isSearching -> "Nessun risultato per \"$query\""
            favoritesOnly && selectedStatus != null -> "Nessun preferito in \"${selectedStatus.label}\""
            favoritesOnly -> "Nessun anime nei Preferiti"
            selectedStatus != null -> "Nessun anime in \"${selectedStatus.label}\""
            else -> "Nessun anime trovato"
        }
        Text(
            text = title,
            color = cs.onSurface,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (alternativeStatus != null && alternativeCount > 0) {
                FilledTonalButton(
                    onClick = { onJumpToStatus(alternativeStatus) },
                    shape = CircleShape,
                ) {
                    Text("${alternativeStatus.label} ($alternativeCount)")
                }
            }
            if (favoritesOnly || selectedStatus != null) {
                TextButton(onClick = onResetFilters) {
                    Text("Mostra tutti")
                }
            } else if (isSearching) {
                TextButton(onClick = onClearSearch) {
                    Text("Pulisci ricerca")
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
    isFavorite: Boolean? = null,
    isNotificationEnabled: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onToggleNotification: (() -> Unit)? = null,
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
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    text = anime.title,
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Azioni rapide Preferito & Notifiche (ora accessibili comodamente senza affollare ogni card)
            if (onToggleFavorite != null || onToggleNotification != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (onToggleFavorite != null && isFavorite != null) {
                        FilterChip(
                            selected = isFavorite,
                            onClick = onToggleFavorite,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(if (isFavorite) "Nei Preferiti" else "Aggiungi ai Preferiti") },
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
                    if (onToggleNotification != null && isNotificationEnabled != null) {
                        FilterChip(
                            selected = isNotificationEnabled,
                            onClick = onToggleNotification,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isNotificationEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(if (isNotificationEnabled) "Notifiche ON" else "Notifiche OFF") },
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

            // 1. Stato di visione
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Stato",
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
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
                                    style = MaterialTheme.typography.labelMedium,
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
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (selectedRating != null) {
                        TextButton(
                            onClick = { selectedRating = null },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text("Rimuovi voto", style = MaterialTheme.typography.labelMedium)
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
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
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
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Quante volte hai rivisto questa serie",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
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
                        style = MaterialTheme.typography.titleMedium,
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
                shape = RoundedCornerShape(14.dp),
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
                        Text("Salva", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
