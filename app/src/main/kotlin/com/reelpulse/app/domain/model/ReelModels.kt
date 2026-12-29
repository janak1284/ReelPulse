package com.reelpulse.app.domain.model

import java.time.LocalDate
import java.time.YearMonth

enum class ReelSurfaceType {
    REELS_TAB,
    DM_SHARED,
    EXPLORE_OR_FEED,
    UNKNOWN,
}

enum class QuotaLevel {
    UNDER_LIMIT,
    APPROACHING_WARNING,
    LIMIT_REACHED,
    SNOOZE_ACTIVE,
}

enum class IslandMode {
    AUTO,
    CUTOUT_ISLAND,
    NATIVE_LIVE_UPDATE,
    OFF,
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class TrackingMode {
    PRECISION_ACCESSIBILITY,
    LITE_USAGE_STATS,
}

enum class IslandAnchor(val label: String) {
    AUTO_CUTOUT("Auto"),
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right"),
}

data class IslandCalibration(
    val offsetXdp: Int = 0,
    val offsetYdp: Int = 0,
    val widthOffsetDp: Int = 0,
    val anchor: IslandAnchor = IslandAnchor.AUTO_CUTOUT,
) {
    companion object {
        const val MIN_OFFSET_DP = -24
        const val MAX_OFFSET_DP = 24
    }
}

enum class QuotaMode {
    BASELINE_OBSERVATION,
    ADAPTIVE_TAPER,
    FIXED_LIMIT,
}

enum class TaperPace(
    val weeklyReductionRate: Double,
    val shortLabel: String,
    val label: String,
) {
    GENTLE(0.08, "-8%/wk", "Gentle (-8%/wk)"),
    BALANCED(0.12, "-12%/wk", "Balanced (-12%/wk)"),
    AGGRESSIVE(0.20, "-20%/wk", "Aggressive (-20%/wk)"),
}

data class QuotaSettings(
    val dailyLimit: Int = DEFAULT_DAILY_LIMIT,
    val pendingDailyLimit: Int? = null,
    val pendingEffectiveLogicalDay: String? = null,
    val resetHour: Int = DEFAULT_RESET_HOUR,
    val dwellThresholdMs: Long = DEFAULT_DWELL_THRESHOLD_MS,
    val showInReelsPill: Boolean = true,
    val islandMode: IslandMode = IslandMode.AUTO,
    val enforceReelsBlock: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val quotaMode: QuotaMode = QuotaMode.BASELINE_OBSERVATION,
    val baselineStartLogicalDay: String? = null,
    val baselineAvgReels: Int? = null,
    val taperPace: TaperPace = TaperPace.BALANCED,
    val goalFloorLimit: Int = DEFAULT_GOAL_FLOOR_LIMIT,
    val adaptiveStartLogicalDay: String? = null,
    val taperHoldWeeks: Int = 0,
    val lastEvaluatedWeekIndex: Int = -1,
    val islandSmartYieldEnabled: Boolean = true,
    val diagnosticLoggingEnabled: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pulseAt50Enabled: Boolean = true,
    val breathingPauseAt80Enabled: Boolean = false,
    val trackingMode: TrackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
    val liteDailyMinutesLimit: Int = DEFAULT_LITE_MINUTES_LIMIT,
    val islandOffsetXdp: Int = 0,
    val islandOffsetYdp: Int = 0,
    val islandWidthOffsetDp: Int = 0,
    val islandAnchor: IslandAnchor = IslandAnchor.AUTO_CUTOUT,
) {
    val islandCalibration: IslandCalibration
        get() = IslandCalibration(
            offsetXdp = islandOffsetXdp.coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
            offsetYdp = islandOffsetYdp.coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
            widthOffsetDp = islandWidthOffsetDp.coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
            anchor = islandAnchor,
        )

    companion object {
        const val DEFAULT_DAILY_LIMIT = 25
        const val DEFAULT_GOAL_FLOOR_LIMIT = 15
        const val DEFAULT_LITE_MINUTES_LIMIT = 30
        const val MIN_LITE_MINUTES_LIMIT = 5
        const val MAX_LITE_MINUTES_LIMIT = 240
        const val BASELINE_DAYS = 7
        const val MIN_GOAL_FLOOR_LIMIT = 5
        const val MAX_GOAL_FLOOR_LIMIT = 150
        const val MIN_DAILY_LIMIT = 5
        const val MAX_DAILY_LIMIT = 500
        const val MAX_ADAPTIVE_TARGET_LIMIT = 2000
        const val DEFAULT_RESET_HOUR = 4
        const val DEFAULT_DWELL_THRESHOLD_MS = 1000L
        const val EMERGENCY_SNOOZE_BONUS = 5
        const val SNOOZE_COOLDOWN_MS = 30_000L
    }
}

data class DailyQuotaState(
    val logicalDay: LocalDate,
    val watchedCount: Int,
    val baseLimit: Int,
    val effectiveLimit: Int,
    val snoozeUsedToday: Boolean,
    val warning80Shown: Boolean,
    val enforceBlock: Boolean,
    val level: QuotaLevel,
    val mode: QuotaMode = QuotaMode.FIXED_LIMIT,
    val isUncapped: Boolean = false,
    val baselineDayIndex: Int? = null,
    val baselineDaysCollected: Int = 0,
    val runningBaselineAvg: Int? = null,
    val projectedStartLimit: Int? = null,
    val taperWeekIndex: Int? = null,
    val goalFloorLimit: Int = QuotaSettings.DEFAULT_GOAL_FLOOR_LIMIT,
    val holdActiveThisWeek: Boolean = false,
) {
    val remainingCount: Int
        get() = if (isUncapped) Int.MAX_VALUE else (effectiveLimit - watchedCount).coerceAtLeast(0)

    val progressFraction: Float
        get() = when {
            isUncapped -> ((baselineDayIndex ?: 1).toFloat() / QuotaSettings.BASELINE_DAYS.toFloat()).coerceIn(0f, 1f)
            effectiveLimit <= 0 -> 1f
            else -> (watchedCount.toFloat() / effectiveLimit.toFloat()).coerceIn(0f, 1.25f)
        }

    val isBlocked: Boolean
        get() = !isUncapped && enforceBlock && watchedCount >= effectiveLimit
}

data class ReelSessionRecord(
    val sessionId: String,
    val logicalDay: LocalDate,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val reelCount: Int,
) {
    val durationMs: Long
        get() = (endedAtEpochMs - startedAtEpochMs).coerceAtLeast(0L)
}

data class TodayDashboardSummary(
    val quotaState: DailyQuotaState,
    val avgDwellMs: Long,
    val totalDwellMs: Long,
    val sessionCount: Int,
    val longestSessionReels: Int,
    val underLimitStreakDays: Int,
    val recentSessions: List<ReelSessionRecord>,
    val lastInstagramEventEpochMs: Long?,
)

data class DailyTrendPoint(
    val logicalDay: LocalDate,
    val reelCount: Int,
    val limitAtDay: Int,
    val totalDwellMs: Long,
)

data class HourlyHeatmapCell(
    val dayOfWeekIso: Int, // 1 = Mon .. 7 = Sun
    val hour: Int,         // 0 .. 23
    val count: Int,
)

data class DwellDistribution(
    val quickSkipsUnder4s: Int,
    val standard4To15s: Int,
    val deepWatchOver15s: Int,
) {
    val total: Int get() = quickSkipsUnder4s + standard4To15s + deepWatchOver15s
}

data class AnalyticsOverview(
    val dailyTrends30d: List<DailyTrendPoint>,
    val heatmapCells: List<HourlyHeatmapCell>,
    val surfaceBreakdown: Map<ReelSurfaceType, Int>,
    val dwellDistribution: DwellDistribution,
    val peakHour: Int?,
    val avgDailyReels7d: Float,
    val avgDailyReels30d: Float,
    val weekOverWeekDeltaPct: Int? = null,
    val nightBingeSharePct: Int = 0,
)

data class IslandTelemetrySnapshot(
    val quotaState: DailyQuotaState,
    val sessionReelCount: Int,
    val sessionDurationMs: Long,
    val isOtherAppUsingIsland: Boolean = false,
)

data class DiagnosticTransition(
    val timestampEpochMs: Long,
    val eventType: String,
    val detail: String,
)

data class ServiceDiagnostics(
    val accessibilityEnabled: Boolean,
    val lastEventEpochMs: Long?,
    val trackedEventCountTotal: Long,
    val hasInternetPermission: Boolean = false,
    val hasBackgroundSchedulers: Boolean = false,
    val isLoggingEnabled: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = true,
    val oemLabel: String = "",
    val recentTransitions: List<DiagnosticTransition> = emptyList(),
)

enum class DayStatus {
    HEALTHY,
    WARNING,
    OVER_LIMIT,
    BASELINE,
    EMPTY,
}

data class CalendarDaySummary(
    val date: LocalDate,
    val reelCount: Int,
    val totalDwellMs: Long,
    val sessionCount: Int,
    val effectiveLimit: Int,
    val isUncapped: Boolean,
    val status: DayStatus,
    val isFuture: Boolean = false,
)

data class SessionDetailRecord(
    val sessionId: String,
    val logicalDay: LocalDate,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val reelCount: Int,
    val totalDwellMs: Long,
    val primarySurface: ReelSurfaceType,
) {
    val durationMs: Long
        get() = (endedAtEpochMs - startedAtEpochMs).coerceAtLeast(0L)

    val avgDwellMs: Long
        get() = if (reelCount > 0) totalDwellMs / reelCount else 0L
}

data class DayDetail(
    val date: LocalDate,
    val reelCount: Int,
    val effectiveLimit: Int,
    val isUncapped: Boolean,
    val status: DayStatus,
    val level: QuotaLevel,
    val totalDwellMs: Long,
    val avgDwellMs: Long,
    val streakUpToDay: Int,
    val snoozeUsed: Boolean,
    val enforceBlock: Boolean,
    val baselineDayIndex: Int? = null,
    val mode: QuotaMode = QuotaMode.FIXED_LIMIT,
    val sessions: List<SessionDetailRecord> = emptyList(),
    val isToday: Boolean = false,
) {
    val isBlocked: Boolean
        get() = !isUncapped && enforceBlock && effectiveLimit > 0 && reelCount >= effectiveLimit

    val remainingCount: Int
        get() = if (isUncapped) Int.MAX_VALUE else (effectiveLimit - reelCount).coerceAtLeast(0)
}

data class MonthDayBarPoint(
    val day: Int,
    val date: LocalDate,
    val reelCount: Int,
    val limitAtDay: Int,
    val totalDwellMs: Long,
    val status: DayStatus,
)

data class MonthInsights(
    val yearMonth: YearMonth,
    val dailyAvg: Float,
    val prevMonthDailyAvg: Float,
    val deltaPctVsPrevMonth: Int?,
    val totalReels: Int,
    val totalDwellMs: Long,
    val peakHour: Int?,
    val lateNightSharePct: Int,
    val dailyBars: List<MonthDayBarPoint>,
    val hourlyDistribution: List<Int>,
    val surfaceBreakdown: Map<ReelSurfaceType, Int>,
    val dwellDistribution: DwellDistribution,
    val daysUnderLimit: Int,
    val trackedDays: Int,
)

data class MonthSummary(
    val yearMonth: YearMonth,
    val totalReels: Int,
    val dailyAvg: Float,
    val daysUnderLimit: Int,
    val trackedDays: Int,
    val totalDwellMs: Long,
)
