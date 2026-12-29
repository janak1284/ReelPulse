package com.reelpulse.app.domain.quota

import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.TaperPace
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Outcome snapshot for a logical day used for anti-relapse hold evaluation.
 */
data class DayQuotaOutcome(
    val logicalDay: LocalDate,
    val baseLimit: Int,
    val watchedCount: Int,
    val snoozeUsed: Boolean,
)

/**
 * Pure, lazily evaluated adaptive baseline + weekly taper result.
 */
data class AdaptiveResolution(
    val updatedSettings: QuotaSettings,
    val settingsChanged: Boolean,
    val mode: QuotaMode,
    val isUncapped: Boolean,
    val resolvedDailyLimit: Int,
    val baselineDayIndex: Int?,
    val baselineDaysCollected: Int,
    val runningBaselineAvg: Int?,
    val projectedStartLimit: Int?,
    val taperWeekIndex: Int?,
    val holdActiveThisWeek: Boolean,
)

/**
 * Pure policy calculator for the 7-day uncapped Baseline Observation week and subsequent
 * weekly compounding reduction toward the healthy goal floor. Zero background timers needed.
 */
object AdaptiveQuotaEngine {

    private const val RELAPSE_SNOOZE_HOLD_THRESHOLD = 3
    const val MIN_ACTIVE_BASELINE_DAYS = 3

    fun resolve(
        settings: QuotaSettings,
        today: LocalDate,
        dailyRollups: Map<LocalDate, Int>,
        dailyOutcomes: Map<LocalDate, DayQuotaOutcome>,
    ): AdaptiveResolution {
        val safeGoal = settings.goalFloorLimit.coerceIn(
            QuotaSettings.MIN_GOAL_FLOOR_LIMIT,
            QuotaSettings.MAX_GOAL_FLOOR_LIMIT,
        )

        if (settings.quotaMode == QuotaMode.FIXED_LIMIT) {
            val fixedResolved = QuotaPolicyEngine.resolveEffectiveSettingsForDay(settings, today)
            val changed = fixedResolved != settings
            return AdaptiveResolution(
                updatedSettings = fixedResolved,
                settingsChanged = changed,
                mode = QuotaMode.FIXED_LIMIT,
                isUncapped = false,
                resolvedDailyLimit = fixedResolved.dailyLimit,
                baselineDayIndex = null,
                baselineDaysCollected = 0,
                runningBaselineAvg = fixedResolved.baselineAvgReels,
                projectedStartLimit = null,
                taperWeekIndex = null,
                holdActiveThisWeek = false,
            )
        }

        val parsedBaselineStart = settings.baselineStartLogicalDay?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }

        // Upgrade / first-run path: begin 7-day uncapped baseline immediately on today's logical day.
        var working = settings
        var changed = false
        val baselineStart = if (parsedBaselineStart == null) {
            changed = true
            working = working.copy(
                quotaMode = QuotaMode.BASELINE_OBSERVATION,
                baselineStartLogicalDay = today.toString(),
                baselineAvgReels = null,
                adaptiveStartLogicalDay = null,
                taperHoldWeeks = 0,
                lastEvaluatedWeekIndex = -1,
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            )
            today
        } else {
            parsedBaselineStart
        }

        val elapsedDays = ChronoUnit.DAYS.between(baselineStart, today).toInt().coerceAtLeast(0)

        // Phase 1: Days 1..7 uncapped calibration week (and stay uncapped until >= 3 active days are recorded).
        val activeBaselineDays = (0 until QuotaSettings.BASELINE_DAYS).count { offset ->
            (dailyRollups[baselineStart.plusDays(offset.toLong())] ?: 0) > 0
        }
        if ((elapsedDays < QuotaSettings.BASELINE_DAYS || activeBaselineDays < MIN_ACTIVE_BASELINE_DAYS) &&
            working.baselineAvgReels == null
        ) {
            val dayIndex = (elapsedDays + 1).coerceAtMost(QuotaSettings.BASELINE_DAYS)
            val observedEnd = minOf(elapsedDays, QuotaSettings.BASELINE_DAYS - 1)
            val activeValues = (0..observedEnd).mapNotNull { offset ->
                (dailyRollups[baselineStart.plusDays(offset.toLong())] ?: 0).takeIf { it > 0 }
            }
            val daysCollected = activeValues.size
            val runningAvg = if (activeValues.isNotEmpty()) {
                activeValues.average().roundToInt()
            } else {
                null
            }
            val projectedWeek1 = runningAvg?.let { avg ->
                computeWeeklyTarget(
                    baselineAvg = avg.coerceAtLeast(safeGoal),
                    effectiveSteps = 1,
                    goalFloor = safeGoal,
                    pace = working.taperPace,
                )
            }
            if (working.quotaMode != QuotaMode.BASELINE_OBSERVATION) {
                working = working.copy(quotaMode = QuotaMode.BASELINE_OBSERVATION)
                changed = true
            }
            return AdaptiveResolution(
                updatedSettings = working,
                settingsChanged = changed,
                mode = QuotaMode.BASELINE_OBSERVATION,
                isUncapped = true,
                resolvedDailyLimit = Int.MAX_VALUE,
                baselineDayIndex = dayIndex,
                baselineDaysCollected = daysCollected,
                runningBaselineAvg = runningAvg,
                projectedStartLimit = projectedWeek1,
                taperWeekIndex = null,
                holdActiveThisWeek = false,
            )
        }

