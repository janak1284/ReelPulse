package com.reelpulse.app.domain.quota

import com.reelpulse.app.domain.model.DailyQuotaState
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import java.time.LocalDate
import kotlin.math.ceil

/**
 * Pure policy engine governing quota enforcement, mindful limit-increase deferral,
 * 80% warnings, and the single daily emergency +5 Reels snooze.
 */
object QuotaPolicyEngine {

    fun resolveEffectiveSettingsForDay(
        settings: QuotaSettings,
        today: LocalDate,
    ): QuotaSettings {
        val pendingLimit = settings.pendingDailyLimit ?: return settings
        val pendingDayRaw = settings.pendingEffectiveLogicalDay ?: return settings
        val effectiveDay = runCatching { LocalDate.parse(pendingDayRaw) }.getOrNull() ?: return settings

        return if (!today.isBefore(effectiveDay)) {
            settings.copy(
                dailyLimit = pendingLimit.coerceIn(QuotaSettings.MIN_DAILY_LIMIT, QuotaSettings.MAX_DAILY_LIMIT),
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            )
        } else {
            settings
        }
    }

    /**
     * Lowering the daily quota takes effect immediately; raising it is deferred to the next
     * logical day to prevent impulsive mid-binge overrides.
     */
    fun applyLimitChange(
        current: QuotaSettings,
        requestedLimit: Int,
        today: LocalDate,
    ): QuotaSettings {
        val resolved = resolveEffectiveSettingsForDay(current, today)
        val clamped = requestedLimit.coerceIn(QuotaSettings.MIN_DAILY_LIMIT, QuotaSettings.MAX_DAILY_LIMIT)
        return when {
            clamped <= resolved.dailyLimit -> resolved.copy(
                dailyLimit = clamped,
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            )
            else -> resolved.copy(
                pendingDailyLimit = clamped,
                pendingEffectiveLogicalDay = today.plusDays(1).toString(),
            )
        }
    }

    fun evaluateQuotaState(
        watchedCount: Int,
        baseLimit: Int,
        snoozeUsedToday: Boolean,
        warning80Shown: Boolean,
        enforceBlock: Boolean,
        logicalDay: LocalDate,
        mode: QuotaMode = QuotaMode.FIXED_LIMIT,
        isUncapped: Boolean = false,
        baselineDayIndex: Int? = null,
        baselineDaysCollected: Int = 0,
        runningBaselineAvg: Int? = null,
        projectedStartLimit: Int? = null,
        taperWeekIndex: Int? = null,
        goalFloorLimit: Int = QuotaSettings.DEFAULT_GOAL_FLOOR_LIMIT,
        holdActiveThisWeek: Boolean = false,
    ): DailyQuotaState {
        if (isUncapped) {
            return DailyQuotaState(
                logicalDay = logicalDay,
                watchedCount = watchedCount.coerceAtLeast(0),
                baseLimit = Int.MAX_VALUE,
                effectiveLimit = Int.MAX_VALUE,
                snoozeUsedToday = false,
                warning80Shown = false,
                enforceBlock = enforceBlock,
                level = QuotaLevel.UNDER_LIMIT,
                mode = mode,
                isUncapped = true,
                baselineDayIndex = baselineDayIndex,
                baselineDaysCollected = baselineDaysCollected,
                runningBaselineAvg = runningBaselineAvg,
                projectedStartLimit = projectedStartLimit,
                taperWeekIndex = null,
                goalFloorLimit = goalFloorLimit,
                holdActiveThisWeek = false,
            )
        }
        val maxBaseLimit = if (mode == QuotaMode.ADAPTIVE_TAPER) {
            QuotaSettings.MAX_ADAPTIVE_TARGET_LIMIT
        } else {
            QuotaSettings.MAX_DAILY_LIMIT
        }
        val safeBase = baseLimit.coerceIn(QuotaSettings.MIN_DAILY_LIMIT, maxBaseLimit)
        val effectiveLimit = if (snoozeUsedToday) {
            safeBase + QuotaSettings.EMERGENCY_SNOOZE_BONUS
        } else {
            safeBase
        }
        val warningThreshold = ceil(effectiveLimit * 0.8).toInt()
        val level = when {
            watchedCount >= effectiveLimit -> QuotaLevel.LIMIT_REACHED
            snoozeUsedToday -> QuotaLevel.SNOOZE_ACTIVE
            watchedCount >= warningThreshold -> QuotaLevel.APPROACHING_WARNING
            else -> QuotaLevel.UNDER_LIMIT
        }
        return DailyQuotaState(
            logicalDay = logicalDay,
            watchedCount = watchedCount.coerceAtLeast(0),
            baseLimit = safeBase,
            effectiveLimit = effectiveLimit,
            snoozeUsedToday = snoozeUsedToday,
            warning80Shown = warning80Shown,
            enforceBlock = enforceBlock,
            level = level,
            mode = mode,
            isUncapped = false,
            baselineDayIndex = baselineDayIndex,
            baselineDaysCollected = baselineDaysCollected,
            runningBaselineAvg = runningBaselineAvg,
            projectedStartLimit = projectedStartLimit,
            taperWeekIndex = taperWeekIndex,
            goalFloorLimit = goalFloorLimit,
            holdActiveThisWeek = holdActiveThisWeek,
        )
    }

    fun shouldTrigger80PercentWarning(state: DailyQuotaState): Boolean {
        if (state.isUncapped) return false
        if (state.warning80Shown) return false
        if (state.level == QuotaLevel.LIMIT_REACHED) return false
        val threshold = ceil(state.effectiveLimit * 0.8).toInt()
        return state.watchedCount >= threshold
    }

    fun canGrantEmergencySnooze(
        snoozeUsedToday: Boolean,
        cooldownElapsedMs: Long,
        intentionText: String,
    ): Boolean {
        if (snoozeUsedToday) return false
        if (cooldownElapsedMs < QuotaSettings.SNOOZE_COOLDOWN_MS) return false
        return intentionText.trim().length >= MIN_INTENTION_LENGTH
    }

    const val MIN_INTENTION_LENGTH = 8
}
