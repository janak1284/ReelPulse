package com.reelpulse.app.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.service.quicksettings.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankingCoexistenceTest {

    @Test
    fun bankingPauseTile_precisionEnabled_isActiveAndDisablesSelfOnTap() {
        val display = BankingPauseTileStateResolver.resolveDisplayState(
            isAccessibilityEnabled = true,
        )
        assertEquals(Tile.STATE_ACTIVE, display.tileState)
        assertEquals("Pause ReelPulse", display.label)
        assertEquals("Tap to pause", display.subtitle)

        val action = BankingPauseTileStateResolver.resolveTapAction(
            isAccessibilityEnabled = true,
        )
        assertEquals(BankingTileTapAction.DISABLE_SELF_AND_NOTIFY, action)
    }

    @Test
    fun bankingPauseTile_precisionDisabled_isInactiveBankingSafeAndOpensSettings() {
        val display = BankingPauseTileStateResolver.resolveDisplayState(
            isAccessibilityEnabled = false,
        )
        assertEquals(Tile.STATE_INACTIVE, display.tileState)
        assertEquals("Banking-safe", display.subtitle)

        val action = BankingPauseTileStateResolver.resolveTapAction(
            isAccessibilityEnabled = false,
        )
        assertEquals(BankingTileTapAction.OPEN_ACCESSIBILITY_SETTINGS, action)
    }

    @Test
    fun scopeWatchdog_expiresOnlyAfter30SecondsOfInactivity() {
        val start = 1_000_000L
        assertFalse(ReelPulseAccessibilityService.shouldExpireActiveScope(start, start + 10_000L))
        assertFalse(ReelPulseAccessibilityService.shouldExpireActiveScope(start, start + 29_999L))
        assertTrue(ReelPulseAccessibilityService.shouldExpireActiveScope(start, start + 30_000L))
        assertTrue(ReelPulseAccessibilityService.shouldExpireActiveScope(start, start + 45_000L))
        assertTrue(ReelPulseAccessibilityService.shouldExpireActiveScope(0L, start))
    }

    @Test
    fun runtimeAccessibilityFlags_gatesInteractiveWindowsOnlyWhenNeeded() {
        val base = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
            AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS

        val enabledFlags = ReelPulseAccessibilityService.computeRuntimeAccessibilityFlags(
            baseFlags = base,
            islandSmartYieldEnabled = true,
            notificationListenerEnabled = false,
        )
        assertTrue((enabledFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS) != 0)
        assertTrue((enabledFlags and AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS) != 0)

        val listenerFlags = ReelPulseAccessibilityService.computeRuntimeAccessibilityFlags(
            baseFlags = enabledFlags,
            islandSmartYieldEnabled = true,
            notificationListenerEnabled = true,
        )
        assertEquals(0, listenerFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS)

        val offFlags = ReelPulseAccessibilityService.computeRuntimeAccessibilityFlags(
            baseFlags = enabledFlags,
            islandSmartYieldEnabled = false,
            notificationListenerEnabled = false,
        )
        assertEquals(0, offFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS)
    }
}
