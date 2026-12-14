package com.carloj005.awanime.data.integrations

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import com.carloj005.awanime.data.model.ProfileExtendedStats
import com.carloj005.awanime.data.model.TrackerStats
import com.carloj005.awanime.data.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object ProfileCardShareHelper {

    suspend fun shareProfileCard(
        context: Context,
        profile: UserProfile,
        stats: TrackerStats,
        extendedStats: ProfileExtendedStats,
    ): Result<Unit> {
        val pngResult = withContext(Dispatchers.IO) {
            runCatching { renderProfileCardPng(context, profile, stats, extendedStats) }
        }
        val file = pngResult.getOrElse { return Result.failure(it) }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Il mio Profilo Anime su AW Anime • ${stats.totalEpisodesWatched} episodi (${stats.formattedWatchTime()})",
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Condividi Scheda Profilo").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    private fun renderProfileCardPng(
        context: Context,
        profile: UserProfile,
        stats: TrackerStats,
        extendedStats: ProfileExtendedStats,
    ): File {
        val width = 1080
        val height = 1350
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)

        val accentPrimary = (profile.avatarPreset.primaryHex or 0xFF000000L).toInt()
        val accentDark = (profile.avatarPreset.secondaryHex or 0xFF000000L).toInt()

        // Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xFF0E1018.toInt(), accentDark, 0xFF12131C.toInt()),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Decorative glowing header card
        val headerRect = RectF(56f, 64f, width - 56f, 340f)
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                headerRect.left, headerRect.top, headerRect.right, headerRect.bottom,
                intArrayOf(accentPrimary, 0xFF1F2233.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(headerRect, 42f, 42f, headerPaint)

        // Avatar circle & symbol
        val avatarCx = 166f
        val avatarCy = 186f
        val avatarRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(avatarCx, avatarCy, 66f, avatarRingPaint)
        val avatarFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentDark }
        canvas.drawCircle(avatarCx, avatarCy, 60f, avatarFillPaint)

        val localAvatarFile = profile.avatarUrl
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) && !it.startsWith("content://", ignoreCase = true) }
            ?.substringBefore('?')
            ?.let(::File)
            ?.takeIf { it.exists() && it.isFile }
        val customAvatarBmp = localAvatarFile?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
        if (customAvatarBmp != null) {
            try {
                val clipPath = Path().apply { addCircle(avatarCx, avatarCy, 60f, Path.Direction.CW) }
                val destRect = RectF(avatarCx - 60f, avatarCy - 60f, avatarCx + 60f, avatarCy + 60f)
                val side = minOf(customAvatarBmp.width, customAvatarBmp.height)
                val srcLeft = (customAvatarBmp.width - side) / 2
                val srcTop = (customAvatarBmp.height - side) / 2
                val srcRect = Rect(srcLeft, srcTop, srcLeft + side, srcTop + side)
                canvas.withClip(clipPath) {
                    drawBitmap(customAvatarBmp, srcRect, destRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                }
            } finally {
                customAvatarBmp.recycle()
            }
        } else {
            val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 48f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(profile.avatarPreset.symbol, avatarCx, avatarCy + 17f, symbolPaint)
        }

        val displayName = profile.displayName.ifBlank { "Otaku AW Anime" }

        // Name, @username, bio
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(ellipsize(displayName, 22), 262f, 166f, namePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFDADCEF.toInt()
            textSize = 28f
        }
        val handleText = if (profile.username.isNotBlank()) "@${profile.username}" else "AW Anime Tracker"
        canvas.drawText(handleText, 262f, 212f, subPaint)

        if (profile.bio.isNotBlank()) {
            val bioPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE6E8F6.toInt()
                textSize = 25f
            }
            canvas.drawText(ellipsize(profile.bio, 48), 96f, 300f, bioPaint)
        }

        // Badge pill at top right
        val badgeText = "🏅 ${extendedStats.unlockedBadgeCount}/${extendedStats.badges.size} Traguardi"
        val badgePillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
        canvas.drawRoundRect(RectF(690f, 88f, 996f, 144f), 28f, 28f, badgePillPaint)
        val badgeTxtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(badgeText, 843f, 125f, badgeTxtPaint)

        // 4 Stat boxes
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D2030.toInt() }
        val statValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val statLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFA5AAC4.toInt()
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        val statEntries = listOf(
            stats.formattedWatchTime() to "Tempo visto",
            stats.totalEpisodesWatched.toString() to "Episodi visti",
            stats.completedSeriesCount.toString() to "Completati",
            (stats.averageRating?.let { String.format(Locale.US, "%.1f ★", it) } ?: "—") to "Media voto",
        )
        val boxW = 224f
        val gap = 24f
        val startX = 56f
        val boxTop = 378f
        val boxBottom = 532f
        statEntries.forEachIndexed { idx, (v, lbl) ->
            val left = startX + idx * (boxW + gap)
            canvas.drawRoundRect(RectF(left, boxTop, left + boxW, boxBottom), 28f, 28f, cardPaint)
            canvas.drawText(v, left + boxW / 2f, boxTop + 76f, statValPaint)
            canvas.drawText(lbl, left + boxW / 2f, boxTop + 118f, statLblPaint)
        }

        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD0BCFF.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB5BAD2.toInt()
            textSize = 24f
        }

        // Top 5 Genres DNA
        canvas.drawText("DNA Anime — Generi preferiti", 60f, 600f, sectionPaint)
        val genrePanel = RectF(56f, 622f, width - 56f, 900f)
        canvas.drawRoundRect(genrePanel, 30f, 30f, cardPaint)
        val barTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2F45.toInt() }
        val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentPrimary }

        val topGenres = extendedStats.topGenres.take(5)
        if (topGenres.isEmpty()) {
            canvas.drawText("Guarda alcuni episodi per sbloccare il tuo DNA Anime!", 92f, 750f, itemSubPaint)
        } else {
            topGenres.forEachIndexed { idx, g ->
                val y = 674f + idx * 46f
                canvas.drawText(ellipsize(g.genre, 18), 90f, y, itemSubPaint.apply { color = Color.WHITE })
                val trackRect = RectF(340f, y - 18f, width - 190f, y - 2f)
                canvas.drawRoundRect(trackRect, 8f, 8f, barTrackPaint)
                val fillW = trackRect.width() * g.fractionOfTop.coerceIn(0.08f, 1f)
                canvas.drawRoundRect(
                    RectF(trackRect.left, trackRect.top, trackRect.left + fillW, trackRect.bottom),
                    8f,
                    8f,
                    barFillPaint,
                )
                canvas.drawText("${g.seriesCount} serie", width - 170f, y, itemSubPaint.apply { color = 0xFFA5AAC4.toInt() })
            }
        }

        // Top 3 Anime del Cuore
        canvas.drawText("I miei Anime del Cuore", 60f, 964f, sectionPaint)
        val showcasePanel = RectF(56f, 986f, width - 56f, 1236f)
        canvas.drawRoundRect(showcasePanel, 30f, 30f, cardPaint)
        val showcase = extendedStats.showcaseItems.take(3)
        if (showcase.isEmpty()) {
            canvas.drawText("Aggiungi i tuoi anime preferiti nella vetrina del Profilo!", 92f, 1105f, itemSubPaint)
        } else {
            showcase.forEachIndexed { idx, item ->
                val y = 1054f + idx * 68f
                val ratingStr = item.entry.userRating?.let { " ★$it/10" }.orEmpty()
                val numColorPaint = Paint(itemTitlePaint).apply { color = 0xFFD0BCFF.toInt() }
                canvas.drawText("#${idx + 1}", 92f, y, numColorPaint)
                canvas.drawText(ellipsize(item.anime.title, 34), 160f, y, itemTitlePaint)
                canvas.drawText(
                    "${item.status.label} • ${item.watchedEpisodesCount} ep$ratingStr",
                    160f,
                    y + 28f,
                    itemSubPaint,
                )
            }
        }

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8C91AB.toInt()
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("AW Anime • carloj005.github.io/aw-android", width / 2f, 1300f, footerPaint)

        val shareDir = File(context.cacheDir, "shared_profile").apply { mkdirs() }
        val outFile = File(shareDir, "aw_anime_profile_card.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        return outFile
        } finally {
            bitmap.recycle()
        }
    }

    private fun ellipsize(raw: String, maxChars: Int): String {
        val t = raw.trim()
        return if (t.length <= maxChars) t else t.take((maxChars - 1).coerceAtLeast(1)) + "…"
    }
}
