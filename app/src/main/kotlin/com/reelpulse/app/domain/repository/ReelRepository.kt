package com.reelpulse.app.domain.repository

import com.reelpulse.app.domain.model.AnalyticsOverview
import com.reelpulse.app.domain.model.CalendarDaySummary
import com.reelpulse.app.domain.model.DailyQuotaState
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.IslandAnchor
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.MonthInsights
import com.reelpulse.app.domain.model.MonthSummary
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.domain.model.TodayDashboardSummary
import com.reelpulse.app.domain.model.TrackingMode
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth

interface ReelRepository {
    fun observeSettings(): Flow<QuotaSettings>
    fun observeTodaySummary(): Flow<TodayDashboardSummary>
    fun observeAnalyticsOverview(): Flow<AnalyticsOverview>
    fun observeMonthDays(yearMonth: YearMonth): Flow<List<CalendarDaySummary>>
    fun observeDayDetail(date: LocalDate): Flow<DayDetail>
    fun observeMonthInsights(yearMonth: YearMonth): Flow<MonthInsights>
    fun observeYearOverview(year: Int): Flow<List<MonthSummary>>
    fun observeYearDailyStatus(year: Int): Flow<List<CalendarDaySummary>>
    fun observeAvailableYears(): Flow<List<Int>>
    fun observeTotalEventCount(): Flow<Long>

    suspend fun getResolvedSettings(nowEpochMs: Long = System.currentTimeMillis()): QuotaSettings
    suspend fun getCurrentQuotaState(nowEpochMs: Long = System.currentTimeMillis()): DailyQuotaState
    suspend fun reconcileDailyState(nowEpochMs: Long = System.currentTimeMillis()): QuotaSettings

    suspend fun recordCountedReel(
        sessionId: String,
        surfaceType: ReelSurfaceType,
        observedAtMs: Long,
        initialDwellMs: Long,
    ): Long

    suspend fun updateReelDwell(eventId: Long, totalDwellMs: Long)
    suspend fun closeSession(sessionId: String, endedAtMs: Long)
    suspend fun recordInstagramHeartbeat(epochMs: Long)

    suspend fun markWarning80Shown(logicalDay: LocalDate)
    suspend fun grantEmergencySnooze(
        logicalDay: LocalDate,
        cooldownElapsedMs: Long,
        intentionText: String,
    ): Boolean

    suspend fun requestDailyLimitChange(newLimit: Int, nowEpochMs: Long = System.currentTimeMillis())
    suspend fun updateQuotaMode(mode: QuotaMode, nowEpochMs: Long = System.currentTimeMillis())
    suspend fun updateTaperPace(pace: TaperPace, nowEpochMs: Long = System.currentTimeMillis())
    suspend fun updateGoalFloorLimit(limit: Int, nowEpochMs: Long = System.currentTimeMillis())
    suspend fun restartBaselineCalibration(nowEpochMs: Long = System.currentTimeMillis())
    suspend fun updateResetHour(hour: Int)
    suspend fun updateDwellThresholdMs(dwellMs: Long)
    suspend fun updateShowInReelsPill(show: Boolean)
    suspend fun updateIslandMode(mode: IslandMode)
    suspend fun updateIslandSmartYield(enabled: Boolean)
    suspend fun updateEnforceBlock(enforce: Boolean)
    suspend fun updateDiagnosticLoggingEnabled(enabled: Boolean)
    suspend fun updateThemeMode(mode: ThemeMode)
    suspend fun updatePulseAt50Enabled(enabled: Boolean)
    suspend fun updateBreathingPauseAt80Enabled(enabled: Boolean)
    suspend fun updateTrackingMode(mode: TrackingMode)
    suspend fun updateLiteDailyMinutesLimit(minutes: Int)
    suspend fun updateIslandCalibration(calibration: IslandCalibration)
    suspend fun updateOnboardingCompleted(completed: Boolean)
    suspend fun clearAllHistory()
}
