package com.reelpulse.app.service

import android.app.Application
import android.app.Notification
import android.media.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DynamicIslandConflictDetectorTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        ActiveLiveAlertRegistry.clear()
    }

    @Test
    fun evaluateConflict_ignoresRawReelAudioAndDetectsCallsOrAlerts() {
        assertFalse(DynamicIslandConflictDetector.evaluateConflict(false, false, false, false).hasOtherIsland)
        // Instagram's own Reel audio causes AudioManager.isMusicActive = true and must not self-suppress.
        assertFalse(
            DynamicIslandConflictDetector.evaluateConflict(
                inCall = false,
                externalLiveAlertActive = false,
                systemCapsuleWindowActive = false,
                musicActive = true,
            ).hasOtherIsland,
        )

        val call = DynamicIslandConflictDetector.evaluateConflict(
            inCall = true,
            externalLiveAlertActive = false,
            systemCapsuleWindowActive = false,
            musicActive = false,
        )
        assertTrue(call.hasOtherIsland)
        assertEquals("Ongoing call", call.reason)

        val liveAlert = DynamicIslandConflictDetector.evaluateConflict(
            inCall = false,
            externalLiveAlertActive = true,
            systemCapsuleWindowActive = false,
            musicActive = false,
        )
        assertTrue(liveAlert.hasOtherIsland)
        assertEquals("Active Live Alert", liveAlert.reason)

        val sysCapsule = DynamicIslandConflictDetector.evaluateConflict(
            inCall = false,
            externalLiveAlertActive = false,
            systemCapsuleWindowActive = true,
            musicActive = false,
        )
        assertTrue(sysCapsule.hasOtherIsland)
        assertEquals("SystemUI capsule", sysCapsule.reason)
    }

    @Test
    fun liveAlertRegistry_ignoresSelfAndInstagramAndDetectsExternalOngoingMedia() {
        val session = MediaSession(app, "test")
        val mediaNotif = Notification.Builder(app, "ch")
            .setOngoing(true)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .build()
        session.release()

        assertFalse(
            ActiveLiveAlertRegistry.isExternalIslandCandidate(
                notification = mediaNotif,
                sourcePackage = app.packageName,
                selfPackage = app.packageName,
            ),
        )
        assertFalse(
            ActiveLiveAlertRegistry.isExternalIslandCandidate(
                notification = mediaNotif,
                sourcePackage = "com.instagram.android",
                selfPackage = app.packageName,
            ),
        )
        assertTrue(
            ActiveLiveAlertRegistry.isExternalIslandCandidate(
                notification = mediaNotif,
                sourcePackage = "com.spotify.music",
                selfPackage = app.packageName,
            ),
        )

        val normalAlert = Notification.Builder(app, "ch").setOngoing(false).build()
        assertFalse(
            ActiveLiveAlertRegistry.isExternalIslandCandidate(
                notification = normalAlert,
                sourcePackage = "com.whatsapp",
                selfPackage = app.packageName,
            ),
        )
    }

    @Test
    fun shouldTreatWindowChangeAsExit_filtersOwnOverlayImeAndTransientShade() {
        assertFalse(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.instagram.android", "com.instagram.android"))
        // Adding ReelPulse's own TYPE_ACCESSIBILITY_OVERLAY must never trigger self-exit.
        assertFalse(
            ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit(
                eventPackage = "com.reelpulse.app",
                rootWindowPackage = "com.instagram.android",
                eventClassName = "android.widget.FrameLayout",
            ),
        )
        assertFalse(
            ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit(
                eventPackage = "com.reelpulse.app",
                rootWindowPackage = null,
                eventClassName = "android.widget.FrameLayout",
            ),
        )
        assertTrue(
            ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit(
                eventPackage = "com.reelpulse.app",
                rootWindowPackage = "com.reelpulse.app",
                eventClassName = "com.reelpulse.app.MainActivity",
            ),
        )
        assertFalse(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.google.android.inputmethod.latin", "com.instagram.android"))
        assertFalse(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.android.systemui", "com.instagram.android"))
        assertFalse(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.android.systemui", null))

        assertTrue(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.android.systemui", "com.android.systemui"))
        assertTrue(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.oppo.launcher", "com.oppo.launcher"))
        assertTrue(ReelPulseAccessibilityService.shouldTreatWindowChangeAsExit("com.whatsapp", "com.whatsapp"))
    }
}
