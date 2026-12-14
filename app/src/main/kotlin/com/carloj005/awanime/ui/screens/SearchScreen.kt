package com.carloj005.awanime.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalMovies
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.model.GenreItem
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AnimeStatus
import com.carloj005.awanime.data.model.SearchFilter
import com.carloj005.awanime.data.model.SearchSortOrder
import com.carloj005.awanime.data.model.SearchTypeFilter
import com.carloj005.awanime.ui.SearchUiState
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.components.ErrorRetryBox
import com.carloj005.awanime.ui.components.LoadingPlaceholderBox
import com.carloj005.awanime.ui.theme.BadgeItaCoral
import com.carloj005.awanime.ui.theme.BadgeSubBlue
import com.carloj005.awanime.ui.theme.StarAmber

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    onEnsureGenresLoaded: () -> Unit,
    onQueryChange: (String) -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onTypeFilterChange: (SearchTypeFilter) -> Unit,
    onSortOrderChange: (SearchSortOrder) -> Unit,
    onSelectGenre: (Int?) -> Unit,
    onClearFilters: () -> Unit,
    onSearchSubmit: (String) -> Unit,
    onClearRecent: () -> Unit,
    onPickRandomAnime: () -> Unit,
    onAnimeClick: (AnimeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val cs = MaterialTheme.colorScheme
    var showFiltersSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onEnsureGenresLoaded()
    }

    val selectedGenreName = remember(state.genres, state.selectedGenreId) {
        state.genres.firstOrNull { it.id == state.selectedGenreId }?.name
    }

    val filteredResults = remember(state.results, state.filter) {
        when (state.filter) {
            SearchFilter.ALL -> state.results
            SearchFilter.SUB -> state.results.filter { !it.isDub }
            SearchFilter.DUB -> state.results.filter { it.isDub }
            SearchFilter.ONGOING -> state.results.filter { it.animeStatus == AnimeStatus.ONGOING }
            SearchFilter.COMPLETED -> state.results.filter { it.animeStatus == AnimeStatus.COMPLETED }
        }
    }

    val activeAdvancedFilterCount = remember(state.selectedGenreId, state.typeFilter, state.filter, state.sortOrder) {
        var count = 0
        if (state.selectedGenreId != null) count++
        if (state.typeFilter != SearchTypeFilter.ALL) count++
        if (state.filter == SearchFilter.ONGOING || state.filter == SearchFilter.COMPLETED) count++
        if (state.sortOrder != SearchSortOrder.CHRONOLOGICAL) count++
        count
    }

    val hasAnyActiveFilter = activeAdvancedFilterCount > 0 || state.filter != SearchFilter.ALL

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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        "Cerca anime o sigle (aot, jjk...)",
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.primary) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Pulisci", tint = cs.onSurfaceVariant)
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
                    onSearch = {
                        keyboard?.hide()
                        onSearchSubmit(state.query)
                    },
                ),
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(
                onClick = {
                    keyboard?.hide()
                    onPickRandomAnime()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Casino, contentDescription = "Sorprendimi", modifier = Modifier.size(22.dp))
            }
        }

        state.expandedAliasHint?.let { alias ->
            Text(
                text = "Sigla riconosciuta → \"$alias\"",
                color = cs.primary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        if (state.hasSearched) {
            val quickLanguageFilters = remember {
                listOf(SearchFilter.ALL, SearchFilter.SUB, SearchFilter.DUB)
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
            ) {
                item {
                    val hasSheetFilters = activeAdvancedFilterCount > 0
                    FilterChip(
                        selected = hasSheetFilters,
                        onClick = { showFiltersSheet = true },
                        leadingIcon = {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = if (hasSheetFilters) "Filtri ($activeAdvancedFilterCount)" else "Filtri & Ordine",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.primaryContainer,
                            selectedLabelColor = cs.onPrimaryContainer,
                            selectedLeadingIconColor = cs.onPrimaryContainer,
                            containerColor = cs.surfaceContainer,
                            labelColor = cs.onSurface,
                            iconColor = cs.onSurfaceVariant,
                        ),
                        border = null,
                    )
                }

                items(quickLanguageFilters) { filter ->
                    val selected = state.filter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { onFilterChange(filter) },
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

                if (selectedGenreName != null) {
                    item {
                        FilterChip(
                            selected = true,
                            onClick = { onSelectGenre(null) },
                            label = { Text(selectedGenreName, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Rimuovi genere", modifier = Modifier.size(14.dp))
                            },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.secondaryContainer,
                                selectedLabelColor = cs.onSecondaryContainer,
                                selectedTrailingIconColor = cs.onSecondaryContainer,
                            ),
                            border = null,
                        )
                    }
                }

                if (state.typeFilter != SearchTypeFilter.ALL) {
                    item {
                        FilterChip(
                            selected = true,
                            onClick = { onTypeFilterChange(SearchTypeFilter.ALL) },
                            label = { Text(state.typeFilter.label, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Rimuovi formato", modifier = Modifier.size(14.dp))
                            },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.secondaryContainer,
                                selectedLabelColor = cs.onSecondaryContainer,
                                selectedTrailingIconColor = cs.onSecondaryContainer,
                            ),
                            border = null,
                        )
                    }
                }

                if (state.filter == SearchFilter.ONGOING || state.filter == SearchFilter.COMPLETED) {
                    item {
                        FilterChip(
                            selected = true,
                            onClick = { onFilterChange(SearchFilter.ALL) },
                            label = { Text(state.filter.label, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Rimuovi stato", modifier = Modifier.size(14.dp))
                            },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.secondaryContainer,
                                selectedLabelColor = cs.onSecondaryContainer,
                                selectedTrailingIconColor = cs.onSecondaryContainer,
                            ),
                            border = null,
                        )
                    }
                }

                if (hasAnyActiveFilter) {
                    item {
                        TextButton(
                            onClick = onClearFilters,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) {
                            Text("Reset", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        when {
            state.isLoading -> {
                LoadingPlaceholderBox(text = "Ricerca in corso...")
            }

            state.error != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ErrorRetryBox(message = state.error, onRetry = { onSearchSubmit(state.query) })
                }
            }

            state.hasSearched && filteredResults.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text(
                            text = if (state.results.isEmpty()) {
                                "Nessun risultato trovato"
                            } else {
                                "Nessun risultato con i filtri attivi"
                            },
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (hasAnyActiveFilter) {
                            Spacer(Modifier.height(10.dp))
                            FilledTonalButton(onClick = onClearFilters, shape = CircleShape) {
                                Text("Rimuovi filtri")
                            }
                        }
                    }
                }
            }

            !state.hasSearched -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    if (state.recentQueries.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Ricerche recenti",
                                color = cs.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            TextButton(onClick = onClearRecent) {
                                Text("Cancella", fontSize = 12.sp)
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.recentQueries.forEach { q ->
                                AssistChip(
                                    onClick = {
                                        keyboard?.hide()
                                        onSearchSubmit(q)
                                    },
                                    label = { Text(q, color = cs.onSurface) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.History,
                                            contentDescription = null,
                                            tint = cs.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    shape = CircleShape,
                                    colors = AssistChipDefaults.assistChipColors(containerColor = cs.surfaceContainerLow),
                                    border = null,
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    Text(
                        text = "Esplora per formato",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    val formatTypes = remember {
                        SearchTypeFilter.entries.filter { it != SearchTypeFilter.ALL }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        formatTypes.forEach { type ->
                            FormatExploreTile(
                                type = type,
                                onClick = {
                                    keyboard?.hide()
                                    onTypeFilterChange(type)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (state.genres.isNotEmpty()) {
                        Text(
                            text = "Esplora per genere",
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        val genreRows = remember(state.genres) { state.genres.chunked(2) }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 20.dp),
                        ) {
                            genreRows.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { genre ->
                                        Surface(
                                            onClick = {
                                                keyboard?.hide()
                                                onSelectGenre(genre.id)
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            color = cs.surfaceContainerLow,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(
                                                text = genre.name,
                                                color = cs.onSurface,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            )
                                        }
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                Text(
                    text = "${filteredResults.size} risultati • ${state.sortOrder.label}",
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                )
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredResults, key = { it.uniqueKey }) { anime ->
                        SearchResultRow(anime = anime, onClick = { onAnimeClick(anime) })
                    }
                }
            }
        }
    }

    if (showFiltersSheet) {
        SearchFiltersBottomSheet(
            filter = state.filter,
            typeFilter = state.typeFilter,
            sortOrder = state.sortOrder,
            genres = state.genres,
            selectedGenreId = state.selectedGenreId,
            onFilterChange = onFilterChange,
            onTypeFilterChange = onTypeFilterChange,
            onSortOrderChange = onSortOrderChange,
            onSelectGenre = onSelectGenre,
            onClearFilters = onClearFilters,
            onDismiss = { showFiltersSheet = false },
        )
    }
}

@Composable
private fun FormatExploreTile(
    type: SearchTypeFilter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val icon: ImageVector = when (type) {
        SearchTypeFilter.TV -> Icons.Rounded.LiveTv
        SearchTypeFilter.MOVIE -> Icons.Rounded.LocalMovies
        SearchTypeFilter.OVA -> Icons.Rounded.VideoLibrary
        SearchTypeFilter.ONA -> Icons.Rounded.Web
        SearchTypeFilter.ALL -> Icons.Rounded.LiveTv
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = type.label,
                color = cs.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SearchFiltersBottomSheet(
    filter: SearchFilter,
    typeFilter: SearchTypeFilter,
    sortOrder: SearchSortOrder,
    genres: List<GenreItem>,
    selectedGenreId: Int?,
    onFilterChange: (SearchFilter) -> Unit,
    onTypeFilterChange: (SearchTypeFilter) -> Unit,
    onSortOrderChange: (SearchSortOrder) -> Unit,
    onSelectGenre: (Int?) -> Unit,
    onClearFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Filtri e ordinamento",
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(
                    onClick = {
                        onClearFilters()
                        onDismiss()
                    },
                ) {
                    Text("Reset tutto", fontWeight = FontWeight.SemiBold)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ordina per", color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SearchSortOrder.entries.forEach { order ->
                        val selected = sortOrder == order
                        FilterChip(
                            selected = selected,
                            onClick = { onSortOrderChange(order) },
                            label = { Text(order.label, fontSize = 12.sp) },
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

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lingua e stato", color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SearchFilter.entries.forEach { item ->
                        val selected = filter == item
                        FilterChip(
                            selected = selected,
                            onClick = { onFilterChange(item) },
                            label = { Text(item.label, fontSize = 12.sp) },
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

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Formato", color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SearchTypeFilter.entries.forEach { type ->
                        val selected = typeFilter == type
                        FilterChip(
                            selected = selected,
                            onClick = { onTypeFilterChange(type) },
                            label = { Text(type.label, fontSize = 12.sp) },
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

            if (genres.isNotEmpty()) {
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Genere", color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        genres.forEach { genre ->
                            val selected = selectedGenreId == genre.id
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    onSelectGenre(if (selected) null else genre.id)
                                    onDismiss()
                                },
                                label = { Text(genre.name, fontSize = 12.sp) },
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
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    anime: AnimeItem,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = anime.displayImageUrl,
                contentDescription = anime.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(68.dp)
                    .height(98.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerHigh),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = anime.title,
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val metaParts = buildList {
                    add(anime.type)
                    anime.year?.let { yr ->
                        add(if (anime.season.isNotBlank()) "${anime.season} $yr" else yr.toString())
                    }
                }.joinToString(" • ")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgePill(
                        text = if (anime.isDub) "ITA" else anime.audioLabel.uppercase().take(3),
                        backgroundColor = if (anime.isDub) BadgeItaCoral else BadgeSubBlue,
                    )
                    Text(
                        text = metaParts,
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val epsStr = when {
                        anime.releasedEpisodes > 0 && anime.totalEpisodes != null && anime.totalEpisodes > 0 ->
                            "${anime.releasedEpisodes}/${anime.totalEpisodes} ep"
                        anime.releasedEpisodes > 0 -> "${anime.releasedEpisodes} ep"
                        else -> anime.status
                    }
                    Text(text = epsStr, color = cs.onSurfaceVariant, fontSize = 12.sp)

                    anime.score?.let { sc ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = StarAmber,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(text = sc, color = cs.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
