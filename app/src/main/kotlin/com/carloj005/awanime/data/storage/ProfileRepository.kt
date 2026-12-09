package com.carloj005.awanime.data.storage

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.carloj005.awanime.data.integrations.SuiteTvImportedProfile
import com.carloj005.awanime.data.model.AvatarPreset
import com.carloj005.awanime.data.model.FavoriteCharacterInfo
import com.carloj005.awanime.data.model.UserProfile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ProfileRepository(
    private val filesDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val store = JsonFileStore(
        file = File(filesDir, "user_profile.json"),
        serializer = UserProfile.serializer(),
        defaultValue = UserProfile(),
        ioDispatcher = ioDispatcher,
    )

    val profile: StateFlow<UserProfile> = store.state

    suspend fun awaitLoaded(): UserProfile {
        val loaded = store.awaitLoaded()
        _isLoaded.value = true
        return loaded
    }

    fun completeOnboarding(
        displayName: String = "",
        avatarPreset: AvatarPreset? = null,
        avatarUrl: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val cleanName = displayName.trim().take(50)
        store.update { cur ->
            cur.copy(
                hasCompletedOnboarding = true,
                displayName = cleanName.ifBlank { cur.displayName },
                avatarPreset = avatarPreset ?: cur.avatarPreset,
                avatarUrl = avatarUrl?.takeIf { it.isNotBlank() } ?: cur.avatarUrl,
                updatedAtMs = nowMs,
            )
        }
    }

    fun updateProfile(
        displayName: String,
        username: String,
        bio: String,
        avatarPreset: AvatarPreset,
        avatarUrl: String?,
        bannerUrl: String?,
        favoriteCharacter: FavoriteCharacterInfo?,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val cleanUsername = username.trim()
            .removePrefix("@")
            .replace(Regex("""[^A-Za-z0-9_.]"""), "")
            .take(30)
        val cleanChar = favoriteCharacter?.takeIf { it.name.isNotBlank() }?.let { ch ->
            ch.copy(
                name = ch.name.trim().take(60),
                showTitle = ch.showTitle.trim().take(80),
            )
        }
        store.update { cur ->
            cur.copy(
                hasCompletedOnboarding = true,
                displayName = displayName.trim().take(50),
                username = cleanUsername,
                bio = bio.trim().take(180),
                avatarPreset = avatarPreset,
                avatarUrl = avatarUrl?.takeIf { it.isNotBlank() },
                bannerUrl = bannerUrl?.takeIf { it.isNotBlank() },
                favoriteCharacter = cleanChar,
                updatedAtMs = nowMs,
            )
        }
    }

    fun setShowcaseAnimeKeys(
        keys: List<String>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val clean = keys.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3)
        store.update { cur ->
            cur.copy(
                showcaseAnimeKeys = clean,
                updatedAtMs = nowMs,
            )
        }
    }

    fun seedFromCloudUserIfBlank(
        cloudDisplayName: String?,
        cloudPhotoUrl: String?,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val cleanName = cloudDisplayName?.trim()?.take(50).orEmpty()
        val cleanPhoto = cloudPhotoUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
        store.update { cur ->
            val nextName = cur.displayName.ifBlank { cleanName }
            val nextAvatar = cur.avatarUrl?.takeIf { it.isNotBlank() } ?: cleanPhoto
            val changed = !cur.hasCompletedOnboarding || nextName != cur.displayName || nextAvatar != cur.avatarUrl
            if (!changed) {
                cur
            } else {
                cur.copy(
                    hasCompletedOnboarding = true,
                    displayName = nextName,
                    avatarUrl = nextAvatar,
                    updatedAtMs = maxOf(cur.updatedAtMs, nowMs),
                )
            }
        }
    }

    fun mergeImportedSuiteTvProfile(
        imported: SuiteTvImportedProfile,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.update { cur ->
            val nextDisplay = cur.displayName.ifBlank { imported.displayName.trim().take(50) }
            val nextUsername = cur.username.ifBlank {
                imported.username.trim().removePrefix("@").replace(Regex("""[^A-Za-z0-9_.]"""), "").take(30)
            }
            val nextBio = cur.bio.ifBlank { imported.bio.trim().take(180) }
            val nextAvatar = cur.avatarUrl?.takeIf { it.isNotBlank() }
                ?: imported.avatarUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            val nextBanner = cur.bannerUrl?.takeIf { it.isNotBlank() }
                ?: imported.bannerUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            val nextFavChar = cur.favoriteCharacter?.takeIf { it.name.isNotBlank() }
                ?: imported.favoriteCharacterName?.takeIf { it.isNotBlank() }?.let { charName ->
                    FavoriteCharacterInfo(
                        name = charName.trim().take(60),
                        showTitle = imported.favoriteCharacterShowTitle.orEmpty().trim().take(80),
                        imageUrl = imported.favoriteCharacterImageUrl,
                    )
                }
            cur.copy(
                displayName = nextDisplay,
                username = nextUsername,
                bio = nextBio,
                avatarUrl = nextAvatar,
                bannerUrl = nextBanner,
                favoriteCharacter = nextFavChar,
                updatedAtMs = maxOf(cur.updatedAtMs, nowMs),
            )
        }
    }

    fun replace(newProfile: UserProfile) {
        _isLoaded.value = true
        store.update { newProfile }
    }

    suspend fun importCustomAvatarFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
    ): Result<String> = withContext(ioDispatcher) {
        runCatching {
            val rawBytes = contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes()
            } ?: error("Impossibile leggere l'immagine selezionata")
            if (rawBytes.isEmpty()) error("Immagine vuota")

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                error("Formato immagine non supportato")
            }

            var inSample = 1
            val maxEdge = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            while (maxEdge / inSample > 512) {
                inSample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: error("Impossibile decodificare l'immagine")

            val targetDir = File(filesDir, "profile").apply { mkdirs() }
            val outFile = File(targetDir, "custom_avatar.jpg")
            val tmpFile = File(targetDir, "custom_avatar.jpg.tmp")
            val maxDim = maxOf(decoded.width, decoded.height).coerceAtLeast(1)
            val finalBitmap = if (maxDim > 512) {
                val scale = 512f / maxDim.toFloat()
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true,
                ).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
            FileOutputStream(tmpFile).use { fos ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            finalBitmap.recycle()
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }
            "${outFile.absolutePath}?t=${System.currentTimeMillis()}"
        }
    }

    suspend fun flush() = store.flush()
}
