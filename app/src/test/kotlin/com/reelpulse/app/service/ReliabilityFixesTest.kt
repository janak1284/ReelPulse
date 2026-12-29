package com.reelpulse.app.service

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun serviceDiagnosticsLog_isOptInBoundedTo50AndSanitizesEntries() {
        val log = ServiceDiagnosticsLog()
        assertFalse(log.isEnabled)

        // Disabled by default -> records nothing
        log.record(ServiceDiagnosticsLog.EVT_CLASSIFY_HIT, "should_ignore")
        assertTrue(log.recentTransitions.value.isEmpty())

        // Opt-in enabled -> retains only last 50 entries
        log.setEnabled(true)
        repeat(65) { idx ->
            log.record(ServiceDiagnosticsLog.EVT_DWELL_COMMIT, "entry_$idx\nline2", timestampEpochMs = 1_000L + idx)
        }
        val entries = log.recentTransitions.value
        assertEquals(50, entries.size)
        assertEquals("entry_15 line2", entries.first().detail)
        assertEquals("entry_64 line2", entries.last().detail)

        val snapshot = log.snapshot(
            accessibilityEnabled = true,
            lastEventEpochMs = 2_000L,
            trackedEventCountTotal = 65L,
            batteryHealth = BatteryHealthStatus(false, true, "OnePlus / OxygenOS"),
        )
        val report = log.formatSanitizedReport(snapshot)
        assertTrue(report.contains("oem=OnePlus / OxygenOS"))
        assertTrue(report.contains("battery_unrestricted=false"))
        assertTrue(report.contains("transition_count=50"))

        // Disabling clears buffered data immediately
        log.setEnabled(false)
        assertTrue(log.recentTransitions.value.isEmpty())
    }
}
