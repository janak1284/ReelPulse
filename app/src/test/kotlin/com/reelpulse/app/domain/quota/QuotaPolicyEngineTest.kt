package com.reelpulse.app.domain.quota

import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class QuotaPolicyEngineTest {

    private val today = LocalDate.of(2026, 12, 12)

    @Test
    fun loweringLimit_appliesImmediatelyAndClearsPending() {
        val initial = QuotaSettings(
            dailyLimit = 30,
            pendingDailyLimit = 40,
            pendingEffectiveLogicalDay = today.plusDays(1).toString(),
        )
        val updated = QuotaPolicyEngine.applyLimitChange(initial, requestedLimit = 20, today = today)
        assertEquals(20, updated.dailyLimit)
        assertNull(updated.pendingDailyLimit)
        assertNull(updated.pendingEffectiveLogicalDay)
    }

    @Test
    fun raisingLimit_defersUntilTomorrow() {
        val initial = QuotaSettings(dailyLimit = 25)
        val updated = QuotaPolicyEngine.applyLimitChange(initial, requestedLimit = 40, today = today)
        assertEquals(25, updated.dailyLimit)
        assertEquals(40, updated.pendingDailyLimit)
        assertEquals(today.plusDays(1).toString(), updated.pendingEffectiveLogicalDay)

        // Still tomorrow's change -> not promoted today
        assertEquals(25, QuotaPolicyEngine.resolveEffectiveSettingsForDay(updated, today).dailyLimit)
        // Next logical day -> promoted
        val nextDay = QuotaPolicyEngine.resolveEffectiveSettingsForDay(updated, today.plusDays(1))
        assertEquals(40, nextDay.dailyLimit)
        assertNull(nextDay.pendingDailyLimit)
    }

    @Test
    fun warningAndBlockThresholds_evaluateAccurately() {
        val warnState = QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = 20,
            baseLimit = 25,
            snoozeUsedToday = false,
            warning80Shown = false,
            enforceBlock = true,
            logicalDay = today,
        )
        assertEquals(QuotaLevel.APPROACHING_WARNING, warnState.level)
        assertTrue(QuotaPolicyEngine.shouldTrigger80PercentWarning(warnState))

        val alreadyWarned = warnState.copy(warning80Shown = true)
        assertFalse(QuotaPolicyEngine.shouldTrigger80PercentWarning(alreadyWarned))

        val blocked = QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = 25,
            baseLimit = 25,
            snoozeUsedToday = false,
            warning80Shown = true,
            enforceBlock = true,
            logicalDay = today,
        )
        assertEquals(QuotaLevel.LIMIT_REACHED, blocked.level)
        assertTrue(blocked.isBlocked)
    }

    @Test
    fun emergencySnooze_requiresCooldownAndIntentionAndSingleUse() {
        assertFalse(QuotaPolicyEngine.canGrantEmergencySnooze(false, 29_999L, "Check friend video"))
        assertFalse(QuotaPolicyEngine.canGrantEmergencySnooze(false, 30_000L, "short"))
        assertFalse(QuotaPolicyEngine.canGrantEmergencySnooze(true, 30_000L, "Check friend video"))
        assertTrue(QuotaPolicyEngine.canGrantEmergencySnooze(false, 30_000L, "Check friend video"))
    }

    @Test
    fun fixedLimit_supportsUpTo500ReelsPerDayAndAdaptiveAllowsHigherTargets() {
        val initial = QuotaSettings(dailyLimit = 250)
        val raised = QuotaPolicyEngine.applyLimitChange(initial, requestedLimit = 500, today = today)
        assertEquals(500, raised.pendingDailyLimit)

        val nextDay = QuotaPolicyEngine.resolveEffectiveSettingsForDay(raised, today.plusDays(1))
        assertEquals(500, nextDay.dailyLimit)

        val overMax = QuotaPolicyEngine.applyLimitChange(nextDay, requestedLimit = 800, today = today.plusDays(1))
        assertEquals(500, overMax.dailyLimit)

        val fixedState = QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = 420,
            baseLimit = 500,
            snoozeUsedToday = false,
            warning80Shown = false,
            enforceBlock = true,
            logicalDay = today,
        )
        assertEquals(500, fixedState.effectiveLimit)
        assertEquals(QuotaLevel.APPROACHING_WARNING, fixedState.level)

        val adaptiveState = QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = 450,
            baseLimit = 620,
            snoozeUsedToday = false,
            warning80Shown = false,
            enforceBlock = true,
            logicalDay = today,
            mode = com.reelpulse.app.domain.model.QuotaMode.ADAPTIVE_TAPER,
        )
        assertEquals(620, adaptiveState.effectiveLimit)
        assertEquals(QuotaLevel.UNDER_LIMIT, adaptiveState.level)
    }
}
