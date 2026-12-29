package com.reelpulse.app.ui.main

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.data.export.AnalyticsExporter
import com.reelpulse.app.data.export.ExportFormat
import com.reelpulse.app.domain.model.AnalyticsOverview
import com.reelpulse.app.domain.model.CalendarDaySummary
import com.reelpulse.app.domain.model.DailyQuotaState
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.DwellDistribution
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.MonthInsights
import com.reelpulse.app.domain.model.MonthSummary
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.domain.model.TodayDashboardSummary
import com.reelpulse.app.domain.model.TrackingMode
import com.reelpulse.app.domain.repository.ReelRepository
import com.reelpulse.app.service.AccessibilityServiceStatus
import com.reelpulse.app.service.BatteryHealthStatus
import com.reelpulse.app.service.LiteUsageSnapshot
import com.reelpulse.app.service.LiveUpdateIslandPublisher
import com.reelpulse.app.service.ServiceDiagnosticsLog
import com.reelpulse.app.service.ServiceHealthMonitor
import com.reelpulse.app.service.UsageStatsInstagramTracker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

data class ReelPulseUiState(
    val isLoading: Boolean = true,
    val settings: QuotaSettings = QuotaSettings(),
    val todaySummary: TodayDashboardSummary = TodayDashboardSummary(
        quotaState = DailyQuotaState(
            logicalDay = LocalDate.now(),
            watchedCount = 0,
            baseLimit = QuotaSettings.DEFAULT_DAILY_LIMIT,
            effectiveLimit = QuotaSettings.DEFAULT_DAILY_LIMIT,
            snoozeUsedToday = false,
            warning80Shown = false,
            enforceBlock = true,
            level = QuotaLevel.UNDER_LIMIT,
        ),
        avgDwellMs = 0L,
        totalDwellMs = 0L,
        sessionCount = 0,
        longestSessionReels = 0,
        underLimitStreakDays = 0,
        recentSessions = emptyList(),
        lastInstagramEventEpochMs = null,
    ),
    val analytics: AnalyticsOverview = AnalyticsOverview(
        dailyTrends30d = emptyList(),
        heatmapCells = emptyList(),
        surfaceBreakdown = emptyMap(),
        dwellDistribution = com.reelpulse.app.domain.model.DwellDistribution(0, 0, 0),
        peakHour = null,
        avgDailyReels7d = 0f,
        avgDailyReels30d = 0f,
    ),
    val totalEventCount: Long = 0L,
    val accessibilityEnabled: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val postNotificationsGranted: Boolean = true,
    val promotedLiveUpdatesAllowed: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val batteryHealth: BatteryHealthStatus = BatteryHealthStatus(
        isIgnoringBatteryOptimizations = true,
        isAggressiveOem = false,
        oemLabel = "Android",
    ),
    val diagnosticTransitionCount: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReelPulseViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val repository: ReelRepository,
    private val exporter: AnalyticsExporter,
    private val diagnosticsLog: ServiceDiagnosticsLog,
) : ViewModel() {

    private val initialToday = LocalDate.now()
    private val _todayDate = MutableStateFlow(initialToday)
    private val _selectedDate = MutableStateFlow(initialToday)
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    val todayDetail: StateFlow<DayDetail> = _todayDate
        .flatMapLatest { date -> repository.observeDayDetail(date) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyDayDetail(initialToday),
        )

    private val _displayedMonth = MutableStateFlow(YearMonth.from(initialToday))
    val displayedMonth: StateFlow<YearMonth> = _displayedMonth.asStateFlow()

    private val _insightsYearMonth = MutableStateFlow(YearMonth.from(initialToday))
    val insightsYearMonth: StateFlow<YearMonth> = _insightsYearMonth.asStateFlow()

    private val _insightsYear = MutableStateFlow(initialToday.year)
    val insightsYear: StateFlow<Int> = _insightsYear.asStateFlow()

    private val monthDaysCache = ConcurrentHashMap<YearMonth, StateFlow<List<CalendarDaySummary>>>()

    val availableYears: StateFlow<List<Int>> = repository.observeAvailableYears()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = listOf(initialToday.year),
        )

    val selectedDayDetail: StateFlow<DayDetail> = _selectedDate
        .flatMapLatest { date -> repository.observeDayDetail(date) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyDayDetail(initialToday),
        )

    val displayedMonthInsights: StateFlow<MonthInsights> = _displayedMonth
        .flatMapLatest { ym -> repository.observeMonthInsights(ym) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyMonthInsights(YearMonth.from(initialToday)),
        )

    val insightsMonthData: StateFlow<MonthInsights> = _insightsYearMonth
        .flatMapLatest { ym -> repository.observeMonthInsights(ym) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyMonthInsights(YearMonth.from(initialToday)),
        )

    val insightsYearData: StateFlow<List<MonthSummary>> = _insightsYear
        .flatMapLatest { year -> repository.observeYearOverview(year) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = (1..12).map { m ->
                MonthSummary(
                    yearMonth = YearMonth.of(initialToday.year, m),
                    totalReels = 0,
                    dailyAvg = 0f,
                    daysUnderLimit = 0,
                    trackedDays = 0,
                    totalDwellMs = 0L,
                )
            },
        )

    val insightsYearDays: StateFlow<List<CalendarDaySummary>> = _insightsYear
        .flatMapLatest { year -> repository.observeYearDailyStatus(year) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    fun observeMonthDays(yearMonth: YearMonth): StateFlow<List<CalendarDaySummary>> =
        monthDaysCache.getOrPut(yearMonth) {
            repository.observeMonthDays(yearMonth).stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = emptyMonthDays(yearMonth),
            )
        }

    fun selectDate(date: LocalDate) {
        _selectedDate.value = date
        val ym = YearMonth.from(date)
        if (_displayedMonth.value != ym) {
            _displayedMonth.value = ym
        }
    }

    fun setDisplayedMonth(yearMonth: YearMonth) {
        _displayedMonth.value = yearMonth
    }

    fun jumpToToday() {
        val today = LogicalDayCalculator.logicalDayFor(
            System.currentTimeMillis(),
            uiState.value.settings.resetHour,
        )
        _selectedDate.value = today
        _displayedMonth.value = YearMonth.from(today)
    }

    fun setInsightsMonth(yearMonth: YearMonth) {
        _insightsYearMonth.value = yearMonth
        _insightsYear.value = yearMonth.year
    }

    fun setInsightsYear(year: Int) {
        _insightsYear.value = year
    }

    private val liveUpdatePublisher = LiveUpdateIslandPublisher(appContext)
    private val accessibilityEnabledFlow = MutableStateFlow(
        AccessibilityServiceStatus.isServiceEnabled(appContext)
    )
    private val usageAccessGrantedFlow = MutableStateFlow(
        UsageStatsInstagramTracker.hasUsageStatsPermission(appContext)
    )
    private val _liteUsageSnapshot = MutableStateFlow(
        LiteUsageSnapshot(hasPermission = usageAccessGrantedFlow.value)
    )
    val liteUsageSnapshot: StateFlow<LiteUsageSnapshot> = _liteUsageSnapshot.asStateFlow()
    private val batteryHealthFlow = MutableStateFlow(
        ServiceHealthMonitor.evaluate(appContext)
    )
    private val notificationStatusFlow = MutableStateFlow(
        Triple(
            liveUpdatePublisher.hasPostNotificationsPermission(),
            liveUpdatePublisher.canPostPromotedNotifications(),
            AccessibilityServiceStatus.isNotificationListenerEnabled(appContext),
        ),
    )

    val uiState: StateFlow<ReelPulseUiState> = combine(
        repository.observeSettings(),
        repository.observeTodaySummary(),
        repository.observeAnalyticsOverview(),
        repository.observeTotalEventCount(),
        combine(
            combine(accessibilityEnabledFlow, notificationStatusFlow) { a11y, notif -> a11y to notif },
            combine(
                combine(batteryHealthFlow, usageAccessGrantedFlow) { battery, usage -> battery to usage },
                diagnosticsLog.recentTransitions,
            ) { batteryAndUsage, transitions -> batteryAndUsage to transitions.size },
        ) { a11yAndNotif, batteryAndLogs -> a11yAndNotif to batteryAndLogs },
    ) { settings, today, analytics, totalEvents, (a11yAndNotif, batteryUsageAndLogs) ->
        val (a11yEnabled, notifStatus) = a11yAndNotif
        val (batteryAndUsage, logCount) = batteryUsageAndLogs
        val (batteryHealth, usageGranted) = batteryAndUsage
        diagnosticsLog.setEnabled(settings.diagnosticLoggingEnabled)
        ReelPulseUiState(
            isLoading = false,
            settings = settings,
            todaySummary = today,
            analytics = analytics,
            totalEventCount = totalEvents,
            accessibilityEnabled = a11yEnabled,
            usageAccessGranted = usageGranted,
            postNotificationsGranted = notifStatus.first,
            promotedLiveUpdatesAllowed = notifStatus.second,
            notificationListenerEnabled = notifStatus.third,
            batteryHealth = batteryHealth,
            diagnosticTransitionCount = logCount,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ReelPulseUiState(
            accessibilityEnabled = accessibilityEnabledFlow.value,
            postNotificationsGranted = notificationStatusFlow.value.first,
            promotedLiveUpdatesAllowed = notificationStatusFlow.value.second,
            notificationListenerEnabled = notificationStatusFlow.value.third,
            batteryHealth = batteryHealthFlow.value,
        ),
    )

    fun onAppResumed() {
        refreshAccessibilityStatus()
        viewModelScope.launch {
            val resolved = repository.reconcileDailyState()
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), resolved.resetHour)
            if (_todayDate.value != today) {
                _todayDate.value = today
            }
            if (resolved.trackingMode == TrackingMode.LITE_USAGE_STATS) {
                refreshLiteUsage(resolved.resetHour)
            }
        }
    }

    fun refreshAccessibilityStatus() {
        accessibilityEnabledFlow.value = AccessibilityServiceStatus.isServiceEnabled(appContext)
        usageAccessGrantedFlow.value = UsageStatsInstagramTracker.hasUsageStatsPermission(appContext)
        batteryHealthFlow.value = ServiceHealthMonitor.evaluate(appContext)
        notificationStatusFlow.value = Triple(
            liveUpdatePublisher.hasPostNotificationsPermission(),
            liveUpdatePublisher.canPostPromotedNotifications(),
            AccessibilityServiceStatus.isNotificationListenerEnabled(appContext),
        )
        if (uiState.value.settings.trackingMode == TrackingMode.LITE_USAGE_STATS) {
            refreshLiteUsage(uiState.value.settings.resetHour)
        }
    }

    private fun refreshLiteUsage(resetHour: Int) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val snapshot = UsageStatsInstagramTracker.queryRecentUsage(
                context = appContext,
                resetHour = resetHour,
                daysBack = 365,
            )
            usageAccessGrantedFlow.value = snapshot.hasPermission
            _liteUsageSnapshot.value = snapshot
        }
    }

    fun requestDailyLimitChange(newLimit: Int) {
        viewModelScope.launch {
            repository.requestDailyLimitChange(newLimit)
        }
    }

    fun updateQuotaMode(mode: QuotaMode) {
        viewModelScope.launch {
            repository.updateQuotaMode(mode)
        }
    }

    fun updateTaperPace(pace: TaperPace) {
        viewModelScope.launch {
            repository.updateTaperPace(pace)
        }
    }

    fun updateGoalFloorLimit(limit: Int) {
        viewModelScope.launch {
            repository.updateGoalFloorLimit(limit)
        }
    }

    fun restartBaselineCalibration() {
        viewModelScope.launch {
            repository.restartBaselineCalibration()
        }
    }

    fun updateResetHour(hour: Int) {
        viewModelScope.launch {
            repository.updateResetHour(hour)
        }
    }

    fun updateDwellThresholdMs(dwellMs: Long) {
        viewModelScope.launch {
            repository.updateDwellThresholdMs(dwellMs)
        }
    }

    fun updateShowInReelsPill(show: Boolean) {
        viewModelScope.launch {
            repository.updateShowInReelsPill(show)
        }
    }

    fun updateIslandMode(mode: IslandMode) {
        viewModelScope.launch {
            repository.updateIslandMode(mode)
        }
    }

    fun updateIslandSmartYield(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateIslandSmartYield(enabled)
        }
    }

    fun updateEnforceBlock(enforce: Boolean) {
        viewModelScope.launch {
            repository.updateEnforceBlock(enforce)
        }
    }

    fun updateDiagnosticLoggingEnabled(enabled: Boolean) {
        diagnosticsLog.setEnabled(enabled)
        viewModelScope.launch {
            repository.updateDiagnosticLoggingEnabled(enabled)
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            repository.updateThemeMode(mode)
        }
    }

    fun updatePulseAt50Enabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updatePulseAt50Enabled(enabled)
        }
    }

    fun updateBreathingPauseAt80Enabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateBreathingPauseAt80Enabled(enabled)
        }
    }

    fun updateTrackingMode(mode: TrackingMode) {
        viewModelScope.launch {
            repository.updateTrackingMode(mode)
            if (mode == TrackingMode.LITE_USAGE_STATS) {
                refreshLiteUsage(uiState.value.settings.resetHour)
            }
        }
    }

    fun updateLiteDailyMinutesLimit(minutes: Int) {
        viewModelScope.launch {
            repository.updateLiteDailyMinutesLimit(minutes)
        }
    }

    fun updateIslandCalibration(calibration: IslandCalibration) {
        viewModelScope.launch {
            repository.updateIslandCalibration(calibration)
        }
    }

    fun exportMonthlyReceipt(insights: MonthInsights, isDarkTheme: Boolean, onReady: (Intent) -> Unit) {
        viewModelScope.launch {
            val intent = exporter.buildMonthlyReceiptShareIntent(
                insights = insights,
                isDarkTheme = isDarkTheme,
            )
            onReady(intent)
        }
    }

    fun exportDiagnostics(onReady: (Intent) -> Unit) {
        viewModelScope.launch {
            val current = uiState.value
            val snapshot = diagnosticsLog.snapshot(
                accessibilityEnabled = current.accessibilityEnabled,
                lastEventEpochMs = current.todaySummary.lastInstagramEventEpochMs,
                trackedEventCountTotal = current.totalEventCount,
                batteryHealth = current.batteryHealth,
            )
            val intent = exporter.buildDiagnosticsShareIntent(snapshot)
            onReady(intent)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.updateOnboardingCompleted(true)
        }
    }

    fun grantEmergencySnooze(
        cooldownElapsedMs: Long,
        intentionText: String,
        onComplete: (Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            val logicalDay = uiState.value.todaySummary.quotaState.logicalDay
            val granted = repository.grantEmergencySnooze(
                logicalDay = logicalDay,
                cooldownElapsedMs = cooldownElapsedMs,
                intentionText = intentionText,
            )
            onComplete(granted)
        }
    }

    fun exportData(format: ExportFormat, onReady: (Intent) -> Unit) {
        viewModelScope.launch {
            val intent = exporter.buildShareIntent(format)
            onReady(intent)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearAllHistory()
        }
    }
}

