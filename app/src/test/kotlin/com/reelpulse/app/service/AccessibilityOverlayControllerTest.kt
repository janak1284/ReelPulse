package com.reelpulse.app.service

import android.app.Application
import android.graphics.Typeface
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.reelpulse.app.domain.model.QuotaLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowWindowManagerImpl

@RunWith(RobolectricTestRunner::class)
class AccessibilityOverlayControllerTest {

    private lateinit var application: Application
    private lateinit var windowManager: WindowManager
    private lateinit var controller: AccessibilityOverlayController

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        windowManager = application.getSystemService(WindowManager::class.java)
        controller = AccessibilityOverlayController(application, windowManager)
    }

    @Test
    fun showCutoutIsland_rendersDotlessCountAndReelsWithInteractiveFlagsAndUpdatesInPlace() {
        controller.showCutoutIsland(
            watchedCount = 14,
            effectiveLimit = Int.MAX_VALUE,
            level = QuotaLevel.UNDER_LIMIT,
            is80PercentWarning = false,
            isUncapped = true,
            baselineDayIndex = 1,
            animateIncrement = false,
            persistentWhileInReels = true,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val shadowWm = Shadows.shadowOf(windowManager) as ShadowWindowManagerImpl
        assertEquals(1, shadowWm.views.size)

        val root = shadowWm.views.first()
        val params = root.layoutParams as WindowManager.LayoutParams
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, params.type)
        assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH) != 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertEquals(0, params.fitInsetsTypes)
        }

        val texts = collectViews<TextView>(root)
        val joined = texts.joinToString(" ") { it.text.toString() }
        assertTrue(joined.contains("14"))
        assertTrue(joined.contains("reels"))
        assertFalse(joined.contains("BASE"))
        assertFalse(joined.contains("D1/7"))
        texts.forEach { tv ->
            assertNotEquals(Typeface.MONOSPACE, tv.typeface)
        }

        // Verify no status dot child exists (compact pill contains only TextViews + spacer bridge).
        assertEquals(2, texts.size)

        // In-place update does not stack a second window and keeps count synced.
        controller.showCutoutIsland(
            watchedCount = 15,
            effectiveLimit = Int.MAX_VALUE,
            level = QuotaLevel.UNDER_LIMIT,
            is80PercentWarning = false,
            isUncapped = true,
            baselineDayIndex = 1,
            animateIncrement = true,
            persistentWhileInReels = true,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, shadowWm.views.size)
        assertTrue(collectViews<TextView>(shadowWm.views.first()).any { it.text.toString().contains("15") })

        controller.clearIsland()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, shadowWm.views.size)
    }

    @Test
    fun tapExpandsSemiScreenWithDetailsAndOutsideTouchCollapses() {
        var analyticsOpened = false
        controller.showCutoutIsland(
            state = IslandOverlayState(
                watchedCount = 12,
                effectiveLimit = 39,
                level = QuotaLevel.UNDER_LIMIT,
                is80PercentWarning = false,
                isUncapped = false,
                taperWeekIndex = 1,
                goalFloorLimit = 15,
                sessionReelCount = 5,
                sessionDurationMs = 95_000L,
            ),
            animateIncrement = false,
            onOpenAnalytics = { analyticsOpened = true },
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val shadowWm = Shadows.shadowOf(windowManager) as ShadowWindowManagerImpl
        val host = shadowWm.views.first()

        // Tap compact pill -> expands into semi-screen.
        val now = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 15f, 0))
        host.dispatchTouchEvent(MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, 50f, 15f, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val expandedTexts = collectViews<TextView>(host).joinToString(" ") { it.text.toString() }
        assertTrue(expandedTexts.contains("12 / 39 reels"))
        assertTrue(expandedTexts.contains("5 in session (1m 35s)"))
        assertFalse(expandedTexts.contains("ADAPTIVE WK"))

        val analyticsButton = collectViews<Button>(host).first { it.text.toString() == "Open Analytics" }
        analyticsButton.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(analyticsOpened)

        // Expanded auto-collapsed back to compact pill on Open Analytics.
        val collapsedTexts = collectViews<TextView>(host).joinToString(" ") { it.text.toString() }
        assertFalse(collapsedTexts.contains("in session"))

        // Expand again and verify ACTION_OUTSIDE collapses back smoothly.
        controller.expandToSemiScreen()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(collectViews<TextView>(host).any { it.text.toString().contains("Open Analytics") })

        host.dispatchTouchEvent(MotionEvent.obtain(now, now + 100, MotionEvent.ACTION_OUTSIDE, 400f, 900f, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(collectViews<TextView>(host).any { it.text.toString().contains("Open Analytics") })
    }

    @Test
    fun horizontalSwipe_dismissesOrYieldsIslandForSession() {
        var dismissed = false
        var yieldedOther = false
        controller.showCutoutIsland(
            state = IslandOverlayState(
                watchedCount = 8,
                effectiveLimit = 25,
                level = QuotaLevel.UNDER_LIMIT,
                is80PercentWarning = false,
                hasOtherAppIsland = true,
            ),
            animateIncrement = false,
            onSwipeDismiss = { wasYield ->
                dismissed = true
                yieldedOther = wasYield
            },
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val shadowWm = Shadows.shadowOf(windowManager) as ShadowWindowManagerImpl
        val host = shadowWm.views.first()

        val t0 = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 100f, 15f, 0))
        host.dispatchTouchEvent(MotionEvent.obtain(t0, t0 + 20, MotionEvent.ACTION_MOVE, 240f, 15f, 0))
        host.dispatchTouchEvent(MotionEvent.obtain(t0, t0 + 40, MotionEvent.ACTION_UP, 360f, 15f, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks()

        assertTrue(dismissed)
        assertTrue(yieldedOther)
        assertEquals(0, shadowWm.views.size)
    }

    @Test
    fun pillUsesMonochromeUnderLimitAndCoralAccentAtCautionOrLimit() {
        val shadowWm = Shadows.shadowOf(windowManager) as ShadowWindowManagerImpl

        controller.showCutoutIsland(
            state = IslandOverlayState(
                watchedCount = 10,
                effectiveLimit = 25,
                level = QuotaLevel.UNDER_LIMIT,
                is80PercentWarning = false,
            ),
            animateIncrement = false,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val normalCount = collectViews<TextView>(shadowWm.views.first()).first { it.text.toString().contains("10") }
        assertEquals(AccessibilityOverlayController.COLOR_PILL_TEXT, normalCount.currentTextColor)

        controller.showCutoutIsland(
            state = IslandOverlayState(
                watchedCount = 20,
                effectiveLimit = 25,
                level = QuotaLevel.APPROACHING_WARNING,
                is80PercentWarning = true,
            ),
            animateIncrement = false,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val warningCount = collectViews<TextView>(shadowWm.views.first()).first { it.text.toString().contains("20") }
        assertEquals(AccessibilityOverlayController.COLOR_ACCENT_DARK, warningCount.currentTextColor)

        controller.clearAll()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, shadowWm.views.size)
    }

    @Test
    fun showReelsBlockedOverlay_respectsLightAndDarkThemeAndClearsCleanly() {
        val shadowWm = Shadows.shadowOf(windowManager) as ShadowWindowManagerImpl

        controller.showReelsBlockedOverlay(
            watchedCount = 25,
            effectiveLimit = 25,
            snoozeUsedToday = false,
            resetTimeFormatted = "04:00",
            onBackToDms = {},
            onOpenApp = {},
            onOpenSnooze = {},
            isDarkTheme = false,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, shadowWm.views.size)
        val lightRoot = shadowWm.views.first()
        val lightBg = (lightRoot.background as android.graphics.drawable.ColorDrawable).color
        assertEquals(AccessibilityOverlayController.COLOR_CANVAS_LIGHT, lightBg)
        assertTrue(collectViews<TextView>(lightRoot).any { it.text.toString() == "25 / 25" })

        controller.clearAll()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, shadowWm.views.size)

        controller.showReelsBlockedOverlay(
            watchedCount = 26,
            effectiveLimit = 25,
            snoozeUsedToday = true,
            resetTimeFormatted = "04:00",
            onBackToDms = {},
            onOpenApp = {},
            onOpenSnooze = {},
            isDarkTheme = true,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val darkRoot = shadowWm.views.first()
        val darkBg = (darkRoot.background as android.graphics.drawable.ColorDrawable).color
        assertEquals(AccessibilityOverlayController.COLOR_CANVAS_DARK, darkBg)
        assertFalse(collectViews<Button>(darkRoot).any { it.text.toString().contains("Snooze") })

        controller.clearAll()
        // Calling clearAll repeatedly must be safe with zero leaked views.
        controller.clearAll()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, shadowWm.views.size)
    }

    private inline fun <reified T : View> collectViews(view: View): List<T> =
        collectAllViews(view).filterIsInstance<T>()

    private fun collectAllViews(view: View): List<View> {
        val result = mutableListOf(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                result.addAll(collectAllViews(view.getChildAt(i)))
            }
        }
        return result
    }
}
