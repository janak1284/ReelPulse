package com.reelpulse.app.domain.quota

import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.TaperPace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AdaptiveQuotaEngineTest {

    @Test
    fun firstEvaluationWithoutBaselineStart_begins7DayUncappedBaselineImmediately() {
        val day1 = LocalDate.of(2026, 12, 13)
        val initial = QuotaSettings(
            dailyLimit = 25,
            quotaMode = QuotaMode.BASELINE_OBSERVATION,
            baselineStartLogicalDay = null,
        )

        val res = AdaptiveQuotaEngine.resolve(
            settings = initial,
            today = day1,
            dailyRollups = mapOf(day1 to 18),
            dailyOutcomes = emptyMap(),
        )

        assertTrue(res.settingsChanged)
        assertTrue(res.isUncapped)
        assertEquals(QuotaMode.BASELINE_OBSERVATION, res.mode)
        assertEquals(1, res.baselineDayIndex)
        assertEquals(18, res.runningBaselineAvg)
        assertEquals(16, res.projectedStartLimit)
        assertEquals(day1.toString(), res.updatedSettings.baselineStartLogicalDay)
    }

    @Test
    fun days1Through7_remainUncappedAndNeverTriggerBlocking() {
        val start = LocalDate.of(2026, 12, 13)
        val day7 = start.plusDays(6)
        val rollups = (0..6).associate { offset -> start.plusDays(offset.toLong()) to 40 }
        val settings = QuotaSettings(
            quotaMode = QuotaMode.BASELINE_OBSERVATION,
            baselineStartLogicalDay = start.toString(),
            taperPace = TaperPace.BALANCED,
            goalFloorLimit = 15,
        )

        val res = AdaptiveQuotaEngine.resolve(
            settings = settings,
            today = day7,
            dailyRollups = rollups,
            dailyOutcomes = emptyMap(),
        )

        assertTrue(res.isUncapped)
        assertEquals(7, res.baselineDayIndex)
        assertEquals(40, res.runningBaselineAvg)
        assertEquals(35, res.projectedStartLimit)

        val state = QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = 120,
            baseLimit = res.resolvedDailyLimit,
            snoozeUsedToday = false,
            warning80Shown = false,
            enforceBlock = true,
            logicalDay = day7,
            mode = res.mode,
            isUncapped = res.isUncapped,
            baselineDayIndex = res.baselineDayIndex,
            runningBaselineAvg = res.runningBaselineAvg,
            projectedStartLimit = res.projectedStartLimit,
        )
        assertFalse(state.isBlocked)
        assertFalse(QuotaPolicyEngine.shouldTrigger80PercentWarning(state))
    }

    @Test
    fun day8Transition_computes7DayAverageAndAppliesBalancedWeeklyTaperDownToGoalFloor() {
        val start = LocalDate.of(2026, 12, 1)
        // Total = 308 -> 7-day average = 44 Reels/day
        val rollups = mapOf(
            start.plusDays(0) to 44,
            start.plusDays(1) to 50,
            start.plusDays(2) to 38,
            start.plusDays(3) to 44,
            start.plusDays(4) to 40,
            start.plusDays(5) to 52,
            start.plusDays(6) to 40,
        )
        val initial = QuotaSettings(
            quotaMode = QuotaMode.BASELINE_OBSERVATION,
            baselineStartLogicalDay = start.toString(),
            taperPace = TaperPace.BALANCED,
            goalFloorLimit = 15,
        )

        // Day 8 (taper week 1) -> round(44 * 0.88) = 39
        val week1Day = start.plusDays(7)
        val resW1 = AdaptiveQuotaEngine.resolve(initial, week1Day, rollups, emptyMap())
        assertFalse(resW1.isUncapped)
        assertEquals(QuotaMode.ADAPTIVE_TAPER, resW1.mode)
        assertEquals(44, resW1.updatedSettings.baselineAvgReels)
        assertEquals(39, resW1.resolvedDailyLimit)
        assertEquals(1, resW1.taperWeekIndex)
        assertNull(resW1.baselineDayIndex)

        // Week 2 (after an active Week 1) -> round(44 * 0.88^2) = 34
        val activeRollupsW1 = rollups + (0 until 7).associate { start.plusDays(7L + it) to 38 }
        val resW2 = AdaptiveQuotaEngine.resolve(resW1.updatedSettings, start.plusDays(14), activeRollupsW1, emptyMap())
        assertEquals(34, resW2.resolvedDailyLimit)
        assertEquals(2, resW2.taperWeekIndex)

        // Far future (Week 12, after 11 active taper weeks) -> clamps cleanly at 15 goal floor
        val activeRollupsAll = (0 until 90).associate { start.plusDays(it.toLong()) to (rollups[start.plusDays(it.toLong())] ?: 30) }
        val resW12 = AdaptiveQuotaEngine.resolve(resW2.updatedSettings, start.plusDays(7 + 77), activeRollupsAll, emptyMap())
        assertEquals(15, resW12.resolvedDailyLimit)
    }

    @Test
    fun antiRelapseHold_pausesStepDownWhen3PlusSnoozedLimitDaysOccurredInPriorWeek() {
        val start = LocalDate.of(2026, 12, 1)
        val adaptiveStart = start.plusDays(7)
        val settingsW1 = QuotaSettings(
            quotaMode = QuotaMode.ADAPTIVE_TAPER,
            baselineStartLogicalDay = start.toString(),
            adaptiveStartLogicalDay = adaptiveStart.toString(),
            baselineAvgReels = 44,
            taperPace = TaperPace.BALANCED,
            goalFloorLimit = 15,
            taperHoldWeeks = 0,
            lastEvaluatedWeekIndex = 0,
        )

        val struggleWeek = (0 until 4).associate { offset ->
            val day = adaptiveStart.plusDays(offset.toLong())
            day to DayQuotaOutcome(
                logicalDay = day,
                baseLimit = 39,
                watchedCount = 41,
                snoozeUsed = true,
            )
        }

        val resW2 = AdaptiveQuotaEngine.resolve(
            settings = settingsW1,
            today = adaptiveStart.plusDays(7),
            dailyRollups = emptyMap(),
            dailyOutcomes = struggleWeek,
        )

        assertTrue(resW2.holdActiveThisWeek)
        assertEquals(1, resW2.updatedSettings.taperHoldWeeks)
        // Keeps Week 1 target of 39 rather than stepping down to 34
        assertEquals(39, resW2.resolvedDailyLimit)
    }

    @Test
    fun fewerThanThreeActiveDaysInBaseline_staysUncappedUntilThreeActiveDaysRecorded() {
        val start = LocalDate.of(2026, 12, 1)
        val twoActiveRollups = mapOf(
            start.plusDays(0) to 40,
            start.plusDays(3) to 60,
        )
        val settings = QuotaSettings(
            quotaMode = QuotaMode.BASELINE_OBSERVATION,
            baselineStartLogicalDay = start.toString(),
            goalFloorLimit = 15,
        )

        // Day 8 with only 2 active days -> stays uncapped in baseline, avg over active days = (40+60)/2 = 50
        val resDay8 = AdaptiveQuotaEngine.resolve(settings, start.plusDays(7), twoActiveRollups, emptyMap())
        assertTrue(resDay8.isUncapped)
        assertEquals(QuotaMode.BASELINE_OBSERVATION, resDay8.mode)
        assertEquals(2, resDay8.baselineDaysCollected)
        assertEquals(50, resDay8.runningBaselineAvg)

        // Zero reels during baseline -> stays uncapped instead of silently graduating to 15
        val resZero = AdaptiveQuotaEngine.resolve(settings, start.plusDays(7), emptyMap(), emptyMap())
        assertTrue(resZero.isUncapped)
        assertEquals(QuotaMode.BASELINE_OBSERVATION, resZero.mode)
        assertEquals(0, resZero.baselineDaysCollected)

        // Add 3rd active day -> graduates with active-day average (40 + 60 + 50) / 3 = 50 -> 44 at -12%/wk
        val threeActiveRollups = twoActiveRollups + (start.plusDays(5) to 50)
        val resGrad = AdaptiveQuotaEngine.resolve(settings, start.plusDays(7), threeActiveRollups, emptyMap())
        assertFalse(resGrad.isUncapped)
        assertEquals(QuotaMode.ADAPTIVE_TAPER, resGrad.mode)
        assertEquals(50, resGrad.updatedSettings.baselineAvgReels)
        assertEquals(44, resGrad.resolvedDailyLimit)
    }

    @Test
    fun inactiveTaperWeek_doesNotCompoundWeeklyReduction() {
        val start = LocalDate.of(2026, 12, 1)
        val adaptiveStart = start.plusDays(7)
        val settingsW1 = QuotaSettings(
            quotaMode = QuotaMode.ADAPTIVE_TAPER,
            baselineStartLogicalDay = start.toString(),
            adaptiveStartLogicalDay = adaptiveStart.toString(),
            baselineAvgReels = 100,
            taperPace = TaperPace.BALANCED,
            goalFloorLimit = 15,
            lastEvaluatedWeekIndex = 0,
        )

        // Week 1 had zero activity (e.g., user took a break / uninstalled IG)
        val resW2 = AdaptiveQuotaEngine.resolve(
            settings = settingsW1,
            today = adaptiveStart.plusDays(7),
            dailyRollups = emptyMap(),
            dailyOutcomes = emptyMap(),
        )
        // Must stay at Week 1 target (88) instead of compounding to 77
        assertEquals(88, resW2.resolvedDailyLimit)
    }

    @Test
    fun heavy500Baseline_tapersSmoothlyWithoutCliffDroppingTo200() {
        val start = LocalDate.of(2026, 12, 1)
        val rollups = (0 until 7).associate { offset -> start.plusDays(offset.toLong()) to 500 }
        val initial = QuotaSettings(
            quotaMode = QuotaMode.BASELINE_OBSERVATION,
            baselineStartLogicalDay = start.toString(),
            taperPace = TaperPace.BALANCED,
            goalFloorLimit = 15,
        )

        // Day 8 (Week 1) -> round(500 * 0.88) = 440 (no cliff-drop to 200)
        val w1 = AdaptiveQuotaEngine.resolve(initial, start.plusDays(7), rollups, emptyMap())
        assertFalse(w1.isUncapped)
        assertEquals(QuotaMode.ADAPTIVE_TAPER, w1.mode)
        assertEquals(500, w1.updatedSettings.baselineAvgReels)
        assertEquals(440, w1.resolvedDailyLimit)

        // Week 2 (after an active Week 1) -> round(500 * 0.88^2) = 387
        val activeW1Rollups = rollups + (7 until 14).associate { offset -> start.plusDays(offset.toLong()) to 420 }
        val w2 = AdaptiveQuotaEngine.resolve(w1.updatedSettings, start.plusDays(14), activeW1Rollups, emptyMap())
        assertEquals(387, w2.resolvedDailyLimit)

        // Policy evaluation preserves high adaptive target without clamping to 200
        val state = QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = 400,
            baseLimit = w1.resolvedDailyLimit,
            snoozeUsedToday = false,
            warning80Shown = false,
            enforceBlock = true,
            logicalDay = start.plusDays(7),
            mode = QuotaMode.ADAPTIVE_TAPER,
        )
        assertEquals(440, state.effectiveLimit)
        assertFalse(state.isBlocked)

        // Also supports realistic high Goal Floor (150)
        val highFloor = AdaptiveQuotaEngine.computeWeeklyTarget(
            baselineAvg = 500,
            effectiveSteps = 20,
            goalFloor = 150,
            pace = TaperPace.BALANCED,
        )
        assertEquals(150, highFloor)
    }
}