        // Phase 2: Day 8+ (with >= 3 active days) lazy graduation into Adaptive Taper & weekly compounding step-down.
        val adaptiveStart = working.adaptiveStartLogicalDay?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        } ?: baselineStart.plusDays(QuotaSettings.BASELINE_DAYS.toLong())

        val lockedBaseline = working.baselineAvgReels ?: run {
            val activeBaselineValues = (0 until QuotaSettings.BASELINE_DAYS).mapNotNull { offset ->
                (dailyRollups[baselineStart.plusDays(offset.toLong())] ?: 0).takeIf { it > 0 }
            }
            val rawAvg = if (activeBaselineValues.isNotEmpty()) {
                activeBaselineValues.average().roundToInt()
            } else {
                safeGoal
            }
            rawAvg.coerceAtLeast(safeGoal)
        }

        if (working.baselineAvgReels == null ||
            working.adaptiveStartLogicalDay == null ||
            working.quotaMode != QuotaMode.ADAPTIVE_TAPER
        ) {
            working = working.copy(
                quotaMode = QuotaMode.ADAPTIVE_TAPER,
                baselineAvgReels = lockedBaseline,
                adaptiveStartLogicalDay = adaptiveStart.toString(),
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            )
            changed = true
        }

        val weekIndex = (ChronoUnit.DAYS.between(adaptiveStart, today).toInt() / QuotaSettings.BASELINE_DAYS)
            .coerceAtLeast(0)

        var holdWeeks = working.taperHoldWeeks.coerceAtLeast(0)
        var lastEvaluatedWeek = working.lastEvaluatedWeekIndex

        val previousWeekStruggleCount = if (weekIndex > 0) {
            val prevWeekStart = adaptiveStart.plusDays(((weekIndex - 1) * QuotaSettings.BASELINE_DAYS).toLong())
            (0 until QuotaSettings.BASELINE_DAYS).count { offset ->
                val day = prevWeekStart.plusDays(offset.toLong())
                val outcome = dailyOutcomes[day]
                outcome != null && outcome.snoozeUsed && outcome.watchedCount >= outcome.baseLimit
            }
        } else {
            0
        }

        if (weekIndex > lastEvaluatedWeek) {
            if (weekIndex > 0 && previousWeekStruggleCount >= RELAPSE_SNOOZE_HOLD_THRESHOLD) {
                holdWeeks += 1
            }
            lastEvaluatedWeek = weekIndex
            working = working.copy(
                taperHoldWeeks = holdWeeks,
                lastEvaluatedWeekIndex = lastEvaluatedWeek,
            )
            changed = true
        }

        // Do not compound weekly taper reductions across completely inactive weeks.
        val inactivePriorWeeks = (0 until weekIndex).count { priorWeek ->
            val wkStart = adaptiveStart.plusDays((priorWeek * QuotaSettings.BASELINE_DAYS).toLong())
            val wkTotal = (0 until QuotaSettings.BASELINE_DAYS).sumOf { offset ->
                dailyRollups[wkStart.plusDays(offset.toLong())] ?: 0
            }
            wkTotal == 0
        }

        val effectiveSteps = (weekIndex + 1 - holdWeeks - inactivePriorWeeks).coerceAtLeast(1)
        val targetLimit = computeWeeklyTarget(
            baselineAvg = lockedBaseline,
            effectiveSteps = effectiveSteps,
            goalFloor = safeGoal,
            pace = working.taperPace,
        )

        if (working.dailyLimit != targetLimit) {
            working = working.copy(dailyLimit = targetLimit)
            changed = true
        }

        return AdaptiveResolution(
            updatedSettings = working,
            settingsChanged = changed,
            mode = QuotaMode.ADAPTIVE_TAPER,
            isUncapped = false,
            resolvedDailyLimit = targetLimit,
            baselineDayIndex = null,
            baselineDaysCollected = QuotaSettings.BASELINE_DAYS,
            runningBaselineAvg = lockedBaseline,
            projectedStartLimit = null,
            taperWeekIndex = weekIndex + 1,
            holdActiveThisWeek = weekIndex > 0 && previousWeekStruggleCount >= RELAPSE_SNOOZE_HOLD_THRESHOLD,
        )
    }

    fun computeWeeklyTarget(
        baselineAvg: Int,
        effectiveSteps: Int,
        goalFloor: Int,
        pace: TaperPace,
    ): Int {
        val safeFloor = goalFloor.coerceIn(
            QuotaSettings.MIN_GOAL_FLOOR_LIMIT,
            QuotaSettings.MAX_GOAL_FLOOR_LIMIT,
        )
        val safeBaseline = baselineAvg.coerceAtLeast(safeFloor)
        val retention = (1.0 - pace.weeklyReductionRate).pow(effectiveSteps.coerceAtLeast(1))
        val raw = (safeBaseline * retention).roundToInt()
        return raw.coerceIn(safeFloor, QuotaSettings.MAX_ADAPTIVE_TARGET_LIMIT)
    }
}
