package com.carloj005.awanime.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.model.AnimeItem
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.ProfileBadge
import com.carloj005.awanime.data.model.ProfileExtendedStats
import com.carloj005.awanime.data.model.TrackerItem
import com.carloj005.awanime.data.model.TrackerStats
import com.carloj005.awanime.data.model.UserProfile
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.ui.theme.BadgeGreen
import com.carloj005.awanime.ui.theme.StarAmber
import java.io.File
import java.util.Locale

@Composable
fun AvatarPresetCircle(
    preset: AvatarPreset,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val c1 = Color((preset.primaryHex or 0xFF000000L).toInt())
    val c2 = Color((preset.secondaryHex or 0xFF000000L).toInt())
    val fontSp = (size.value * 0.44f).sp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(colors = listOf(c1, c2))),
    ) {
        Text(
            text = preset.symbol,
            fontSize = fontSp,
            color = Color.White,
        )
    }
}

@Composable
fun ProfileAvatarView(
    avatarUrl: String?,
    preset: AvatarPreset,
    displayName: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val rawUrl = avatarUrl?.trim().orEmpty()
    val coilModel: Any? = remember(rawUrl) {
        when {
            rawUrl.isBlank() -> null
            rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true) || rawUrl.startsWith("content://", true) -> rawUrl
            else -> {
                val pathOnly = rawUrl.substringBefore('?')
                val f = File(pathOnly)
                if (f.exists()) f else null
            }
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(cs.primaryContainer),
    ) {
        if (coilModel != null) {
            AsyncImage(
                model = coilModel,
                contentDescription = displayName.ifBlank { "Avatar profilo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AvatarPresetCircle(
                preset = preset,
                size = size,
            )
        }
    }
}

@Composable
fun ProfileHeroHeaderCard(
    profile: UserProfile,
    cloudState: CloudAccountUiState,
    hasUpdateAvailable: Boolean,
    bannerFallbackUrl: String?,
    totalAnimeCount: Int,
    onEditProfile: () -> Unit,
    onOpenCloudSheet: () -> Unit,
    onShareProfileCard: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val user = cloudState.user
    val effectiveName = profile.displayName.ifBlank {
        user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore('@')
            ?: "Il mio Profilo"
    }
    val effectiveBanner = profile.bannerUrl?.takeIf { it.isNotBlank() } ?: bannerFallbackUrl
    val effectiveAvatar = profile.avatarUrl?.takeIf { it.isNotBlank() } ?: user?.photoUrl

    val accentTop = Color((profile.avatarPreset.primaryHex or 0xFF000000L).toInt())
    val accentBot = Color((profile.avatarPreset.secondaryHex or 0xFF000000L).toInt())

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top visual banner + action buttons + overlapping avatar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(118.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(colors = listOf(accentTop, accentBot))),
                )
                if (!effectiveBanner.isNullOrBlank()) {
                    AsyncImage(
                        model = effectiveBanner,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.65f),
                                ),
                            )
                        ),
                )

                // Top-left account / cloud mode pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .clickable(onClick = onOpenCloudSheet)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    if (cloudState.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = Color.White,
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                user != null -> Icons.Rounded.CloudDone
                                cloudState.isConfigured -> Icons.Rounded.CloudQueue
                                else -> Icons.Rounded.Smartphone
                            },
                            contentDescription = null,
                            tint = if (user != null) BadgeGreen else Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = when {
                            cloudState.isSyncing -> "Sync..."
                            user != null -> "Cloud • ${user.providerLabel}"
                            cloudState.isConfigured -> "Locale • Collega Cloud"
                            else -> "Profilo Locale"
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // Top-right action icons: Share card, Edit profile, Settings
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = onShareProfileCard,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.50f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Condividi scheda profilo", modifier = Modifier.size(17.dp))
                    }
                    FilledTonalIconButton(
                        onClick = onEditProfile,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.50f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Modifica profilo", modifier = Modifier.size(17.dp))
                    }
                    FilledTonalIconButton(
                        onClick = onOpenSettings,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.50f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.size(34.dp),
                    ) {
                        if (hasUpdateAvailable) {
                            BadgedBox(badge = { Badge(containerColor = cs.error) }) {
                                Icon(Icons.Rounded.Settings, contentDescription = "Impostazioni", modifier = Modifier.size(17.dp))
                            }
                        } else {
                            Icon(Icons.Rounded.Settings, contentDescription = "Impostazioni", modifier = Modifier.size(17.dp))
                        }
                    }
                }

                // Avatar bottom-left inside banner edge + count badge bottom-right
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .border(2.5.dp, cs.surfaceContainer, CircleShape)
                            .clickable(onClick = onEditProfile),
                    ) {
                        ProfileAvatarView(
                            avatarUrl = effectiveAvatar,
                            preset = profile.avatarPreset,
                            displayName = effectiveName,
                            size = 66.dp,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = effectiveName,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val handleParts = buildList {
                            if (profile.username.isNotBlank()) add("@${profile.username}")
                            if (totalAnimeCount > 0) add("$totalAnimeCount anime")
                        }
                        if (handleParts.isNotEmpty()) {
                            Text(
                                text = handleParts.joinToString(" • "),
                                color = Color.White.copy(alpha = 0.86f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Optional bio + favorite character footer
            val hasBio = profile.bio.isNotBlank()
            val favChar = profile.favoriteCharacter?.takeIf { it.name.isNotBlank() }
            if (hasBio || favChar != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (hasBio) {
                        Text(
                            text = profile.bio,
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    favChar?.let { ch ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHigh)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            if (!ch.imageUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = ch.imageUrl,
                                    contentDescription = ch.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = StarAmber,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Text(
                                text = buildString {
                                    append("Personaggio: ${ch.name}")
                                    if (ch.showTitle.isNotBlank()) append(" (${ch.showTitle})")
                                },
                                color = cs.onSurface,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileShowcaseRow(
    showcaseItems: List<TrackerItem>,
    isAutoSuggested: Boolean,
    onEditShowcase: () -> Unit,
    onOpenAnime: (AnimeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (showcaseItems.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = Color(0xFFFF4081),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isAutoSuggested) "Top 3 Anime (automatici)" else "I miei Anime del Cuore",
                    color = cs.onBackground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            TextButton(
                onClick = onEditShowcase,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp),
            ) {
                Text("Personalizza", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            showcaseItems.take(3).forEachIndexed { idx, item ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenAnime(item.anime) },
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp),
                        ) {
                            AsyncImage(
                                model = item.anime.displayImageUrl,
                                contentDescription = item.anime.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            item.entry.userRating?.let { rating ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.75f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = StarAmber,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Spacer(Modifier.width(2.dp))
                                    Text(
                                        text = rating.toString(),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                        Text(
                            text = item.anime.title,
                            color = cs.onSurface,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileDnaAndBadgesCard(
    stats: TrackerStats,
    extendedStats: ProfileExtendedStats,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
    collapsible: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val isExpanded = if (collapsible) expanded else true
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ProfileStatColumn(
                    value = stats.formattedWatchTime(),
                    label = "Tempo",
                    valueColor = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                ProfileStatColumn(
                    value = stats.totalEpisodesWatched.toString(),
                    label = "Episodi",
                    valueColor = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                ProfileStatColumn(
                    value = stats.completedSeriesCount.toString(),
                    label = "Completati",
                    valueColor = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                ProfileStatColumn(
                    value = stats.averageRating?.let { String.format(Locale.US, "%.1f ★", it) } ?: "—",
                    label = "Media voto",
                    valueColor = if (stats.averageRating != null) StarAmber else cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.35f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (collapsible) Modifier.clickable(onClick = onToggleExpanded) else Modifier)
                    .padding(top = 8.dp, bottom = 2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "DNA Anime & Traguardi (${extendedStats.unlockedBadgeCount}/${extendedStats.badges.size})",
                        color = cs.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (collapsible) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "Comprimi" else "Espandi",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    if (extendedStats.topGenres.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Top 5 Generi più visti",
                                color = cs.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            extendedStats.topGenres.forEach { g ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = g.genre,
                                        color = cs.onSurface,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(86.dp),
                                    )
                                    LinearProgressIndicator(
                                        progress = { g.fractionOfTop },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(6.dp)
                                            .clip(CircleShape),
                                        color = cs.primary,
                                        trackColor = cs.surfaceContainerHigh,
                                    )
                                    Text(
                                        text = "${g.seriesCount} serie",
                                        color = cs.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        modifier = Modifier.width(50.dp),
                                        textAlign = TextAlign.End,
                                    )
                                }
                            }
                        }
                    }

                    if (stats.ratedCount > 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Distribuzione Voti (${stats.ratedCount} valutazioni)",
                                color = cs.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.Bottom,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp),
                            ) {
                                extendedStats.ratingBuckets.forEach { bucket ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.7f)
                                                .height((bucket.fractionOfMax * 34f).dp.coerceAtLeast(3.dp))
                                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                .background(
                                                    if (bucket.count > 0) StarAmber else cs.surfaceContainerHigh
                                                ),
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = bucket.rating.toString(),
                                            color = if (bucket.count > 0) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.6f),
                                            fontSize = 10.sp,
                                            fontWeight = if (bucket.count > 0) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Traguardi Profilo",
                            color = cs.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            extendedStats.badges.forEach { badge ->
                                ProfileMilestoneChip(badge = badge)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileStatColumn(
    value: String,
    label: String,
    valueColor: Color,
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
private fun ProfileMilestoneChip(badge: ProfileBadge) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (badge.unlocked) cs.primaryContainer.copy(alpha = 0.72f) else cs.surfaceContainerHigh.copy(alpha = 0.55f),
        border = if (badge.unlocked) BorderStroke(1.dp, cs.primary.copy(alpha = 0.6f)) else null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        ) {
            Text(text = badge.iconSymbol, fontSize = 14.sp)
            Column {
                Text(
                    text = badge.title,
                    color = if (badge.unlocked) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (badge.unlocked) "Sbloccato" else badge.progressText,
                    color = if (badge.unlocked) BadgeGreen else cs.onSurfaceVariant.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditBottomSheet(
    profile: UserProfile,
    cloudPhotoUrl: String?,
    libraryAnime: List<AnimeItem>,
    onDismiss: () -> Unit,
    onPickGalleryAvatar: (Uri, (String?) -> Unit) -> Unit,
    onSave: (
        displayName: String,
        username: String,
        bio: String,
        avatarPreset: AvatarPreset,
        avatarUrl: String?,
        bannerUrl: String?,
        favoriteCharacter: FavoriteCharacterInfo?,
    ) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden },
    )
    val blockSheetDragDown = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = if (available.y > 0f) Offset(0f, available.y) else Offset.Zero

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity = if (available.y > 0f) Velocity(0f, available.y) else Velocity.Zero
        }
    }
    var displayName by remember(profile) { mutableStateOf(profile.displayName) }
    var username by remember(profile) { mutableStateOf(profile.username) }
    var bio by remember(profile) { mutableStateOf(profile.bio) }
    var avatarPreset by remember(profile) { mutableStateOf(profile.avatarPreset) }
    var avatarUrl by remember(profile) { mutableStateOf(profile.avatarUrl) }
    var bannerUrl by remember(profile) { mutableStateOf(profile.bannerUrl) }
    var favCharName by remember(profile) { mutableStateOf(profile.favoriteCharacter?.name.orEmpty()) }
    var favCharShow by remember(profile) { mutableStateOf(profile.favoriteCharacter?.showTitle.orEmpty()) }
    var isImportingPhoto by remember { mutableStateOf(false) }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            isImportingPhoto = true
            onPickGalleryAvatar(uri) { savedPath ->
                isImportingPhoto = false
                if (!savedPath.isNullOrBlank()) {
                    avatarUrl = savedPath
                }
            }
        }
    }

    val avatarCandidates = remember(libraryAnime) {
        libraryAnime
            .filter { !it.displayImageUrl.isNullOrBlank() }
            .distinctBy { it.id.ifBlank { it.uniqueKey } }
            .take(16)
    }

    val bannerCandidates = remember(libraryAnime) {
        libraryAnime
            .filter { !it.displayBannerUrl.isNullOrBlank() }
            .distinctBy { it.id.ifBlank { it.uniqueKey } }
            .sortedByDescending {
                when {
                    !it.bannerUrl.isNullOrBlank() -> 2
                    !it.coverUrl.isNullOrBlank() -> 1
                    else -> 0
                }
            }
            .take(40)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = cs.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .nestedScroll(blockSheetDragDown)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Personalizza Profilo",
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = cs.onSurfaceVariant,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ProfileAvatarView(
                    avatarUrl = avatarUrl,
                    preset = avatarPreset,
                    displayName = displayName,
                    size = 66.dp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = { galleryPicker.launch("image/*") },
                        enabled = !isImportingPhoto,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isImportingPhoto) "Caricamento..." else "Foto da Galleria", fontSize = 12.sp)
                    }
                    if (!cloudPhotoUrl.isNullOrBlank() && avatarUrl != cloudPhotoUrl) {
                        TextButton(
                            onClick = { avatarUrl = cloudPhotoUrl },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                        ) {
                            Text("Usa foto Google", fontSize = 11.sp)
                        }
                    }
                }
            }

            Text(
                text = "Avatar stile Anime (o scegli sotto la copertina di una tua serie)",
                color = cs.onSurfaceVariant,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AvatarPreset.entries) { preset ->
                    val isSel = avatarUrl.isNullOrBlank() && avatarPreset == preset
                    Surface(
                        onClick = {
                            avatarUrl = null
                            avatarPreset = preset
                        },
                        shape = CircleShape,
                        border = if (isSel) BorderStroke(2.dp, cs.primary) else null,
                    ) {
                        AvatarPresetCircle(
                            preset = preset,
                            size = 42.dp,
                            modifier = Modifier.padding(2.dp),
                        )
                    }
                }
                items(avatarCandidates, key = { "av_${it.uniqueKey}" }) { anime ->
                    val img = anime.displayImageUrl ?: return@items
                    val isSel = avatarUrl == img
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(cs.surfaceContainerHigh)
                            .border(
                                width = if (isSel) 2.dp else 0.dp,
                                color = if (isSel) cs.primary else Color.Transparent,
                                shape = CircleShape,
                            )
                            .clickable { avatarUrl = img },
                    ) {
                        AsyncImage(
                            model = img,
                            contentDescription = anime.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(50) },
                label = { Text("Nickname visualizzato") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = username,
                onValueChange = { username = it.take(30) },
                label = { Text("Username (@handle opzionale)") },
                prefix = { Text("@") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(180) },
                label = { Text("Bio o motto anime (opzionale)") },
                minLines = 2,
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = favCharName,
                    onValueChange = { favCharName = it.take(60) },
                    label = { Text("Personaggio preferito") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = favCharShow,
                    onValueChange = { favCharShow = it.take(60) },
                    label = { Text("Anime") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            if (bannerCandidates.isNotEmpty()) {
                val accentTop = Color((avatarPreset.primaryHex or 0xFF000000L).toInt())
                val accentBot = Color((avatarPreset.secondaryHex or 0xFF000000L).toInt())
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                        Text("Sfondo Banner Profilo", color = cs.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (!bannerUrl.isNullOrBlank()) {
                        TextButton(
                            onClick = { bannerUrl = null },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                        ) {
                            Text("Predefinito", fontSize = 11.sp)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(colors = listOf(accentTop, accentBot))),
                ) {
                    if (!bannerUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = bannerUrl,
                            contentDescription = "Anteprima sfondo banner",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.55f),
                                    ),
                                )
                            ),
                    )
                    Text(
                        text = if (bannerUrl.isNullOrBlank()) "Sfondo automatico" else "Anteprima sfondo selezionato",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(bannerCandidates, key = { "bn_${it.uniqueKey}" }) { anime ->
                        val url = anime.displayBannerUrl ?: return@items
                        val isSel = bannerUrl == url
                        Box(
                            modifier = Modifier
                                .width(104.dp)
                                .height(58.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(cs.surfaceContainerHigh)
                                .border(
                                    width = if (isSel) 2.5.dp else 0.dp,
                                    color = if (isSel) cs.primary else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { bannerUrl = url },
                        ) {
                            AsyncImage(
                                model = url,
                                contentDescription = anime.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (isSel) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selezionato",
                                    tint = cs.primary,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(cs.surface),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Annulla")
                }
                Button(
                    onClick = {
                        val charInfo = favCharName.trim().takeIf { it.isNotBlank() }?.let { n ->
                            FavoriteCharacterInfo(
                                name = n,
                                showTitle = favCharShow.trim(),
                                imageUrl = profile.favoriteCharacter?.takeIf {
                                    it.name.equals(n, ignoreCase = true)
                                }?.imageUrl,
                            )
                        }
                        onSave(
                            displayName,
                            username,
                            bio,
                            avatarPreset,
                            avatarUrl,
                            bannerUrl,
                            charInfo,
                        )
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Salva Profilo", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShowcasePickerBottomSheet(
    allItems: List<TrackerItem>,
    initialKeys: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedKeys = remember(initialKeys) {
        mutableStateListOf<String>().apply { addAll(initialKeys.take(3)) }
    }
    var filterQuery by remember { mutableStateOf("") }
    val candidates = remember(allItems, filterQuery) {
        val q = filterQuery.trim().lowercase(Locale.ROOT)
        allItems
            .distinctBy { it.anime.id.ifBlank { it.uniqueKey } }
            .filter { q.isEmpty() || q in it.anime.title.lowercase(Locale.ROOT) }
            .sortedWith(
                compareByDescending<TrackerItem> { it.uniqueKey in selectedKeys }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { it.entry.userRating ?: 0 }
                    .thenBy { it.anime.title.lowercase(Locale.ROOT) }
            )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "I miei Anime del Cuore (${selectedKeys.size}/3)",
                    color = cs.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                if (selectedKeys.isNotEmpty()) {
                    TextButton(onClick = { selectedKeys.clear() }) {
                        Text("Auto", fontSize = 12.sp)
                    }
                }
            }
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("Filtra anime...") },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
            ) {
                items(candidates, key = { it.uniqueKey }) { item ->
                    val isSel = item.uniqueKey in selectedKeys
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSel) cs.primaryContainer else cs.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isSel) {
                                    selectedKeys.remove(item.uniqueKey)
                                } else if (selectedKeys.size < 3) {
                                    selectedKeys.add(item.uniqueKey)
                                }
                            },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp),
                        ) {
                            AsyncImage(
                                model = item.anime.displayImageUrl,
                                contentDescription = item.anime.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(42.dp)
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.anime.title,
                                    color = if (isSel) cs.onPrimaryContainer else cs.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(item.status.label)
                                        item.entry.userRating?.let { append(" • ★$it/10") }
                                    },
                                    color = if (isSel) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                                    fontSize = 11.sp,
                                )
                            }
                            if (isSel) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "Selezionato",
                                    tint = cs.primary,
                                )
                            }
                        }
                    }
                }
            }
            Button(
                onClick = { onSave(selectedKeys.toList()) },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Conferma Vetrina", fontWeight = FontWeight.Bold)
            }
        }
    }
}
