package com.carloj005.awanime.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.sync.CloudAccountUiState
import com.carloj005.awanime.ui.components.AvatarPresetCircle
import com.carloj005.awanime.ui.components.BadgePill
import com.carloj005.awanime.ui.components.EmailAuthDialog

@Composable
fun OnboardingScreen(
    cloudState: CloudAccountUiState,
    existingAnimeCount: Int,
    onSignInGoogle: () -> Unit,
    onSignInEmail: (email: String, password: String) -> Unit,
    onSignUpEmail: (email: String, password: String, displayName: String) -> Unit,
    onResetPassword: (email: String) -> Unit,
    onContinueLocal: (displayName: String, avatarPreset: AvatarPreset, avatarUri: Uri?) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var showEmailDialog by rememberSaveable { mutableStateOf(false) }
    var expandLocalSetup by rememberSaveable { mutableStateOf(false) }
    var localName by rememberSaveable { mutableStateOf("") }
    var selectedPresetName by rememberSaveable { mutableStateOf(AvatarPreset.SHADOW_HUNTER.name) }
    var pickedPhotoUriStr by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedPreset = remember(selectedPresetName) {
        runCatching { AvatarPreset.valueOf(selectedPresetName) }.getOrDefault(AvatarPreset.SHADOW_HUNTER)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            pickedPhotoUriStr = uri.toString()
        }
    }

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

    val busy = cloudState.isAuthenticating || cloudState.isSyncing

    Surface(
        modifier = modifier.fillMaxSize(),
        color = cs.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(cs.primary, cs.tertiary),
                        )
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayCircle,
                    contentDescription = null,
                    tint = cs.onPrimary,
                    modifier = Modifier.size(48.dp),
                )
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "Benvenuto su AW Anime",
                color = cs.onBackground,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Scegli come gestire il tuo Profilo, il Tracker serie, le statistiche e la sincronizzazione tra i tuoi dispositivi.",
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
            )

            if (existingAnimeCount > 0) {
                Spacer(Modifier.height(12.dp))
                BadgePill(
                    text = "✨ $existingAnimeCount anime già salvati sul dispositivo",
                    backgroundColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                )
            }

            Spacer(Modifier.height(24.dp))

            // Option 1 & 2: Cloud Sync Card (Google + Email)
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.CloudSync,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Account Cloud Sync (Consigliato)",
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Text(
                        text = "Backup privato gratuito su Firebase: mantieni sincronizzati episodi visti, voti, preferiti e profilo tra smartphone e tablet.",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )

                    cloudState.errorMessage?.let { err ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(cs.errorContainer)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = err,
                                color = cs.onErrorContainer,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }

                    if (cloudState.isConfigured && cloudState.hasGoogleSignInConfig) {
                        Button(
                            onClick = onSignInGoogle,
                            enabled = !busy,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (cloudState.isAuthenticating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = cs.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Accesso in corso...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Continua con Google", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (cloudState.isConfigured) {
                        FilledTonalButton(
                            onClick = {
                                onClearError()
                                showEmailDialog = true
                            },
                            enabled = !busy,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Accedi o Registrati con Email", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Text(
                            text = "Cloud Sync non attivo in questa build locale: usa il Profilo Locale qui sotto.",
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Option 3: Local Profile Card
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) { expandLocalSetup = !expandLocalSetup },
                    ) {
                        Icon(
                            Icons.Rounded.Smartphone,
                            contentDescription = null,
                            tint = cs.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Account Locale (solo sul telefono)",
                                color = cs.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = "Nessuna email richiesta. Puoi collegare Google o Email più tardi senza perdere nulla.",
                                color = cs.onSurfaceVariant,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }

                    AnimatedVisibility(visible = expandLocalSetup) {
                        Column(
                            modifier = Modifier.padding(top = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(CircleShape)
                                        .clickable { photoPicker.launch("image/*") },
                                ) {
                                    val pickedUri = pickedPhotoUriStr
                                    if (!pickedUri.isNullOrBlank()) {
                                        AsyncImage(
                                            model = pickedUri,
                                            contentDescription = "Foto profilo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        AvatarPresetCircle(
                                            preset = selectedPreset,
                                            size = 62.dp,
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    OutlinedTextField(
                                        value = localName,
                                        onValueChange = { localName = it.take(50) },
                                        label = { Text("Nickname profilo") },
                                        placeholder = { Text("Es. Carloj") },
                                        leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item {
                                    Surface(
                                        onClick = { photoPicker.launch("image/*") },
                                        shape = CircleShape,
                                        color = if (pickedPhotoUriStr != null) cs.primaryContainer else cs.surfaceContainerHigh,
                                        modifier = Modifier.size(44.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.PhotoLibrary,
                                                contentDescription = "Scegli foto galleria",
                                                tint = if (pickedPhotoUriStr != null) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                                items(AvatarPreset.entries) { preset ->
                                    val isSel = pickedPhotoUriStr == null && selectedPreset == preset
                                    Surface(
                                        onClick = {
                                            pickedPhotoUriStr = null
                                            selectedPresetName = preset.name
                                        },
                                        shape = CircleShape,
                                        border = if (isSel) BorderStroke(2.5.dp, cs.primary) else null,
                                        modifier = Modifier.size(44.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            AvatarPresetCircle(preset = preset, size = 40.dp)
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    val parsedUri = pickedPhotoUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                    onContinueLocal(localName.ifBlank { "Profilo Locale" }, selectedPreset, parsedUri)
                                },
                                enabled = !busy,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Inizia con Profilo Locale", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (!expandLocalSetup) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { expandLocalSetup = true },
                            enabled = !busy,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Crea Profilo Locale senza account", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
