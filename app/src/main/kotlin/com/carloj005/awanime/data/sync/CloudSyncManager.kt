package com.carloj005.awanime.data.sync

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.carloj005.awanime.BuildConfig
import com.carloj005.awanime.data.network.NetworkMonitor
import com.carloj005.awanime.data.storage.FavoritesRepository
import com.carloj005.awanime.data.storage.HistoryRepository
import com.carloj005.awanime.data.storage.ProfileRepository
import com.carloj005.awanime.data.storage.SettingsRepository
import com.carloj005.awanime.data.storage.TrackedNotificationsRepository
import com.carloj005.awanime.util.runCatchingCancellable
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class CloudUserInfo(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val photoUrl: String?,
    val providerLabel: String,
)

data class CloudAccountUiState(
    val isConfigured: Boolean = false,
    val hasGoogleSignInConfig: Boolean = false,
    val user: CloudUserInfo? = null,
    val isAuthenticating: Boolean = false,
    val isSyncing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val lastSyncSummary: String? = null,
    val errorMessage: String? = null,
)

class CloudSyncManager(
    context: Context,
    private val historyRepo: HistoryRepository,
    private val favoritesRepo: FavoritesRepository,
    private val trackedRepo: TrackedNotificationsRepository,
    private val settingsRepo: SettingsRepository,
    private val profileRepo: ProfileRepository,
    private val syncMetaRepo: SyncMetadataRepository,
    private val networkMonitor: NetworkMonitor,
) {
    private val appContext = context.applicationContext
    private val syncMutex = Mutex()

    val isFirebaseConfigured: Boolean = runCatching {
        FirebaseApp.getApps(appContext).isNotEmpty()
    }.getOrDefault(false)

    @SuppressLint("DiscouragedApi")
    private val webClientId: String? = BuildConfig.GOOGLE_WEB_CLIENT_ID.takeIf { it.isNotBlank() }
        ?: runCatching {
            val resId = appContext.resources.getIdentifier(
                "default_web_client_id",
                "string",
                appContext.packageName,
            )
            if (resId != 0) appContext.getString(resId).takeIf { it.isNotBlank() } else null
        }.getOrNull()

    private val auth: FirebaseAuth? = if (isFirebaseConfigured) {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    } else {
        null
    }

    private val firestore: FirebaseFirestore? = if (isFirebaseConfigured) {
        runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    } else {
        null
    }

    private val _state = MutableStateFlow(
        CloudAccountUiState(
            isConfigured = isFirebaseConfigured && auth != null && firestore != null,
            hasGoogleSignInConfig = isFirebaseConfigured && !webClientId.isNullOrBlank(),
            user = auth?.currentUser?.toCloudUserInfo(),
            lastSyncedAtMs = syncMetaRepo.metadata.value.lastSyncedAtMs,
        )
    )
    val state: StateFlow<CloudAccountUiState> = _state.asStateFlow()

    val isSignedIn: Boolean
        get() = auth?.currentUser != null

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val current = firebaseAuth.currentUser?.toCloudUserInfo()
        _state.update { st ->
            st.copy(
                user = current,
                lastSyncedAtMs = if (current != null) {
                    maxOf(st.lastSyncedAtMs, syncMetaRepo.metadata.value.lastSyncedAtMs)
                } else {
                    0L
                },
            )
        }
    }

    init {
        auth?.addAuthStateListener(authStateListener)
    }

    suspend fun hydrateLastSyncTimestamp() {
        val meta = syncMetaRepo.awaitLoaded()
        if (auth?.currentUser != null && meta.lastSyncedAtMs > 0L) {
            _state.update { it.copy(lastSyncedAtMs = maxOf(it.lastSyncedAtMs, meta.lastSyncedAtMs)) }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    suspend fun signInWithGoogle(activityContext: Context): Result<CloudUserInfo> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato in questa build."))
        val clientId = webClientId
            ?: return Result.failure(IllegalStateException("Google Sign-In non configurato in questa build."))
        if (!networkMonitor.isOnline()) {
            val msg = "Nessuna connessione Internet per effettuare l'accesso."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalStateException(msg))
        }

        _state.update { it.copy(isAuthenticating = true, errorMessage = null) }
        return runCatchingCancellable {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val activity = activityContext.unwrapActivity()
                ?: throw IllegalStateException("Impossibile aprire il selettore account Google fuori dalla schermata attiva.")
            val credentialManager = CredentialManager.create(activity)
            val result = credentialManager.getCredential(
                context = activity,
                request = request,
            )
            val credential = result.credential
            if (credential !is CustomCredential ||
                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                throw IllegalStateException("Credenziale Google non valida.")
            }
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = firebaseAuth.signInWithCredential(firebaseCred).await()
            val user = authResult.user?.toCloudUserInfo()
                ?: throw IllegalStateException("Impossibile completare l'accesso con Google.")
            _state.update { it.copy(user = user, isAuthenticating = false, errorMessage = null) }
            profileRepo.seedFromCloudUserIfBlank(user.displayName, user.photoUrl)
            user
        }.onSuccess {
            syncNow(manual = true)
        }.onFailure { err ->
            if (err is GetCredentialCancellationException) {
                _state.update { it.copy(isAuthenticating = false) }
            } else {
                _state.update {
                    it.copy(
                        isAuthenticating = false,
                        errorMessage = mapAuthError(err),
                    )
                }
            }
        }
    }

    suspend fun signInWithEmail(email: String, password: String): Result<CloudUserInfo> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato in questa build."))
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Inserisci un indirizzo email valido."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalArgumentException(msg))
        }
        if (password.length < 6) {
            val msg = "La password deve contenere almeno 6 caratteri."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalArgumentException(msg))
        }
        if (!networkMonitor.isOnline()) {
            val msg = "Nessuna connessione Internet per effettuare l'accesso."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalStateException(msg))
        }

        _state.update { it.copy(isAuthenticating = true, errorMessage = null) }
        return runCatchingCancellable {
            val authResult = firebaseAuth.signInWithEmailAndPassword(cleanEmail, password).await()
            val user = authResult.user?.toCloudUserInfo()
                ?: throw IllegalStateException("Accesso non riuscito.")
            _state.update { it.copy(user = user, isAuthenticating = false, errorMessage = null) }
            profileRepo.seedFromCloudUserIfBlank(user.displayName, user.photoUrl)
            user
        }.onSuccess {
            syncNow(manual = true)
        }.onFailure { err ->
            _state.update { it.copy(isAuthenticating = false, errorMessage = mapAuthError(err)) }
        }
    }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String = "",
    ): Result<CloudUserInfo> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato in questa build."))
        val cleanEmail = email.trim()
        val cleanName = displayName.trim().take(60)
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Inserisci un indirizzo email valido."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalArgumentException(msg))
        }
        if (password.length < 6) {
            val msg = "La password deve contenere almeno 6 caratteri."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalArgumentException(msg))
        }
        if (!networkMonitor.isOnline()) {
            val msg = "Nessuna connessione Internet per creare l'account."
            _state.update { it.copy(errorMessage = msg) }
            return Result.failure(IllegalStateException(msg))
        }

        _state.update { it.copy(isAuthenticating = true, errorMessage = null) }
        return runCatchingCancellable {
            val authResult = firebaseAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val fbUser = authResult.user
                ?: throw IllegalStateException("Registrazione non riuscita.")
            if (cleanName.isNotBlank()) {
                runCatchingCancellable {
                    fbUser.updateProfile(
                        userProfileChangeRequest { this.displayName = cleanName }
                    ).await()
                }
            }
            val user = fbUser.toCloudUserInfo().copy(
                displayName = cleanName.ifBlank { fbUser.displayName },
            )
            _state.update { it.copy(user = user, isAuthenticating = false, errorMessage = null) }
            profileRepo.seedFromCloudUserIfBlank(user.displayName, user.photoUrl)
            user
        }.onSuccess {
            syncNow(manual = true)
        }.onFailure { err ->
            _state.update { it.copy(isAuthenticating = false, errorMessage = mapAuthError(err)) }
        }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato in questa build."))
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Inserisci un indirizzo email valido."))
        }
        if (!networkMonitor.isOnline()) {
            return Result.failure(IllegalStateException("Nessuna connessione Internet."))
        }
        return runCatchingCancellable {
            firebaseAuth.sendPasswordResetEmail(cleanEmail).await()
            Unit
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { err -> Result.failure(IllegalStateException(mapAuthError(err), err)) },
        )
    }

    suspend fun updateCloudDisplayName(newName: String): Result<Unit> {
        val fbUser = auth?.currentUser ?: return Result.success(Unit)
        val clean = newName.trim().take(60)
        if (clean.isBlank() || clean == fbUser.displayName) return Result.success(Unit)
        return runCatchingCancellable {
            fbUser.updateProfile(userProfileChangeRequest { this.displayName = clean }).await()
            _state.update { st ->
                st.copy(user = st.user?.copy(displayName = clean))
            }
            Unit
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { err -> Result.failure(err) },
        )
    }

    fun signOut() {
        auth?.signOut()
        syncMetaRepo.replace(LocalSyncMetadata())
        _state.update {
            it.copy(
                user = null,
                isAuthenticating = false,
                isSyncing = false,
                lastSyncedAtMs = 0L,
                lastSyncSummary = null,
                errorMessage = null,
            )
        }
    }

    suspend fun deleteCloudDataOnly(): Result<Unit> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato."))
        val db = firestore
            ?: return Result.failure(IllegalStateException("Firestore non configurato."))
        val uid = firebaseAuth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Nessun account connesso."))
        if (!networkMonitor.isOnline()) {
            return Result.failure(IllegalStateException("Nessuna connessione Internet."))
        }

        return syncMutex.withLock {
            _state.update { it.copy(isSyncing = true, errorMessage = null) }
            runCatchingCancellable {
                deleteUserCloudDocuments(db, uid)
                syncMetaRepo.clearRemoteWatermark()
                syncMetaRepo.flush()
                _state.update {
                    it.copy(
                        isSyncing = false,
                        lastSyncedAtMs = 0L,
                        lastSyncSummary = "Dati cloud eliminati (dati locali mantenuti)",
                        errorMessage = null,
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(isSyncing = false, errorMessage = mapSyncError(err)) }
            }
        }
    }

    suspend fun deleteAccountAndCloudData(): Result<Unit> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato."))
        val db = firestore
            ?: return Result.failure(IllegalStateException("Firestore non configurato."))
        val currentUser = firebaseAuth.currentUser
            ?: return Result.failure(IllegalStateException("Nessun account connesso."))
        if (!networkMonitor.isOnline()) {
            return Result.failure(IllegalStateException("Nessuna connessione Internet."))
        }

        return syncMutex.withLock {
            _state.update { it.copy(isSyncing = true, errorMessage = null) }
            runCatchingCancellable {
                // Verify recent authentication BEFORE wiping Firestore so cloud data isn't destroyed on re-auth error
                currentUser.reload().await()
                val lastSignInMs = currentUser.metadata?.lastSignInTimestamp ?: 0L
                if (lastSignInMs > 0L && System.currentTimeMillis() - lastSignInMs > 4 * 60_000L) {
                    throw IllegalStateException(
                        "Per sicurezza Firebase richiede un accesso effettuato negli ultimi 5 minuti: esci, accedi di nuovo e riprova."
                    )
                }
                deleteUserCloudDocuments(db, currentUser.uid)
                currentUser.delete().await()
                syncMetaRepo.replace(LocalSyncMetadata())
                syncMetaRepo.flush()
                _state.update {
                    it.copy(
                        user = null,
                        isSyncing = false,
                        lastSyncedAtMs = 0L,
                        lastSyncSummary = null,
                        errorMessage = null,
                    )
                }
            }.onFailure { err ->
                val message = if (err is FirebaseAuthRecentLoginRequiredException) {
                    "Per sicurezza, esci ed effettua di nuovo l'accesso prima di eliminare l'account."
                } else {
                    mapAuthError(err)
                }
                _state.update { it.copy(isSyncing = false, errorMessage = message) }
            }
        }
    }

    suspend fun syncNow(manual: Boolean = false): Result<String> {
        val firebaseAuth = auth
            ?: return Result.failure(IllegalStateException("Cloud Sync non configurato."))
        val db = firestore
            ?: return Result.failure(IllegalStateException("Firestore non configurato."))
        val uid = firebaseAuth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Effettua l'accesso per sincronizzare."))
        if (!networkMonitor.isOnline()) {
            val msg = "Sei offline: i dati restano salvati in locale e si sincronizzeranno al ritorno online."
            if (manual) {
                _state.update { it.copy(errorMessage = msg) }
            }
            return Result.failure(IllegalStateException(msg))
        }

        return syncMutex.withLock {
            _state.update { it.copy(isSyncing = true, errorMessage = if (manual) null else it.errorMessage) }
            runCatchingCancellable {
                // 1. Pull remote snapshot from Firestore FIRST (eliminates network-duration TOCTOU overwrite of local edits)
                val userDocRef = db.collection("users").document(uid)
                val userSnapshot = userDocRef.get(Source.SERVER).await()
                var existingChunkCount = 0
                val remotePayload: CloudSyncPayload? = if (userSnapshot.exists()) {
                    val remoteSchema = (userSnapshot.getLong("schemaVersion") ?: 1L).toInt()
                    if (remoteSchema > CLOUD_SYNC_SCHEMA_VERSION) {
                        throw IllegalStateException(
                            "Il backup cloud usa un formato più recente (v$remoteSchema): aggiorna AW Anime prima di sincronizzare."
                        )
                    }
                    val inlineJson = userSnapshot.getString("inlinePayloadJson").orEmpty()
                    existingChunkCount = (userSnapshot.getLong("chunkCount") ?: 0L).toInt().coerceIn(0, CLOUD_MAX_CHUNKS)
                    if (inlineJson.isNotBlank()) {
                        val chunkJsons = if (existingChunkCount > 0) {
                            val chunkSnaps = userDocRef.collection("chunks").get(Source.SERVER).await()
                            val chunksByIdx = LinkedHashMap<Int, String>()
                            for (doc in chunkSnaps.documents) {
                                val idx = doc.getLong("chunkIndex")?.toInt() ?: continue
                                if (idx in 0 until existingChunkCount) {
                                    val payload = doc.getString("payloadJson")
                                    if (!payload.isNullOrBlank()) {
                                        chunksByIdx[idx] = payload
                                    }
                                }
                            }
                            if (chunksByIdx.size < existingChunkCount) {
                                throw IllegalStateException(
                                    "Backup cloud incompleto (${chunksByIdx.size}/$existingChunkCount blocchi): sincronizzazione annullata per sicurezza."
                                )
                            }
                            (0 until existingChunkCount).mapNotNull { chunksByIdx[it] }
                        } else {
                            emptyList()
                        }
                        // Never swallow decode errors into null (would look like empty cloud and overwrite remote backup!)
                        withContext(Dispatchers.Default) {
                            CloudChunkCodec.decode(inlineJson, chunkJsons)
                        }
                    } else {
                        null
                    }
                } else {
                    null
                }

                // 2. Read freshest local state right after network pull & isolate cross-account metadata
                val localHistory = historyRepo.awaitLoaded()
                val localFavorites = favoritesRepo.awaitLoaded()
                val localNotifs = trackedRepo.awaitLoaded()
                val localSettings = settingsRepo.awaitLoaded()
                val localProfile = profileRepo.awaitLoaded()
                val rawMeta = syncMetaRepo.awaitLoaded()

                val effectiveMeta = if (rawMeta.lastSyncedUid != null && rawMeta.lastSyncedUid != uid) {
                    LocalSyncMetadata()
                } else {
                    rawMeta
                }

                // 3. Deterministic lossless merge
                val nowMs = System.currentTimeMillis()
                val merged = withContext(Dispatchers.Default) {
                    CloudSyncMerger.merge(
                        localHistory = localHistory,
                        localFavorites = localFavorites,
                        localNotifPrefs = localNotifs,
                        localSettings = localSettings,
                        localProfile = localProfile,
                        localMeta = effectiveMeta,
                        remotePayload = remotePayload,
                        nowMs = nowMs,
                    )
                }

                // 4. Push merged snapshot BEFORE advancing local watermark so failed pushes retry cleanly
                if (merged.shouldPushToCloud) {
                    val encoded = withContext(Dispatchers.Default) {
                        CloudChunkCodec.encode(merged.payloadToPush)
                    }
                    val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120)
                    val rootFields = hashMapOf<String, Any>(
                        "schemaVersion" to CLOUD_SYNC_SCHEMA_VERSION,
                        "updatedAtMs" to encoded.updatedAtMs,
                        "deviceModel" to deviceLabel,
                        "appVersion" to BuildConfig.VERSION_NAME.take(40),
                        "chunkCount" to encoded.chunks.size,
                        "entryCount" to encoded.entryCount,
                        "favoritesCount" to encoded.favoritesCount,
                        "inlinePayloadJson" to encoded.inlinePayloadJson,
                    )
                    val batch = db.batch()
                    batch.set(userDocRef, rootFields)
                    val chunksCol = userDocRef.collection("chunks")
                    encoded.chunks.forEachIndexed { idx, chunkJson ->
                        val chunkDoc = chunksCol.document("chunk_$idx")
                        batch.set(
                            chunkDoc,
                            hashMapOf<String, Any>(
                                "chunkIndex" to idx,
                                "updatedAtMs" to encoded.updatedAtMs,
                                "payloadJson" to chunkJson,
                            ),
                        )
                    }
                    if (existingChunkCount > encoded.chunks.size) {
                        for (staleIdx in encoded.chunks.size until existingChunkCount) {
                            batch.delete(chunksCol.document("chunk_$staleIdx"))
                        }
                    }
                    batch.commit().await()
                }

                // 5. Apply merged result locally & advance watermark after successful cloud commit
                historyRepo.replaceAll(merged.history)
                favoritesRepo.replaceAll(merged.favorites)
                trackedRepo.replace(merged.notifPrefs)
                settingsRepo.replace(merged.settings)
                profileRepo.replace(merged.profile)
                val finalMeta = merged.metadata.copy(
                    lastSyncedUid = uid,
                    lastSyncedAtMs = nowMs,
                    lastRemoteUpdatedAtMs = if (merged.shouldPushToCloud) nowMs else (remotePayload?.updatedAtMs ?: nowMs),
                )
                syncMetaRepo.replace(finalMeta)
                historyRepo.flush()
                favoritesRepo.flush()
                trackedRepo.flush()
                settingsRepo.flush()
                profileRepo.flush()
                syncMetaRepo.flush()

                val summary = "Sincronizzati ${merged.history.size} anime e ${merged.favorites.size} preferiti"
                _state.update {
                    it.copy(
                        isSyncing = false,
                        lastSyncedAtMs = nowMs,
                        lastSyncSummary = summary,
                        errorMessage = null,
                    )
                }
                summary
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = mapSyncError(err),
                    )
                }
            }
        }
    }

    private suspend fun deleteUserCloudDocuments(db: FirebaseFirestore, uid: String) {
        val userDocRef = db.collection("users").document(uid)
        val chunks = userDocRef.collection("chunks").get(Source.SERVER).await()
        val batch = db.batch()
        for (doc in chunks.documents) {
            batch.delete(doc.reference)
        }
        batch.delete(userDocRef)
        batch.commit().await()
    }

    private tailrec fun Context.unwrapActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.unwrapActivity()
    else -> null
}

