package dev.nestorida.readex.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.nestorida.readex.MainActivity
import dev.nestorida.readex.R
import dev.nestorida.readex.domain.model.Chapter
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingLanguage
import dev.nestorida.readex.ui.reader.ReaderLaunchArgs

object NotificationHelper {
    const val CHANNEL_RELEASES = "readex_chapter_releases"

    const val EXTRA_CHAPTER_ID = "readex.extra.chapter_id"
    const val EXTRA_MANGA_ID = "readex.extra.manga_id"
    const val EXTRA_MANGA_TITLE = "readex.extra.manga_title"
    const val EXTRA_COVER_URL = "readex.extra.cover_url"
    const val EXTRA_CHAPTER_LABEL = "readex.extra.chapter_label"
    const val EXTRA_CHAPTER_NUMBER = "readex.extra.chapter_number"
    const val EXTRA_LANG_CODE = "readex.extra.lang_code"
    const val EXTRA_SCAN_GROUP = "readex.extra.scan_group"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = manager.getNotificationChannel(CHANNEL_RELEASES)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_RELEASES,
                    "New chapters",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Alerts when the next eligible chapter of a tracked series is published."
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun notifyChapterRelease(
        context: Context,
        manga: Manga,
        chapter: Chapter,
        statusNote: String,
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = "dev.nestorida.readex.OPEN_CHAPTER.${chapter.id}"
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CHAPTER_ID, chapter.id)
            putExtra(EXTRA_MANGA_ID, manga.id)
            putExtra(EXTRA_MANGA_TITLE, manga.title)
            putExtra(EXTRA_COVER_URL, manga.coverUrl)
            putExtra(EXTRA_CHAPTER_LABEL, chapter.displayLabel)
            putExtra(EXTRA_CHAPTER_NUMBER, chapter.chapter)
            putExtra(EXTRA_LANG_CODE, chapter.languageCode)
            putExtra(EXTRA_SCAN_GROUP, chapter.scanlationGroup)
        }

        val notificationId = chapter.id.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val lang = ReadingLanguage.shortLabelFor(chapter.languageCode)
        val body = buildString {
            append("$lang · ${chapter.scanlationGroup}")
            if (statusNote.isNotBlank()) {
                append(" · $statusNote")
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_RELEASES)
            .setSmallIcon(R.drawable.ic_stat_readex)
            .setContentTitle("${manga.title} — ${chapter.shortNumber}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        }.getOrDefault(false)
    }

    fun extractReaderArgs(intent: Intent?): ReaderLaunchArgs? {
        if (intent == null) return null
        // Ignore stale launch intents when Android reopens the app from Recents history.
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        val chapterId = intent.getStringExtra(EXTRA_CHAPTER_ID)?.takeIf { it.isNotBlank() } ?: return null
        val mangaId = intent.getStringExtra(EXTRA_MANGA_ID).orEmpty()
        val mangaTitle = intent.getStringExtra(EXTRA_MANGA_TITLE).orEmpty().ifBlank { "Chapter" }
        val coverUrl = intent.getStringExtra(EXTRA_COVER_URL).orEmpty()
        val chapterLabel = intent.getStringExtra(EXTRA_CHAPTER_LABEL).orEmpty().ifBlank { "Chapter" }
        val chapterNumber = intent.getStringExtra(EXTRA_CHAPTER_NUMBER)
        val langCode = intent.getStringExtra(EXTRA_LANG_CODE).orEmpty().ifBlank { "en" }
        val group = intent.getStringExtra(EXTRA_SCAN_GROUP).orEmpty().ifBlank { "MangaDex" }
        return ReaderLaunchArgs(
            chapterId = chapterId,
            mangaId = mangaId,
            mangaTitle = mangaTitle,
            coverUrl = coverUrl,
            chapterLabel = chapterLabel,
            chapterNumber = chapterNumber,
            languageCode = langCode,
            scanlationGroup = group,
        )
    }

    fun clearReaderExtras(intent: Intent?) {
        intent?.removeExtra(EXTRA_CHAPTER_ID)
    }
}
