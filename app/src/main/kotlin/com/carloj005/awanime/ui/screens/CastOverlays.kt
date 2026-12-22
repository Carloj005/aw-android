package com.carloj005.awanime.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Airplay
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.cast.CastDevice
import com.carloj005.awanime.data.cast.CastPlaybackState
import com.carloj005.awanime.data.cast.CastProtocol
import com.carloj005.awanime.data.cast.CastSessionUiState
import com.carloj005.awanime.data.model.SkipSegment
import com.carloj005.awanime.data.model.formatTimeMs
import com.carloj005.awanime.ui.components.BadgePill
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastDevicePickerBottomSheet(
    castState: CastSessionUiState,
    onRescan: () -> Unit,
    onSelectDevice: (CastDevice) -> Unit,
    onStartWebReceiver: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (castState.isConnected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Trasmetti su TV",
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Android TV, Samsung/LG (DLNA) e Apple TV — stream diretto",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = onRescan, enabled = !castState.isScanning) {
                    if (castState.isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Cerca dispositivi", tint = cs.primary)
                    }
                }
            }

            castState.errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        color = cs.onErrorContainer,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            castState.activeDevice?.let { active ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Rounded.CastConnected, contentDescription = null, tint = cs.onPrimaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connesso a ${active.name}",
                                color = cs.onPrimaryContainer,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = castState.statusHint ?: active.protocol.label,
                                color = cs.onPrimaryContainer.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                onDisconnect()
                                onDismiss()
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Disconnetti", fontSize = 12.sp)
                        }
                    }
                }
            }

            if (castState.discoveredDevices.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (castState.isScanning) {
                                "Ricerca Smart TV sulla rete Wi-Fi..."
                            } else {
                                "Nessuna TV rilevata automaticamente"
                            },
                            color = cs.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Assicurati che telefono e TV siano collegati allo stesso Wi-Fi, oppure usa Browser Smart TV qui sotto.",
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    castState.discoveredDevices.forEach { device ->
                        val isCurrent = castState.activeDevice?.id == device.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) cs.primaryContainer else cs.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectDevice(device)
                                    onDismiss()
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Icon(
                                    imageVector = when (device.protocol) {
                                        CastProtocol.CHROMECAST -> Icons.Rounded.Cast
                                        CastProtocol.AIRPLAY -> Icons.Rounded.Airplay
                                        CastProtocol.DLNA -> Icons.Rounded.Tv
                                        CastProtocol.WEB_RECEIVER -> Icons.Rounded.Language
                                    },
                                    contentDescription = null,
                                    tint = if (isCurrent) cs.onPrimaryContainer else cs.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.name,
                                        color = if (isCurrent) cs.onPrimaryContainer else cs.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = device.model.ifBlank { device.protocol.label },
                                        color = if (isCurrent) {
                                            cs.onPrimaryContainer.copy(alpha = 0.8f)
                                        } else {
                                            cs.onSurfaceVariant
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                BadgePill(
                                    text = device.protocol.badge,
                                    backgroundColor = cs.secondaryContainer,
                                    contentColor = cs.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            // Universal fallback: Built-in Zero-Transcode Smart TV Browser Receiver
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Browser Smart TV (Universale)",
                                color = cs.onSurface,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "Funziona su Samsung, LG, Fire TV, console e PC senza app esterne",
                                color = cs.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    val webUrl = castState.webCastUrl
                    if (!webUrl.isNullOrBlank()) {
                        Text(
                            text = webUrl,
                            color = cs.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cb?.setPrimaryClip(ClipData.newPlainText("AW Anime TV", webUrl))
                                    Toast.makeText(context, "Indirizzo TV copiato!", Toast.LENGTH_SHORT).show()
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copia link", fontSize = 12.sp)
                            }
                            FilledTonalButton(
                                onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, webUrl)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Condividi link Smart TV"))
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Condividi", fontSize = 12.sp)
                            }
                        }
                    } else {
                        Button(
                            onClick = onStartWebReceiver,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Avvia link per Browser TV", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ActiveCastRemoteOverlay(
    animeTitle: String,
    episodeNumber: String,
    posterUrl: String?,
    castState: CastSessionUiState,
    hasPreviousEpisode: Boolean,
    hasNextEpisode: Boolean,
    activeSkipSegment: SkipSegment? = null,
    seekFeedback: String? = null,
    onBack: () -> Unit,
    onOpenDevicePicker: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onSkipSegment: ((SkipSegment) -> Unit)? = null,
    onFallbackSkip85: (() -> Unit)? = null,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val device = castState.activeDevice ?: return
    var isDraggingSlider by remember(device.id, episodeNumber) { mutableStateOf(false) }
    var dragFraction by remember(device.id, episodeNumber) { mutableFloatStateOf(0f) }

    // Safety guard: if an Android gesture interrupts a Slider drag before onValueChangeFinished,
    // unlock dragging automatically so the timeline never freezes.
    LaunchedEffect(isDraggingSlider, dragFraction) {
        if (isDraggingSlider) {
            delay(3_000L)
            isDraggingSlider = false
        }
    }

    val durMs = castState.durationMs.coerceAtLeast(0L)
    val posMs = castState.positionMs.coerceAtLeast(0L)
    val currentFraction = if (isDraggingSlider) {
        dragFraction
    } else if (durMs > 0L) {
        (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B0D14)),
    ) {
        if (!posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.72f),
                            Color(0xFF0B0D14).copy(alpha = 0.88f),
                            Color.Black.copy(alpha = 0.94f),
                        ),
                    )
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Indietro", tint = Color.White)
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = animeTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Episodio $episodeNumber • ${device.name} (${device.protocol.badge})",
                        color = cs.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onOpenDevicePicker,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.CastConnected, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cambia TV", color = Color.White, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onDisconnect,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = cs.errorContainer, contentColor = cs.onErrorContainer),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Disconnetti", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Center status + controls
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (!seekFeedback.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = cs.primaryContainer,
                    ) {
                        Text(
                            text = seekFeedback,
                            color = cs.onPrimaryContainer,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        )
                    }
                } else if (castState.playbackState == CastPlaybackState.CONNECTING ||
                    castState.playbackState == CastPlaybackState.BUFFERING
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = cs.primary)
                        Text(
                            text = if (castState.playbackState == CastPlaybackState.CONNECTING) {
                                "Connessione a ${device.name}..."
                            } else {
                                castState.statusHint ?: "Caricamento su ${device.name}..."
                            },
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 13.sp,
                        )
                    }
                } else if (!castState.commandFeedback.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.errorContainer.copy(alpha = 0.92f),
                    ) {
                        Text(
                            text = castState.commandFeedback,
                            color = cs.onErrorContainer,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    castState.statusHint?.let { hint ->
                        Text(
                            text = hint,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onPreviousEpisode, enabled = hasPreviousEpisode) {
                        Icon(
                            Icons.Rounded.SkipPrevious,
                            contentDescription = "Episodio precedente",
                            tint = if (hasPreviousEpisode) Color.White else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    IconButton(onClick = onRewind10) {
                        Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = cs.primary,
                            contentColor = cs.onPrimary,
                        ),
                        modifier = Modifier.size(60.dp),
                    ) {
                        Icon(
                            imageVector = if (castState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (castState.isPlaying) "Pausa" else "Riproduci",
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    IconButton(onClick = onForward10) {
                        Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = onNextEpisode, enabled = hasNextEpisode) {
                        Icon(
                            Icons.Rounded.SkipNext,
                            contentDescription = "Episodio successivo",
                            tint = if (hasNextEpisode) Color.White else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }

            // Bottom timeline + Smart Skip / +85s + optional TV volume slider
            Column(modifier = Modifier.fillMaxWidth()) {
                if (activeSkipSegment != null && onSkipSegment != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = { onSkipSegment(activeSkipSegment) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF0E1018),
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(activeSkipSegment.kind.label, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                } else if (onFallbackSkip85 != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        FilledTonalButton(
                            onClick = onFallbackSkip85,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("+85s", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val displayPos = if (isDraggingSlider && durMs > 0L) (dragFraction * durMs).toLong() else posMs
                    Text(formatTimeMs(displayPos), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = currentFraction,
                        onValueChange = {
                            isDraggingSlider = true
                            dragFraction = it
                        },
                        onValueChangeFinished = {
                            if (durMs > 0L) {
                                onSeekTo((dragFraction * durMs).toLong())
                            }
                            isDraggingSlider = false
                        },
                        enabled = durMs > 0L,
                        colors = SliderDefaults.colors(
                            thumbColor = cs.primary,
                            activeTrackColor = cs.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(formatTimeMs(durMs), color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                }

                if (device.supportsRemoteVolume) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Volume TV",
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp),
                        )
                        Slider(
                            value = castState.volume,
                            onValueChange = onVolumeChange,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color.White.copy(alpha = 0.85f),
                                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CastErrorBanner(
    errorMessage: String,
    onOpenPicker: () -> Unit,
    onStartWebReceiver: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.errorContainer.copy(alpha = 0.96f),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = cs.onErrorContainer,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Connessione TV non riuscita",
                        color = cs.onErrorContainer,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = errorMessage,
                        color = cs.onErrorContainer.copy(alpha = 0.92f),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = cs.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onOpenPicker,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text("Riprova / Cambia TV", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onStartWebReceiver,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text("Browser Smart TV", color = cs.onErrorContainer, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun AirPlayPinDialog(
    device: CastDevice,
    prompt: String,
    isPassword: Boolean,
    isSubmitting: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var code by remember(device.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onCancel() },
        icon = {
            Icon(
                imageVector = if (isPassword) Icons.Rounded.Lock else Icons.Rounded.Airplay,
                contentDescription = null,
                tint = cs.primary,
            )
        },
        title = {
            Text(
                text = if (isPassword) "Password AirPlay" else "Codice AirPlay",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { raw ->
                        code = if (isPassword) raw.take(64) else raw.filter { it.isDigit() }.take(8)
                    },
                    label = { Text(if (isPassword) "Password" else "Codice a 4 cifre") },
                    singleLine = true,
                    enabled = !isSubmitting,
                    visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (code.isNotBlank() && !isSubmitting) onSubmit(code) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Il codice ti verrà chiesto solo questa prima volta: una volta abbinata la Apple TV, AW Anime si collegherà in automatico con 1 tap.",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(code) },
                enabled = code.isNotBlank() && !isSubmitting,
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = cs.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("Connetti")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !isSubmitting) {
                Text("Annulla")
            }
        },
    )
}
