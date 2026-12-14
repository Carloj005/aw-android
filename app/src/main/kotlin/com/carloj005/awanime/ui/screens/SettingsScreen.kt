package com.carloj005.awanime.ui.screens

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carloj005.awanime.BuildConfig
import com.carloj005.awanime.data.integrations.BugReportHelper
import com.carloj005.awanime.data.integrations.ReportKind
import com.carloj005.awanime.data.model.AppSettings
import com.carloj005.awanime.data.model.ThemeMode
import com.carloj005.awanime.data.model.formatBytes
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.ui.UpdateUiState
import com.carloj005.awanime.ui.components.AccountCloudSyncSettingsRow

sealed interface SettingsEvent {
    data object NavigateBack : SettingsEvent
    data class SignInWithGoogle(val activityContext: Context) : SettingsEvent
    data class SignInWithEmail(val email: String, val password: String) : SettingsEvent
    data class SignUpWithEmail(val email: String, val password: String, val displayName: String) : SettingsEvent
    data class ResetPassword(val email: String) : SettingsEvent
    data object SyncCloudNow : SettingsEvent
    data class ToggleCloudAutoSync(val enabled: Boolean) : SettingsEvent
    data object SignOutCloud : SettingsEvent
    data object DeleteCloudDataOnly : SettingsEvent
    data object DeleteCloudAccountAndData : SettingsEvent
    data object ClearCloudError : SettingsEvent
    data class ChangeThemeMode(val mode: ThemeMode) : SettingsEvent
    data class ToggleDynamicColors(val enabled: Boolean) : SettingsEvent
    data class ToggleAutoSkipIntro(val enabled: Boolean) : SettingsEvent
    data class ToggleAutoSkipOutro(val enabled: Boolean) : SettingsEvent
    data class ToggleAutoPip(val enabled: Boolean) : SettingsEvent
    data class ToggleWifiOnlyDownloads(val enabled: Boolean) : SettingsEvent
    data class ToggleFavoriteNotifications(val enabled: Boolean) : SettingsEvent
    data class ChangeNotifyIntervalHours(val hours: Int) : SettingsEvent
    data object CheckFavoriteEpisodesNow : SettingsEvent
    data class ToggleSuiteTvQuickAction(val enabled: Boolean) : SettingsEvent
    data object ExportSuiteTvHistory : SettingsEvent
    data object ImportSuiteTvHistory : SettingsEvent
    data object OpenSuiteTv : SettingsEvent
    data object OpenSupportedLinksSettings : SettingsEvent
    data class ToggleAutoCheckUpdates(val enabled: Boolean) : SettingsEvent
    data object CheckUpdatesNow : SettingsEvent
    data object OpenUpdateDialog : SettingsEvent
    data object ExportBackup : SettingsEvent
    data object ImportBackup : SettingsEvent
    data object ClearCache : SettingsEvent
    data class SubmitBugReport(
        val kind: ReportKind,
        val title: String,
        val description: String,
        val onDone: (Boolean) -> Unit,
    ) : SettingsEvent
    data class ShowFeedback(val message: String) : SettingsEvent
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    cloudState: CloudAccountUiState,
    updateState: UpdateUiState,
    cacheBytes: Long,
    activeDomain: String,
    feedbackMessage: String?,
    onConsumeFeedback: () -> Unit,
    isCheckingFavorites: Boolean,
    isImportingSuiteTv: Boolean,
    isExportingSuiteTv: Boolean,
    suiteTvSyncProgress: String?,
    isSubmittingBugReport: Boolean,
    isSuiteTvInstalled: Boolean,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showBugReportDialog by rememberSaveable { mutableStateOf(false) }
    var showSuiteTvSheet by rememberSaveable { mutableStateOf(false) }
    var showSecurityDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage ?: return@LaunchedEffect
        onConsumeFeedback()
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(
            message = msg,
            duration = SnackbarDuration.Short,
            withDismissAction = true,
        )
    }

    if (showSuiteTvSheet) {
        SuiteTvSettingsBottomSheet(
            settings = settings,
            isSuiteTvInstalled = isSuiteTvInstalled,
            isImportingSuiteTv = isImportingSuiteTv,
            isExportingSuiteTv = isExportingSuiteTv,
            suiteTvSyncProgress = suiteTvSyncProgress,
            onEvent = onEvent,
            onDismiss = { showSuiteTvSheet = false },
        )
    }

    if (showSecurityDialog) {
        SecurityInfoDialog(onDismiss = { showSecurityDialog = false })
    }

    if (showBugReportDialog) {
        BugReportDialog(
            activeDomain = activeDomain,
            isSubmitting = isSubmittingBugReport,
            onDismiss = { if (!isSubmittingBugReport) showBugReportDialog = false },
            onSubmitAnonymous = { kind, title, desc ->
                onEvent(
                    SettingsEvent.SubmitBugReport(
                        kind = kind,
                        title = title,
                        description = desc,
                        onDone = { success ->
                            if (success) showBugReportDialog = false
                        },
                    )
                )
            },
            onShareReport = { kind, title, desc ->
                BugReportHelper.shareReport(context, kind, title, desc, activeDomain)
            },
            onCopyReport = { kind, title, desc ->
                val copied = BugReportHelper.copyReportToClipboard(context, kind, title, desc, activeDomain)
                onEvent(
                    SettingsEvent.ShowFeedback(
                        if (copied) "Report diagnostico copiato negli appunti!"
                        else "Impossibile copiare il report."
                    )
                )
            },
            onSubmitGitHub = { kind, title, desc ->
                val opened = BugReportHelper.openGitHubIssueForm(context, kind, title, desc, activeDomain)
                showBugReportDialog = false
                if (!opened) {
                    onEvent(SettingsEvent.ShowFeedback("Impossibile aprire il browser: usa 'Copia' o 'Condividi'."))
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = cs.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.background)
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onEvent(SettingsEvent.NavigateBack) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Indietro", tint = cs.onBackground)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Impostazioni",
                    color = cs.onBackground,
                    style = MaterialTheme.typography.headlineSmall,
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // 1. Account, Sync & Backup
                item(key = "group_account_backup") {
                    SettingsPreferenceGroup(title = "Account, Sync & Backup") {
                        AccountCloudSyncSettingsRow(
                            cloudState = cloudState,
                            autoSyncEnabled = settings.cloudAutoSyncEnabled,
                            onSignInGoogle = { onEvent(SettingsEvent.SignInWithGoogle(context)) },
                            onSignInEmail = { email, pwd -> onEvent(SettingsEvent.SignInWithEmail(email, pwd)) },
                            onSignUpEmail = { email, pwd, name ->
                                onEvent(SettingsEvent.SignUpWithEmail(email, pwd, name))
                            },
                            onResetPassword = { email -> onEvent(SettingsEvent.ResetPassword(email)) },
                            onSyncNow = { onEvent(SettingsEvent.SyncCloudNow) },
                            onToggleAutoSync = { onEvent(SettingsEvent.ToggleCloudAutoSync(it)) },
                            onSignOut = { onEvent(SettingsEvent.SignOutCloud) },
                            onDeleteCloudDataOnly = { onEvent(SettingsEvent.DeleteCloudDataOnly) },
                            onDeleteAccountAndData = { onEvent(SettingsEvent.DeleteCloudAccountAndData) },
                            onClearError = { onEvent(SettingsEvent.ClearCloudError) },
                        )
                        SettingsGroupDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column {
                                Text(
                                    text = "Backup Locale JSON",
                                    color = cs.onSurface,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Esporta o ripristina libreria, preferiti, notifiche e profilo senza account",
                                    color = cs.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onEvent(SettingsEvent.ExportBackup) },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Esporta", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                FilledTonalButton(
                                    onClick = { onEvent(SettingsEvent.ImportBackup) },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Importa", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        SettingsGroupDivider()
                        val suiteTvSubtitle = when {
                            !suiteTvSyncProgress.isNullOrBlank() -> suiteTvSyncProgress
                            isImportingSuiteTv -> "Importazione archivio Suite TV in corso..."
                            isExportingSuiteTv -> "Esportazione archivio Suite TV in corso..."
                            isSuiteTvInstalled -> "App rilevata • Importa o esporta .zip"
                            else -> "Importa o esporta archivio nativo .zip"
                        }
                        SettingsNavigationRow(
                            icon = Icons.Rounded.Tv,
                            title = "Integrazione Suite TV",
                            subtitle = suiteTvSubtitle,
                            highlightSubtitle = !suiteTvSyncProgress.isNullOrBlank() || isImportingSuiteTv || isExportingSuiteTv,
                            onClick = { showSuiteTvSheet = true },
                        )
                    }
                }

                // 2. Aspetto & Player
                item(key = "group_appearance_player") {
                    SettingsPreferenceGroup(title = "Aspetto & Player") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Tema applicazione",
                                color = cs.onSurface,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                ThemeMode.entries.forEachIndexed { index, mode ->
                                    SegmentedButton(
                                        selected = settings.themeMode == mode,
                                        onClick = { onEvent(SettingsEvent.ChangeThemeMode(mode)) },
                                        shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                                    ) {
                                        Text(mode.label, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            SettingsGroupDivider()
                            SettingsSwitchRow(
                                title = "Colori dinamici Material You",
                                subtitle = "Adatta l'interfaccia ai colori dello sfondo di Android",
                                checked = settings.dynamicColors,
                                onCheckedChange = { onEvent(SettingsEvent.ToggleDynamicColors(it)) },
                            )
                        }
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            title = "Auto-Skip Sigla (OP)",
                            subtitle = "Salta automaticamente l'intro rilevata da VixCloud / AniSkip",
                            checked = settings.autoSkipIntro,
                            onCheckedChange = { onEvent(SettingsEvent.ToggleAutoSkipIntro(it)) },
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            title = "Auto-Skip Outro (ED)",
                            subtitle = "Salta la sigla finale e prepara il prossimo episodio",
                            checked = settings.autoSkipOutro,
                            onCheckedChange = { onEvent(SettingsEvent.ToggleAutoSkipOutro(it)) },
                        )
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            title = "Picture-in-Picture automatico (PiP)",
                            subtitle = "Continua in finestra flottante quando torni alla Home",
                            checked = settings.autoPipEnabled,
                            onCheckedChange = { onEvent(SettingsEvent.ToggleAutoPip(it)) },
                        )
                    }
                }

                // 3. Notifiche, Rete & Memoria
                item(key = "group_notifications_network") {
                    val intervals = listOf(1, 3, 6, 12)
                    SettingsPreferenceGroup(title = "Notifiche, Rete & Memoria") {
                        SettingsSwitchRow(
                            title = "Avvisi nuovi episodi e stagioni",
                            subtitle = "Controlla gli anime con campanella attiva e rileva nuove stagioni",
                            checked = settings.notifyFavoriteEpisodes,
                            onCheckedChange = { onEvent(SettingsEvent.ToggleFavoriteNotifications(it)) },
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (settings.notifyFavoriteEpisodes) {
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    intervals.forEachIndexed { idx, hours ->
                                        SegmentedButton(
                                            selected = settings.notifyCheckIntervalHours == hours,
                                            onClick = { onEvent(SettingsEvent.ChangeNotifyIntervalHours(hours)) },
                                            shape = SegmentedButtonDefaults.itemShape(idx, intervals.size),
                                        ) {
                                            Text("${hours}h", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            FilledTonalButton(
                                onClick = { onEvent(SettingsEvent.CheckFavoriteEpisodesNow) },
                                enabled = !isCheckingFavorites,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                if (isCheckingFavorites) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Controlla anime seguiti ora", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        SettingsGroupDivider()
                        SettingsSwitchRow(
                            title = "Download solo su Wi-Fi",
                            subtitle = "Impedisce i download MP4 1080p su rete dati mobile",
                            checked = settings.wifiOnlyDownloads,
                            onCheckedChange = { onEvent(SettingsEvent.ToggleWifiOnlyDownloads(it)) },
                        )
                        SettingsGroupDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Link supportati animeunity.*",
                                    color = cs.onSurface,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Apri direttamente in AW Anime i link dal browser",
                                    color = cs.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            FilledTonalButton(
                                onClick = { onEvent(SettingsEvent.OpenSupportedLinksSettings) },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Attiva", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        SettingsGroupDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Cache locale",
                                    color = cs.onSurface,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Immagini e file temporanei: ${formatBytes(cacheBytes)}",
                                    color = cs.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            FilledTonalButton(
                                onClick = { onEvent(SettingsEvent.ClearCache) },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Svuota", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // 4. Aggiornamenti & Informazioni
                item(key = "group_updates_info") {
                    SettingsPreferenceGroup(title = "Aggiornamenti & Informazioni") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column {
                                Text(
                                    text = "AW Anime v${BuildConfig.VERSION_NAME}",
                                    color = cs.onSurface,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Dominio attivo: $activeDomain",
                                    color = cs.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                updateState.statusMessage?.let { msg ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = msg,
                                        color = if (updateState.availableUpdate != null) cs.primary else cs.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Controllo automatico all'avvio",
                                        color = cs.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "Verifica APK firmato + SHA-256 su GitHub",
                                        color = cs.onSurfaceVariant,
                                        fontSize = 12.sp,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Switch(
                                    checked = settings.autoCheckUpdates,
                                    onCheckedChange = { onEvent(SettingsEvent.ToggleAutoCheckUpdates(it)) },
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onEvent(SettingsEvent.CheckUpdatesNow) },
                                    enabled = !updateState.isChecking && !updateState.isDownloading,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    if (updateState.isChecking) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text("Controlla ora", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                if (updateState.availableUpdate != null) {
                                    Button(
                                        onClick = { onEvent(SettingsEvent.OpenUpdateDialog) },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Installa ${updateState.availableUpdate.tagName}", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        SettingsGroupDivider()
                        SettingsNavigationRow(
                            icon = Icons.Rounded.BugReport,
                            title = "Segnala bug o suggerimento",
                            subtitle = "Invio anonimo diretto, senza account GitHub",
                            onClick = { showBugReportDialog = true },
                        )
                        SettingsGroupDivider()
                        SettingsNavigationRow(
                            icon = Icons.Rounded.Security,
                            title = "Sicurezza & Privacy",
                            subtitle = "HTTPS obbligatorio, DoH anti-SSRF, zero pubblicità",
                            onClick = { showSecurityDialog = true },
                        )
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun SettingsPreferenceGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = cs.primary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsGroupDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    highlightSubtitle: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                color = if (highlightSubtitle) cs.primary else cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (highlightSubtitle) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuiteTvSettingsBottomSheet(
    settings: AppSettings,
    isSuiteTvInstalled: Boolean,
    isImportingSuiteTv: Boolean,
    isExportingSuiteTv: Boolean,
    suiteTvSyncProgress: String?,
    onEvent: (SettingsEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isBusy = isImportingSuiteTv || isExportingSuiteTv

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tv, contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Integrazione Suite TV",
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = if (isSuiteTvInstalled) {
                    "App Suite TV rilevata: il tasto TV apre la scheda direttamente nell'app. Puoi importare o esportare l'archivio nativo Suite TV (.zip)."
                } else {
                    "Importa l'archivio suite-export-*.zip di Suite TV (o shows.ndjson / Trakt .json) oppure esporta la tua libreria in formato nativo Suite TV. Le serie non-anime vengono saltate in automatico."
                },
                color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tasto rapido nel player",
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Mostra 'Segna su Suite TV' nella card di fine episodio",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = settings.suiteTvQuickAction,
                    onCheckedChange = { onEvent(SettingsEvent.ToggleSuiteTvQuickAction(it)) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = { onEvent(SettingsEvent.ExportSuiteTvHistory) },
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isExportingSuiteTv) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isExportingSuiteTv) "Esporto..." else "Esporta .zip",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FilledTonalButton(
                    onClick = { onEvent(SettingsEvent.ImportSuiteTvHistory) },
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isImportingSuiteTv) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isImportingSuiteTv) "Importo..." else "Importa .zip",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (!suiteTvSyncProgress.isNullOrBlank()) {
                Text(
                    text = suiteTvSyncProgress,
                    color = cs.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            FilledTonalButton(
                onClick = { onEvent(SettingsEvent.OpenSuiteTv) },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isSuiteTvInstalled) "Apri app Suite TV" else "Apri Suite TV Web",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun SecurityInfoDialog(onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Security, contentDescription = null, tint = cs.primary) },
        title = { Text("Sicurezza & Privacy", fontWeight = FontWeight.ExtraBold) },
        text = {
            Text(
                text = "• Connessioni esclusivamente HTTPS (TLS di sistema, HTTP bloccato anche sui redirect)\n" +
                    "• DNS-over-HTTPS automatico con filtro anti-SSRF IPv4/IPv6 completo\n" +
                    "• Aggiornamenti fail-closed con SHA-256 + firma certificato APK obbligatori\n" +
                    "• Client isolato senza cookie verso servizi terzi (VixCloud / AniSkip)\n" +
                    "• Zero pubblicità, zero tracker esterni: dati salvati in locale, con Cloud Sync Firebase privato e facoltativo",
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Chiudi")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BugReportDialog(
    activeDomain: String,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmitAnonymous: (ReportKind, String, String) -> Unit,
    onShareReport: (ReportKind, String, String) -> Unit,
    onCopyReport: (ReportKind, String, String) -> Unit,
    onSubmitGitHub: (ReportKind, String, String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var selectedKind by remember { mutableStateOf(ReportKind.BUG) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    val canSubmit = !isSubmitting && (title.trim().length >= 3 || description.trim().length >= 5)
    val safeTitle = title.trim().ifBlank {
        if (selectedKind == ReportKind.BUG) "Segnalazione problema" else "Suggerimento"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.BugReport, contentDescription = null) },
        title = {
            Text(
                text = "Segnala Bug o Proposta",
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ReportKind.entries.forEachIndexed { idx, kind ->
                        SegmentedButton(
                            selected = selectedKind == kind,
                            onClick = { selectedKind = kind },
                            enabled = !isSubmitting,
                            shape = SegmentedButtonDefaults.itemShape(idx, ReportKind.entries.size),
                        ) {
                            Text(kind.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(110) },
                    enabled = !isSubmitting,
                    label = { Text("Titolo breve") },
                    placeholder = {
                        Text(
                            if (selectedKind == ReportKind.BUG) "Es. Errore apertura episodio..."
                            else "Es. Aggiungi filtro per anno..."
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(2000) },
                    enabled = !isSubmitting,
                    label = { Text("Descrizione") },
                    placeholder = { Text("Spiega cosa è successo o come riprodurlo...") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Invio anonimo senza account GitHub. Allegati tecnici: AW Anime v${BuildConfig.VERSION_NAME} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • $activeDomain",
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(
                        onClick = { onShareReport(selectedKind, safeTitle, description) },
                        enabled = canSubmit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Condividi", fontSize = 12.sp)
                    }
                    TextButton(
                        onClick = { onCopyReport(selectedKind, safeTitle, description) },
                        enabled = canSubmit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copia", fontSize = 12.sp)
                    }
                    TextButton(
                        onClick = { onSubmitGitHub(selectedKind, safeTitle, description) },
                        enabled = canSubmit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("GitHub", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitAnonymous(selectedKind, safeTitle, description) },
                enabled = canSubmit,
                shape = CircleShape,
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = cs.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Invio...")
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Invia")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                Text("Annulla")
            }
        },
    )
}
