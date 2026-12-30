package com.reelpulse.app.service

import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ThemeMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReliabilityFixesTest {

    @Test
    fun coldStartTreeRetry_recoversAfterTwoNullAttemptsAt200MsIntervals() = runTest {
        var calls = 0
        val recordedDelays = mutableListOf<Long>()
        val result = ColdStartTreeRetryPolicy.retryUntilNonEmpty(
            maxRetries = 3,
            retryDelayMs = 200L,
            delayFn = { ms -> recordedDelays.add(ms) },
            fetch = {
                calls++
                if (calls < 3) emptyList() else listOf("root_node")
            },
        )

        assertEquals(listOf("root_node"), result)
        assertEquals(3, calls)
        assertEquals(listOf(200L, 200L), recordedDelays)
    }

    @Test
    fun coldStartTreeRetry_stopsAfterMaxRetriesWhenStillEmpty() = runTest {
        var calls = 0
        val recordedDelays = mutableListOf<Long>()
        val result = ColdStartTreeRetryPolicy.retryUntilNonEmpty(
            maxRetries = 3,
            retryDelayMs = 200L,
            delayFn = { ms -> recordedDelays.add(ms) },
            fetch = {
                calls++
                emptyList<String>()
            },
        )

        assertTrue(result.isEmpty())
        assertEquals(4, calls) // initial attempt + 3 retries
        assertEquals(listOf(200L, 200L, 200L), recordedDelays)
    }

    @Test
    fun serviceHealthMonitor_detectsAggressiveOemKillers() {
        val (oneplusAgg, oneplusLabel) = ServiceHealthMonitor.detectOem("OnePlus", "OnePlus", "CPH2717_15.0")
        assertTrue(oneplusAgg)
        assertEquals("OnePlus / OxygenOS", oneplusLabel)

        val (oppoAgg, oppoLabel) = ServiceHealthMonitor.detectOem("OPPO", "OPPO", "ColorOS 17")
        assertTrue(oppoAgg)
        assertEquals("OPPO / ColorOS", oppoLabel)

        val (pixelAgg, pixelLabel) = ServiceHealthMonitor.detectOem("Google", "google", "AP4A")
        assertFalse(pixelAgg)
        assertEquals("Google", pixelLabel)
    }

    @Test
    fun serviceDiagnosticsLog_isOptInBoundedTo200AndSanitizesEntries() {
        val log = ServiceDiagnosticsLog()
        assertFalse(log.isEnabled)
        assertEquals(200, ServiceDiagnosticsLog.MAX_ENTRIES)

        // Disabled by default -> records nothing
        log.record(ServiceDiagnosticsLog.EVT_CLASSIFY_HIT, "should_ignore")
        assertTrue(log.recentTransitions.value.isEmpty())

        // Opt-in enabled -> retains 200 entries, drops oldest at 201
        log.setEnabled(true)
        repeat(201) { idx ->
            log.record(ServiceDiagnosticsLog.EVT_DWELL_COMMIT, "entry_$idx\nline2", timestampEpochMs = 1_000L + idx)
        }
        val entries = log.recentTransitions.value
        assertEquals(200, entries.size)
        assertEquals("entry_1 line2", entries.first().detail)
        assertEquals("entry_200 line2", entries.last().detail)

        val snapshot = log.snapshot(
            accessibilityEnabled = true,
            lastEventEpochMs = 2_000L,
            trackedEventCountTotal = 201L,
            batteryHealth = BatteryHealthStatus(false, true, "OnePlus / OxygenOS"),
        )
        val report = log.formatSanitizedReport(snapshot)
        assertTrue(report.contains("oem=OnePlus / OxygenOS"))
        assertTrue(report.contains("battery_unrestricted=false"))
        assertTrue(report.contains("transition_count=200"))

        // Disabling clears buffered data immediately
        log.setEnabled(false)
        assertTrue(log.recentTransitions.value.isEmpty())
    }

    @Test
    fun logicalDayRolloverTracker_emitsAtMostOncePerActualRollover() {
        val tracker = LogicalDayRolloverTracker()
        val day1 = LocalDate.of(2026, 12, 29)
        val day2 = LocalDate.of(2026, 12, 30)

        // Initial observation initializes without firing rollover
        assertFalse(tracker.checkAndAdvance(day1))
        assertEquals(day1, tracker.currentDay())

        // Repeated checks on same logical day never emit rollover
        repeat(20) {
            assertFalse(tracker.checkAndAdvance(day1))
        }

        // Actual calendar rollover emits exactly once
        assertTrue(tracker.checkAndAdvance(day2))
        assertFalse(tracker.checkAndAdvance(day2))
        assertFalse(tracker.checkAndAdvance(day2))
    }

    @Test
    fun serviceRelevantSettingsKey_ignoresUiOnlyAndDiagnosticFields() {
        val base = QuotaSettings(
            dailyLimit = 25,
            dwellThresholdMs = 1_000L,
            themeMode = ThemeMode.DARK,
            diagnosticLoggingEnabled = false,
            onboardingCompleted = false,
        )
        val uiAndDiagOnly = base.copy(
            themeMode = ThemeMode.LIGHT,
            diagnosticLoggingEnabled = true,
            onboardingCompleted = true,
        )
        assertEquals(
            ServiceRelevantSettingsKey.from(base),
            ServiceRelevantSettingsKey.from(uiAndDiagOnly),
        )

        val changedLimit = base.copy(dailyLimit = 30)
        assertNotEquals(
            ServiceRelevantSettingsKey.from(base),
            ServiceRelevantSettingsKey.from(changedLimit),
        )

        val changedDwell = base.copy(dwellThresholdMs = 1_500L)
        assertNotEquals(
            ServiceRelevantSettingsKey.from(base),
            ServiceRelevantSettingsKey.from(changedDwell),
        )

        val changedOffset = base.copy(islandOffsetXdp = 4)
        assertNotEquals(
            ServiceRelevantSettingsKey.from(base),
            ServiceRelevantSettingsKey.from(changedOffset),
        )
    }
}
