package com.reelpulse.app.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.service.quicksettings.Tile
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.TrackingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class BankingCoexistenceTest {

    // ── BankingPauseTileService state logic ────────────────────────────────

    @Test
    fun bankingPauseTile_precisionEnabled_isActiveAndDisablesSelfOnTap() {
        val display = BankingPauseTileStateResolver.resolveDisplayState(
            isAccessibilityEnabled = true,
            trackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
        )
        assertEquals(Tile.STATE_ACTIVE, display.tileState)
        assertEquals("Pause ReelPulse", display.label)
        assertEquals("Tap to pause", display.subtitle)

        val action = BankingPauseTileStateResolver.resolveTapAction(
            isAccessibilityEnabled = true,
            trackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
        )
        assertEquals(BankingTileTapAction.DISABLE_SELF_AND_NOTIFY, action)
    }

    @Test
    fun bankingPauseTile_precisionDisabled_isInactiveBankingSafeAndOpensSettings() {
        val display = BankingPauseTileStateResolver.resolveDisplayState(
            isAccessibilityEnabled = false,
            trackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
        )
        assertEquals(Tile.STATE_INACTIVE, display.tileState)
        assertEquals("Banking-safe", display.subtitle)

        val action = BankingPauseTileStateResolver.resolveTapAction(
            isAccessibilityEnabled = false,
            trackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
        )
        assertEquals(BankingTileTapAction.OPEN_ACCESSIBILITY_SETTINGS, action)
    }

    @Test
    fun bankingPauseTile_liteMode_isInactiveAndNoOp() {
        val display = BankingPauseTileStateResolver.resolveDisplayState(
            isAccessibilityEnabled = false,
            trackingMode = TrackingMode.LITE_USAGE_STATS,
        )
        assertEquals(Tile.STATE_INACTIVE, display.tileState)
        assertEquals("Lite mode", display.subtitle)

        val action = BankingPauseTileStateResolver.resolveTapAction(
            isAccessibilityEnabled = true,
            trackingMode = TrackingMode.LITE_USAGE_STATS,
        )
        assertEquals(BankingTileTapAction.NO_OP_LITE_MODE, action)
    }

    // ── 30-second scope watchdog & dynamic interactive window flag ─────────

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

        // Smart yield ON + NO NotificationListener -> flag enabled
        val enabledFlags = ReelPulseAccessibilityService.computeRuntimeAccessibilityFlags(
            baseFlags = base,
            islandSmartYieldEnabled = true,
            notificationListenerEnabled = false,
        )
        assertTrue((enabledFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS) != 0)
        assertTrue((enabledFlags and AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS) != 0)

        // Smart yield ON + NotificationListener enabled -> flag cleared
        val listenerFlags = ReelPulseAccessibilityService.computeRuntimeAccessibilityFlags(
            baseFlags = enabledFlags,
            islandSmartYieldEnabled = true,
            notificationListenerEnabled = true,
        )
        assertEquals(0, listenerFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS)

        // Smart yield OFF -> flag cleared even without NotificationListener
        val offFlags = ReelPulseAccessibilityService.computeRuntimeAccessibilityFlags(
            baseFlags = enabledFlags,
            islandSmartYieldEnabled = false,
            notificationListenerEnabled = false,
        )
        assertEquals(0, offFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS)
    }

    // ── UsageStatsInstagramTracker session aggregation ─────────────────────

    @Test
    fun aggregateSessions_pairsMergesFiltersGlitchesAndRespectsLogicalDay() {
        val zone = ZoneId.of("UTC")
        // Dec 29, 2026 10:00 UTC
        val base = ZonedDateTime.of(2026, 12, 29, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        // Dec 30, 2026 02:30 UTC (before 04:00 reset -> belongs to Dec 29 logical day!)
        val lateNight = ZonedDateTime.of(2026, 12, 30, 2, 30, 0, 0, zone).toInstant().toEpochMilli()

        val events = listOf(
            // Non-Instagram noise should be ignored
            UsageEventSample("com.whatsapp", UsageEventSample.TYPE_FOREGROUND, base),
            UsageEventSample("com.whatsapp", UsageEventSample.TYPE_BACKGROUND, base + 120_000L),
            // Session 1: 2m + 3s gap + 1m -> merged into 3m 3s
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_FOREGROUND, base),
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_BACKGROUND, base + 120_000L),
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_FOREGROUND, base + 123_000L),
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_STOPPED, base + 183_000L),
            // Glitch < 1s -> dropped
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_FOREGROUND, base + 300_000L),
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_BACKGROUND, base + 300_400L),
            // Session 2: late night before 4AM reset -> rolls into Dec 29 (5m)
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_FOREGROUND, lateNight),
            UsageEventSample("com.instagram.android", UsageEventSample.TYPE_BACKGROUND, lateNight + 300_000L),
        )

        val days = UsageStatsInstagramTracker.aggregateSessions(
            events = events,
            resetHour = 4,
            zoneId = zone,
            nowMs = lateNight + 600_000L,
        )

        assertEquals(1, days.size)
        val dec29 = days[LocalDate.of(2026, 12, 29)]!!
        assertEquals(2, dec29.sessions.size)
        assertEquals(183_000L + 300_000L, dec29.totalDurationMs)
        assertEquals(8, dec29.totalMinutes)

        val snapshot = LiteUsageSnapshot(hasPermission = true, daysByDate = days)
        val detail = snapshot.toDayDetail(
            date = LocalDate.of(2026, 12, 29),
            dailyMinutesLimit = 10,
            today = LocalDate.of(2026, 12, 29),
        )
        assertEquals(8, detail.reelCount)
        assertEquals(10, detail.effectiveLimit)
        assertEquals(QuotaLevel.APPROACHING_WARNING, detail.level)
        assertEquals(DayStatus.WARNING, detail.status)
    }

    @Test
    fun aggregateSessions_emptyEventsReturnsEmptyMap() {
        val result = UsageStatsInstagramTracker.aggregateSessions(emptyList())
        assertTrue(result.isEmpty())
    }
}
