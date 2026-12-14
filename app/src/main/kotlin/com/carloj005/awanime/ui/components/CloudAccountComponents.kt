package com.carloj005.awanime.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.ui.theme.BadgeGreen
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun formatSyncTimeLabel(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Mai"
    val now = System.currentTimeMillis()
    val diff = now - timestampMs
    if (diff in 0L until 60_000L) return "Adesso"

    val calNow = Calendar.getInstance()
    val calThen = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val sameDay = calNow.get(Calendar.YEAR) == calThen.get(Calendar.YEAR) &&
        calNow.get(Calendar.DAY_OF_YEAR) == calThen.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "'Oggi' HH:mm" else "dd/MM HH:mm"
    return SimpleDateFormat(pattern, Locale.ITALIAN).format(Date(timestampMs))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountCloudSyncSettingsRow(
    cloudState: CloudAccountUiState,
    autoSyncEnabled: Boolean,
    onSignInGoogle: () -> Unit,
    onSignInEmail: (email: String, password: String) -> Unit,
    onSignUpEmail: (email: String, password: String, displayName: String) -> Unit,
    onResetPassword: (email: String) -> Unit,
    onSyncNow: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    onDeleteCloudDataOnly: () -> Unit,
    onDeleteAccountAndData: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var showEmailDialog by rememberSaveable { mutableStateOf(false) }
    var showManageSheet by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    val busy = cloudState.isAuthenticating || cloudState.isSyncing

    if (showEmailDialog && cloudState.user == null) {
        EmailAuthDialog(
            isAuthenticating = cloudState.isAuthenticating,
            showGoogleOption = cloudState.hasGoogleSignInConfig,
            errorMessage = cloudState.errorMessage,
            onDismiss = {
                if (!cloudState.isAuthenticating) {
                    onClearError()
                    showEmailDialog = false
                }
            },
            onSignInGoogle = {
                showEmailDialog = false
                onSignInGoogle()
            },
            onSignIn = { email, pwd -> onSignInEmail(email, pwd) },
            onSignUp = { email, pwd, name -> onSignUpEmail(email, pwd, name) },
            onResetPassword = onResetPassword,
        )
    }

    if (showManageSheet && cloudState.user != null) {
        AccountManageBottomSheet(
            cloudState = cloudState,
            autoSyncEnabled = autoSyncEnabled,
            busy = busy,
            onDismiss = { showManageSheet = false },
            onSyncNow = onSyncNow,
            onToggleAutoSync = onToggleAutoSync,
            onSignOut = {
                showManageSheet = false
                onSignOut()
            },
            onOpenDeleteDialog = {
                showManageSheet = false
                showDeleteDialog = true
            },
        )
    }

    if (showDeleteDialog && cloudState.user != null) {
        DeleteCloudDataDialog(
            isBusy = busy,
            onDismiss = { if (!busy) showDeleteDialog = false },
            onDeleteCloudDataOnly = {
                showDeleteDialog = false
                onDeleteCloudDataOnly()
            },
            onDeleteAccountAndData = {
                showDeleteDialog = false
                onDeleteAccountAndData()
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!cloudState.isConfigured) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CloudSync,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Cloud Sync", color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Non configurato in questa build locale. I dati restano salvati sul dispositivo.",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            return
        }

        val user = cloudState.user
        if (user == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CloudSync,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Cloud Sync", color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Sincronizza libreria, voti e profilo tra i tuoi dispositivi",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            cloudState.errorMessage?.let { err ->
                CloudErrorBanner(message = err)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (cloudState.hasGoogleSignInConfig) {
                    Button(
                        onClick = onSignInGoogle,
                        enabled = !busy,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (cloudState.isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = cs.onPrimary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Accesso...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Google", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                FilledTonalButton(
                    onClick = {
                        onClearError()
                        showEmailDialog = true
                    },
                    enabled = !busy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Email", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (!user.photoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = user.photoUrl,
                        contentDescription = user.displayName ?: user.email,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                    )
                } else {
                    val initial = (user.displayName ?: user.email ?: "A")
                        .trim()
                        .firstOrNull()
                        ?.uppercaseChar()
                        ?.toString()
                        ?: "A"
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                    ) {
                        Text(
                            text = initial,
                            color = cs.onPrimaryContainer,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.displayName ?: user.email ?: "Account AW Anime",
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val statusLine = when {
                        cloudState.isSyncing -> "Sincronizzazione in corso..."
                        cloudState.lastSyncedAtMs > 0L -> "Ultimo sync: ${formatSyncTimeLabel(cloudState.lastSyncedAtMs)}"
                        else -> "${user.providerLabel} • Pronto"
                    }
                    Text(
                        text = statusLine,
                        color = if (cloudState.isSyncing) cs.primary else BadgeGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            cloudState.errorMessage?.let { err ->
                CloudErrorBanner(message = err)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = onSyncNow,
                    enabled = !busy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (cloudState.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (cloudState.isSyncing) "Sync..." else "Sincronizza",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                OutlinedButton(
                    onClick = { showManageSheet = true },
                    enabled = !busy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Gestisci", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountManageBottomSheet(
    cloudState: CloudAccountUiState,
    autoSyncEnabled: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSyncNow: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    onOpenDeleteDialog: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val user = cloudState.user ?: return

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
                Icon(
                    imageVector = Icons.Rounded.CloudDone,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.displayName ?: user.email ?: "Account AW Anime",
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!user.email.isNullOrBlank() && user.email != user.displayName) {
                        Text(
                            text = "${user.email} • ${user.providerLabel}",
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            cloudState.lastSyncSummary?.let { summary ->
                Text(
                    text = summary,
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sincronizzazione automatica",
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Aggiorna il cloud dopo modifiche a libreria, preferiti o episodi",
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = autoSyncEnabled, onCheckedChange = onToggleAutoSync)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = onSyncNow,
                    enabled = !busy,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    if (cloudState.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (cloudState.isSyncing) "Sync..." else "Sincronizza ora", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onSignOut,
                    enabled = !busy,
                    shape = CircleShape,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Esci", fontSize = 12.sp)
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            TextButton(
                onClick = onOpenDeleteDialog,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = cs.error,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Elimina dati cloud o account...",
                    color = cs.error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryCloudSyncQuickSheet(
    cloudState: CloudAccountUiState,
    onDismiss: () -> Unit,
    onSignInGoogle: () -> Unit,
    onSignInEmail: (email: String, password: String) -> Unit,
    onSignUpEmail: (email: String, password: String, displayName: String) -> Unit,
    onResetPassword: (email: String) -> Unit,
    onSyncNow: () -> Unit,
    onOpenAccountSettings: () -> Unit,
    onClearError: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showEmailDialog by rememberSaveable { mutableStateOf(false) }
    val busy = cloudState.isAuthenticating || cloudState.isSyncing

    if (showEmailDialog && cloudState.user == null) {
        EmailAuthDialog(
            isAuthenticating = cloudState.isAuthenticating,
            showGoogleOption = cloudState.hasGoogleSignInConfig,
            errorMessage = cloudState.errorMessage,
            onDismiss = {
                if (!cloudState.isAuthenticating) {
                    onClearError()
                    showEmailDialog = false
                }
            },
            onSignInGoogle = {
                showEmailDialog = false
                onSignInGoogle()
            },
            onSignIn = { email, pwd -> onSignInEmail(email, pwd) },
            onSignUp = { email, pwd, name -> onSignUpEmail(email, pwd, name) },
            onResetPassword = onResetPassword,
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (cloudState.user != null) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Cloud Sync AW Anime",
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            val user = cloudState.user
            if (user == null) {
                Text(
                    text = "Accedi per sincronizzare automaticamente il tuo Tracker, episodi visti, voti, note e preferiti su tutti i tuoi dispositivi.",
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                cloudState.errorMessage?.let { CloudErrorBanner(it) }
                if (cloudState.hasGoogleSignInConfig) {
                    Button(
                        onClick = onSignInGoogle,
                        enabled = !busy,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (cloudState.isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = cs.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Accesso in corso...")
                        } else {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Continua con Google", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                FilledTonalButton(
                    onClick = {
                        onClearError()
                        showEmailDialog = true
                    },
                    enabled = !busy,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Accedi o Registrati con Email", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Text(
                    text = "${user.displayName ?: user.email ?: "Account"} • ${user.providerLabel}",
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (cloudState.isSyncing) {
                        "Sincronizzazione in corso..."
                    } else {
                        "Ultimo sync: ${formatSyncTimeLabel(cloudState.lastSyncedAtMs)}"
                    },
                    color = if (cloudState.isSyncing) cs.primary else BadgeGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                cloudState.lastSyncSummary?.let {
                    Text(it, color = cs.onSurfaceVariant, fontSize = 12.sp)
                }
                cloudState.errorMessage?.let { CloudErrorBanner(it) }
                Button(
                    onClick = onSyncNow,
                    enabled = !busy,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (cloudState.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimary,
                        )
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (cloudState.isSyncing) "Sincronizzazione..." else "Sincronizza ora")
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
            TextButton(
                onClick = {
                    onDismiss()
                    onOpenAccountSettings()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Impostazioni Account & Cloud Sync")
            }
        }
    }
}

@Composable
fun EmailAuthDialog(
    isAuthenticating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSignIn: (email: String, password: String) -> Unit,
    onSignUp: (email: String, password: String, displayName: String) -> Unit,
    onResetPassword: (email: String) -> Unit,
    showGoogleOption: Boolean = false,
    onSignInGoogle: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    var isSignUp by rememberSaveable { mutableStateOf(false) }
    var displayName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    val cleanEmail = email.trim()
    val passwordMismatch = isSignUp && confirmPassword.isNotEmpty() && password != confirmPassword
    val canSubmit = !isAuthenticating &&
        cleanEmail.contains("@") &&
        password.length >= 6 &&
        (!isSignUp || password == confirmPassword)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Email, contentDescription = null) },
        title = {
            Text(
                text = if (isSignUp) "Crea account AW Anime" else "Accedi con Email",
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showGoogleOption && onSignInGoogle != null) {
                    Button(
                        onClick = onSignInGoogle,
                        enabled = !isAuthenticating,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Continua con Google", fontWeight = FontWeight.Bold)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = cs.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            text = "oppure con Email",
                            color = cs.onSurfaceVariant,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = cs.outlineVariant.copy(alpha = 0.5f))
                    }
                }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !isSignUp,
                        onClick = { isSignUp = false },
                        enabled = !isAuthenticating,
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) {
                        Text("Accedi", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    SegmentedButton(
                        selected = isSignUp,
                        onClick = { isSignUp = true },
                        enabled = !isAuthenticating,
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) {
                        Text("Registrati", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (isSignUp) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it.take(60) },
                        enabled = !isAuthenticating,
                        label = { Text("Nome (opzionale)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.take(120) },
                    enabled = !isAuthenticating,
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(128) },
                    enabled = !isAuthenticating,
                    label = { Text("Password (min. 6 caratteri)") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (passwordVisible) "Nascondi password" else "Mostra password",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (isSignUp) ImeAction.Next else ImeAction.Done,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isSignUp) {
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it.take(128) },
                        enabled = !isAuthenticating,
                        label = { Text("Conferma password") },
                        singleLine = true,
                        isError = passwordMismatch,
                        supportingText = if (passwordMismatch) {
                            { Text("Le password non coincidono") }
                        } else {
                            null
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    TextButton(
                        onClick = { onResetPassword(cleanEmail) },
                        enabled = !isAuthenticating && cleanEmail.contains("@"),
                    ) {
                        Text("Password dimenticata?", fontSize = 12.sp)
                    }
                }

                errorMessage?.let { CloudErrorBanner(it) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isSignUp) {
                        onSignUp(cleanEmail, password, displayName)
                    } else {
                        onSignIn(cleanEmail, password)
                    }
                },
                enabled = canSubmit,
                shape = CircleShape,
            ) {
                if (isAuthenticating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = cs.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Attendere...")
                } else {
                    Text(if (isSignUp) "Crea account" else "Accedi")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isAuthenticating) {
                Text("Annulla")
            }
        },
    )
}

@Composable
private fun DeleteCloudDataDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onDeleteCloudDataOnly: () -> Unit,
    onDeleteAccountAndData: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = cs.error) },
        title = {
            Text(
                text = "Elimina dati Cloud",
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "I dati salvati localmente sul tuo telefono (Libreria, Cronologia, Preferiti, Download) NON verranno cancellati.",
                    color = cs.onSurface,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
                Text(
                    text = "Scegli se eliminare solo la copia salvata su Cloud Firestore oppure rimuovere definitivamente anche l'account Firebase.",
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                FilledTonalButton(
                    onClick = onDeleteCloudDataOnly,
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Elimina solo i dati dal Cloud", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onDeleteAccountAndData,
                    enabled = !isBusy,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Elimina Account e dati Cloud", fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Annulla")
            }
        },
    )
}

@Composable
private fun CloudErrorBanner(message: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cs.errorContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(
            Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = cs.onErrorContainer,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = message,
            color = cs.onErrorContainer,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
    }
}
