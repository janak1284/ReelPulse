package com.reelpulse.app.service

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.reelpulse.app.domain.model.QuotaLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class LiveUpdateIslandPublisherTest {

    private lateinit var application: Application
    private lateinit var notificationManager: NotificationManager
    private lateinit var publisher: LiveUpdateIslandPublisher

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        notificationManager = application.getSystemService(NotificationManager::class.java)
        publisher = LiveUpdateIslandPublisher(application)
    }

    @Test
    fun buildNotification_setsOngoingPromotedShortCriticalTextAndProgressStyle() {
        val notification = publisher.buildNotification(
            watchedCount = 12,
            effectiveLimit = 25,
            level = QuotaLevel.UNDER_LIMIT,
            isWarning = false,
        )

        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue(notification.extras.getBoolean(NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING))

        val criticalText = NotificationCompat.getShortCriticalText(notification)
        assertEquals("12 reels", criticalText)

        val style = NotificationCompat.Style.extractStyleFromNotification(notification)
        assertTrue(style is NotificationCompat.ProgressStyle)
        val progressStyle = style as NotificationCompat.ProgressStyle
        assertEquals(2, progressStyle.progressSegments.size)
        assertEquals(0xFFF4F4F5.toInt(), progressStyle.progressSegments[0].color)
        assertEquals(0xFF222226.toInt(), progressStyle.progressSegments[1].color)
        assertEquals(12, progressStyle.progress)
    }

    @Test
    fun buildNotification_truncatesShortCriticalTextAndAppliesQuotaLevelColors() {
        val warningNotification = publisher.buildNotification(
            watchedCount = 1234,
            effectiveLimit = 5678,
            level = QuotaLevel.APPROACHING_WARNING,
            isWarning = true,
        )
        val warningCriticalText = NotificationCompat.getShortCriticalText(warningNotification)
        assertEquals("1234 reels", warningCriticalText)
        val warningText = warningNotification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        assertEquals("80% of daily limit · 4444 left", warningText)

        val warningStyle = NotificationCompat.Style.extractStyleFromNotification(warningNotification)
            as NotificationCompat.ProgressStyle
        assertEquals(0xFFE5484D.toInt(), warningStyle.progressSegments[0].color)

        val snoozeStyle = NotificationCompat.Style.extractStyleFromNotification(
            publisher.buildNotification(26, 30, QuotaLevel.SNOOZE_ACTIVE, isWarning = false),
        ) as NotificationCompat.ProgressStyle
        assertEquals(0xFFF4F4F5.toInt(), snoozeStyle.progressSegments[0].color)

        val limitStyle = NotificationCompat.Style.extractStyleFromNotification(
            publisher.buildNotification(25, 25, QuotaLevel.LIMIT_REACHED, isWarning = false),
        ) as NotificationCompat.ProgressStyle
        assertEquals(0xFFE5484D.toInt(), limitStyle.progressSegments[0].color)

        val baselineNotification = publisher.buildNotification(
            watchedCount = 14,
            effectiveLimit = Int.MAX_VALUE,
            level = QuotaLevel.UNDER_LIMIT,
            isWarning = false,
            isUncapped = true,
            baselineDayIndex = 3,
        )
        assertEquals("14 reels", NotificationCompat.getShortCriticalText(baselineNotification))
        val baselineStyle = NotificationCompat.Style.extractStyleFromNotification(baselineNotification)
            as NotificationCompat.ProgressStyle
        assertEquals(3, baselineStyle.progress)
        assertEquals(0xFFF4F4F5.toInt(), baselineStyle.progressSegments[0].color)
    }

    @Test
    fun publishAndCheckPromoted_postsAndCancelClearsNotification() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val promoted = publisher.publishAndCheckPromoted(
            watchedCount = 5,
            effectiveLimit = 25,
            level = QuotaLevel.UNDER_LIMIT,
            isWarning = false,
        )

        // Robolectric SDK 35 does not promote notifications with FLAG_PROMOTED_ONGOING.
        assertFalse(promoted)

        val shadowNm = Shadows.shadowOf(notificationManager)
        assertNotNull(shadowNm.getNotification(LiveUpdateIslandPublisher.NOTIFICATION_ID))

        publisher.cancel()
        assertNull(shadowNm.getNotification(LiveUpdateIslandPublisher.NOTIFICATION_ID))
    }
}
