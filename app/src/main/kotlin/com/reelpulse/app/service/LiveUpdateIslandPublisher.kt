package com.reelpulse.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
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
import com.reelpulse.app.MainActivity
import com.reelpulse.app.R
import com.reelpulse.app.domain.model.QuotaLevel

class LiveUpdateIslandPublisher(
    private val context: Context,
) {

    fun hasPostNotificationsPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun canPostPromotedNotifications(): Boolean {
        return NotificationManagerCompat.from(context).canPostPromotedNotifications()
    }

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Reel Island",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildNotification(
        watchedCount: Int,
        effectiveLimit: Int,
        level: QuotaLevel,
        isWarning: Boolean,
        isUncapped: Boolean = false,
        baselineDayIndex: Int? = null,
    ): Notification {
        val safeWatched = watchedCount.coerceAtLeast(0)
        val safeDay = (baselineDayIndex ?: 1).coerceIn(1, 7)
        val accentColor = if (isUncapped) COLOR_NORMAL else accentColorFor(level, isWarning)

        val (progressMax, progressVal) = if (isUncapped) {
            7 to safeDay
        } else {
            val safeLimit = effectiveLimit.coerceAtLeast(1)
            safeLimit to safeWatched.coerceAtMost(safeLimit)
        }
        val filledSegment = progressVal.coerceIn(1, progressMax)
        val remainingSegment = (progressMax - progressVal).coerceAtLeast(1)

        val progressStyle = NotificationCompat.ProgressStyle()
            .setProgressSegments(
                listOf(
                    NotificationCompat.ProgressStyle.Segment(filledSegment)
                        .setColor(accentColor),
                    NotificationCompat.ProgressStyle.Segment(remainingSegment)
                        .setColor(REMAINING_SEGMENT_COLOR),
                ),
            )
            .setProgress(progressVal)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val remaining = (effectiveLimit - watchedCount).coerceAtLeast(0)
        val title = "$safeWatched reels"
        val text = when {
            isUncapped -> "Baseline calibration active · no daily cap"
            isWarning -> "80% of daily limit · $remaining left"
            remaining == 0 -> "Daily limit reached"
            else -> "$remaining reels remaining today"
        }
        val chipText = "$safeWatched reels"

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_reelpulse_island)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(chipText)
            .setStyle(progressStyle)
            .setColor(accentColor)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun publishAndCheckPromoted(
        watchedCount: Int,
        effectiveLimit: Int,
        level: QuotaLevel,
        isWarning: Boolean,
        isUncapped: Boolean = false,
        baselineDayIndex: Int? = null,
    ): Boolean {
        if (!hasPostNotificationsPermission()) return false
        ensureChannel()
        val notification = buildNotification(
            watchedCount = watchedCount,
            effectiveLimit = effectiveLimit,
            level = level,
            isWarning = isWarning,
            isUncapped = isUncapped,
            baselineDayIndex = baselineDayIndex,
        )
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }

        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val promotedFlag = if (Build.VERSION.SDK_INT >= 36) {
            Notification.FLAG_PROMOTED_ONGOING
        } else {
            FLAG_PROMOTED_ONGOING_COMPAT
        }
        return manager.activeNotifications.any {
            it.id == NOTIFICATION_ID && (it.notification.flags and promotedFlag) != 0
        }
    }

    fun cancel() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    private fun accentColorFor(level: QuotaLevel, isWarning: Boolean): Int = when {
        isWarning || level == QuotaLevel.APPROACHING_WARNING || level == QuotaLevel.LIMIT_REACHED -> COLOR_CORAL_ACCENT
        else -> COLOR_NORMAL
    }

    companion object {
        const val CHANNEL_ID = "live_reel_island"
        const val NOTIFICATION_ID = 4096

        private const val FLAG_PROMOTED_ONGOING_COMPAT = 0x40000
        internal const val COLOR_NORMAL = 0xFFF4F4F5.toInt()
        internal const val COLOR_CORAL_ACCENT = 0xFFE5484D.toInt()
        internal const val REMAINING_SEGMENT_COLOR = 0xFF222226.toInt()
    }
}