private fun emptyDayDetail(date: LocalDate): DayDetail = DayDetail(
    date = date,
    reelCount = 0,
    effectiveLimit = QuotaSettings.DEFAULT_DAILY_LIMIT,
    isUncapped = false,
    status = DayStatus.EMPTY,
    level = QuotaLevel.UNDER_LIMIT,
    totalDwellMs = 0L,
    avgDwellMs = 0L,
    streakUpToDay = 0,
    snoozeUsed = false,
    enforceBlock = true,
    isToday = date == LocalDate.now(),
)

private fun emptyMonthInsights(yearMonth: YearMonth): MonthInsights = MonthInsights(
    yearMonth = yearMonth,
    dailyAvg = 0f,
    prevMonthDailyAvg = 0f,
    deltaPctVsPrevMonth = null,
    totalReels = 0,
    totalDwellMs = 0L,
    peakHour = null,
    lateNightSharePct = 0,
    dailyBars = emptyList(),
    hourlyDistribution = List(24) { 0 },
    surfaceBreakdown = emptyMap(),
    dwellDistribution = DwellDistribution(0, 0, 0),
    daysUnderLimit = 0,
    trackedDays = 0,
)

private fun emptyMonthDays(yearMonth: YearMonth): List<CalendarDaySummary> =
    (1..yearMonth.lengthOfMonth()).map { day ->
        val date = yearMonth.atDay(day)
        CalendarDaySummary(
            date = date,
            reelCount = 0,
            totalDwellMs = 0L,
            sessionCount = 0,
            effectiveLimit = QuotaSettings.DEFAULT_DAILY_LIMIT,
            isUncapped = false,
            status = DayStatus.EMPTY,
            isFuture = date.isAfter(LocalDate.now()),
        )
    }