private fun FirebaseUser.toCloudUserInfo(): CloudUserInfo {
        val isGoogle = providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
        return CloudUserInfo(
            uid = uid,
            email = email,
            displayName = displayName?.takeIf { it.isNotBlank() },
            photoUrl = photoUrl?.toString(),
            providerLabel = if (isGoogle) "Google" else "Email",
        )
    }

    private fun mapAuthError(err: Throwable): String = when (err) {
        is NoCredentialException ->
            "Nessun account Google trovato sul dispositivo. Aggiungi un account Google nelle impostazioni Android oppure accedi con Email e Password."
        is GetCredentialException ->
            "Impossibile completare l'accesso con Google (${err.errorMessage ?: "riprova o usa Email e Password"})."
        is FirebaseAuthInvalidUserException ->
            "Nessun account trovato con questa email."
        is FirebaseAuthInvalidCredentialsException ->
            "Email o password non valide."
        is FirebaseAuthUserCollisionException ->
            "Esiste già un account registrato con questa email. Prova ad accedere."
        is FirebaseAuthWeakPasswordException ->
            "Password troppo debole: usa almeno 6 caratteri."
        is FirebaseTooManyRequestsException ->
            "Troppi tentativi ravvicinati: attendi qualche minuto e riprova."
        is FirebaseNetworkException ->
            "Errore di rete: controlla la connessione Internet."
        else -> err.message?.takeIf { it.isNotBlank() } ?: "Errore durante l'autenticazione."
    }

    private fun mapSyncError(err: Throwable): String {
        val raw = err.message.orEmpty()
        return when {
            raw.contains("PERMISSION_DENIED", ignoreCase = true) ->
                "Permesso negato su Firestore: verifica di essere autenticato."
            raw.contains("UNAVAILABLE", ignoreCase = true) || raw.contains("network", ignoreCase = true) ->
                "Server cloud non raggiungibile al momento. I dati locali sono al sicuro."
            else -> raw.ifBlank { "Errore durante la sincronizzazione cloud." }
        }
    }
}
