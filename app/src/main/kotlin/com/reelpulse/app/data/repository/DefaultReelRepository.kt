package com.reelpulse.app.data.repository

import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.data.local.DailyQuotaSnapshotEntity
import com.reelpulse.app.data.local.ReelDao
import com.reelpulse.app.data.local.ReelEventEntity
import com.reelpulse.app.data.preferences.UserPreferencesStore
import com.reelpulse.app.domain.model.AnalyticsOverview
import com.reelpulse.app.domain.model.CalendarDaySummary
import com.reelpulse.app.domain.model.DailyQuotaState
import com.reelpulse.app.domain.model.DailyTrendPoint
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.DwellDistribution
import com.reelpulse.app.domain.model.HourlyHeatmapCell
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.MonthDayBarPoint
import com.reelpulse.app.domain.model.MonthInsights
import com.reelpulse.app.domain.model.MonthSummary
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSessionRecord
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.SessionDetailRecord
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.domain.model.TodayDashboardSummary
import com.reelpulse.app.domain.model.TrackingMode
import com.reelpulse.app.domain.quota.AdaptiveQuotaEngine
import com.reelpulse.app.domain.quota.AdaptiveResolution
import com.reelpulse.app.domain.quota.DayQuotaOutcome
import com.reelpulse.app.domain.quota.QuotaPolicyEngine
import com.reelpulse.app.domain.repository.ReelRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.roundToInt

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultReelRepository @Inject constructor(
    private val dao: ReelDao,
    private val prefsStore: UserPreferencesStore,
) : ReelRepository {

    private val reconcileMutex = Mutex()

    override fun observeSettings(): Flow<QuotaSettings> =
        prefsStore.settingsFlow.map { settings ->
            val today = LogicalDayCalculator.logicalDayFor(
                epochMs = System.currentTimeMillis(),
                resetHour = settings.resetHour,
                zoneId = ZoneId.systemDefault(),
            )
            QuotaPolicyEngine.resolveEffectiveSettingsForDay(settings, today)
        }

    override fun observeTodaySummary(): Flow<TodayDashboardSummary> =
        prefsStore.settingsFlow.flatMapLatest { rawSettings ->
            val nowMs = System.currentTimeMillis()
            val today = LogicalDayCalculator.logicalDayFor(nowMs, rawSettings.resetHour)
            val todayKey = today.toString()
            val historyStartKey = today.minusDays(29).toString()

            combine(
                dao.observeTodayDwellSummary(todayKey),
                dao.observeDailySnapshot(todayKey),
                dao.observeSessionsForDay(todayKey),
                dao.observeDailyRollupsSince(historyStartKey),
                combine(
                    dao.observeDailySnapshotsSince(historyStartKey),
                    prefsStore.lastInstagramEventMsFlow,
                ) { snapshots, lastEvent -> snapshots to lastEvent },
            ) { todayDwell, snapshot, sessionEntities, rollups30d, snapshotsAndLastEvent ->
                val (snapshots30d, lastEventMs) = snapshotsAndLastEvent
                val rollupByDate = rollups30d.associate { LocalDate.parse(it.logicalDay) to it.reelCount }
                val outcomeByDate = buildDayOutcomes(rollups30d, snapshots30d)
                val resolution = AdaptiveQuotaEngine.resolve(
                    settings = rawSettings,
                    today = today,
                    dailyRollups = rollupByDate,
                    dailyOutcomes = outcomeByDate,
                )
                // Pure read transformation: never mutate DataStore inside a cold combine flow.
                // Explicit lazy state persistence runs via idempotent reconcileDailyState().

                val baseLimit = when {
                    resolution.isUncapped -> Int.MAX_VALUE
                    resolution.mode == QuotaMode.ADAPTIVE_TAPER -> resolution.resolvedDailyLimit
                    else -> snapshot?.effectiveBaseLimit?.takeIf { it > 0 } ?: resolution.resolvedDailyLimit
                }
                val quotaState = QuotaPolicyEngine.evaluateQuotaState(
                    watchedCount = todayDwell.reelCount,
                    baseLimit = baseLimit,
                    snoozeUsedToday = snapshot?.snoozeUsed ?: false,
                    warning80Shown = snapshot?.warning80Shown ?: false,
                    enforceBlock = resolution.updatedSettings.enforceReelsBlock,
                    logicalDay = today,
                    mode = resolution.mode,
                    isUncapped = resolution.isUncapped,
                    baselineDayIndex = resolution.baselineDayIndex,
                    baselineDaysCollected = resolution.baselineDaysCollected,
                    runningBaselineAvg = resolution.runningBaselineAvg,
                    projectedStartLimit = resolution.projectedStartLimit,
                    taperWeekIndex = resolution.taperWeekIndex,
                    goalFloorLimit = resolution.updatedSettings.goalFloorLimit,
                    holdActiveThisWeek = resolution.holdActiveThisWeek,
                )
                val avgDwell = if (todayDwell.reelCount > 0) {
                    todayDwell.totalDwellMs / todayDwell.reelCount
                } else {
                    0L
                }
                val sessions = sessionEntities.map { entity ->
                    ReelSessionRecord(
                        sessionId = entity.sessionId,
                        logicalDay = LocalDate.parse(entity.logicalDay),
                        startedAtEpochMs = entity.startedAtEpochMs,
                        endedAtEpochMs = entity.endedAtEpochMs,
                        reelCount = entity.reelCount,
                    )
                }
                val streak = computeUnderLimitStreak(
                    today = today,
                    defaultLimit = if (resolution.isUncapped) 0 else resolution.resolvedDailyLimit,
                    rollups = rollups30d.associate { it.logicalDay to it.reelCount },
                    snapshots = snapshots30d.associateBy { it.logicalDay },
                )
                TodayDashboardSummary(
                    quotaState = quotaState,
                    avgDwellMs = avgDwell,
                    totalDwellMs = todayDwell.totalDwellMs,
                    sessionCount = sessions.size,
                    longestSessionReels = sessions.maxOfOrNull { it.reelCount } ?: 0,
                    underLimitStreakDays = streak,
                    recentSessions = sessions,
                    lastInstagramEventEpochMs = lastEventMs,
                )
            }
        }

    override fun observeAnalyticsOverview(): Flow<AnalyticsOverview> =
        observeSettings().flatMapLatest { settings ->
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), settings.resetHour)
            val fromDayKey = today.minusDays(29).toString()

            combine(
                dao.observeDailyRollupsSince(fromDayKey),
                dao.observeDailySnapshotsSince(fromDayKey),
                dao.observeHourlyHeatmapSince(fromDayKey),
                dao.observeSurfaceBreakdownSince(fromDayKey),
                dao.observeDwellBucketsSince(fromDayKey),
            ) { rollups, snapshots, heatmap, surfaces, dwellBuckets ->
                val rollupMap = rollups.associateBy { it.logicalDay }
                val snapshotMap = snapshots.associateBy { it.logicalDay }

                val trends30d = (29 downTo 0).map { offset ->
                    val day = today.minusDays(offset.toLong())
                    val key = day.toString()
                    val rollup = rollupMap[key]
                    val snap = snapshotMap[key]
                    val base = snap?.effectiveBaseLimit ?: if (settings.quotaMode == QuotaMode.BASELINE_OBSERVATION) {
                        0
                    } else {
                        settings.dailyLimit
                    }
                    val limit = if (base <= 0) {
                        0
                    } else {
                        base + if (snap?.snoozeUsed == true) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
                    }
                    DailyTrendPoint(
                        logicalDay = day,
                        reelCount = rollup?.reelCount ?: 0,
                        limitAtDay = limit,
                        totalDwellMs = rollup?.totalDwellMs ?: 0L,
                    )
                }

                val heatmapCells = heatmap.map {
                    HourlyHeatmapCell(
                        dayOfWeekIso = it.dayOfWeekIso,
                        hour = it.hourOfDay,
                        count = it.eventCount,
                    )
                }

                val surfaceMap = ReelSurfaceType.entries.associateWith { type ->
                    surfaces.firstOrNull { it.surfaceType == type.name }?.eventCount ?: 0
                }

                val peakHour = heatmap
                    .groupBy { it.hourOfDay }
                    .mapValues { (_, list) -> list.sumOf { it.eventCount } }
                    .maxByOrNull { it.value }
                    ?.takeIf { it.value > 0 }
                    ?.key

                val last7Days = trends30d.takeLast(7)
                val prev7Days = trends30d.dropLast(7).takeLast(7)
                val avg7d = last7Days.map { it.reelCount }.average().toFloat()
                val avg30d = trends30d.map { it.reelCount }.average().toFloat()
                val cur7Total = last7Days.sumOf { it.reelCount }
                val prev7Total = prev7Days.sumOf { it.reelCount }
                val wowDeltaPct = if (prev7Total > 0) {
                    kotlin.math.round(((cur7Total - prev7Total) / prev7Total.toDouble()) * 100.0).toInt()
                } else {
                    null
                }
                val totalHeatCount = heatmapCells.sumOf { it.count }
                val nightHeatCount = heatmapCells
                    .filter { it.hour >= 22 || it.hour <= 3 }
                    .sumOf { it.count }
                val nightSharePct = if (totalHeatCount > 0) {
                    kotlin.math.round((nightHeatCount / totalHeatCount.toDouble()) * 100.0).toInt()
                } else {
                    0
                }

                AnalyticsOverview(
                    dailyTrends30d = trends30d,
                    heatmapCells = heatmapCells,
                    surfaceBreakdown = surfaceMap,
                    dwellDistribution = DwellDistribution(
                        quickSkipsUnder4s = dwellBuckets.quickSkipsUnder4s,
                        standard4To15s = dwellBuckets.standard4To15s,
                        deepWatchOver15s = dwellBuckets.deepWatchOver15s,
                    ),
                    peakHour = peakHour,
                    avgDailyReels7d = avg7d,
                    avgDailyReels30d = avg30d,
                    weekOverWeekDeltaPct = wowDeltaPct,
                    nightBingeSharePct = nightSharePct,
                )
            }
        }

    override fun observeTotalEventCount(): Flow<Long> = dao.observeTotalEventCount()

    override fun observeMonthDays(yearMonth: YearMonth): Flow<List<CalendarDaySummary>> =
        prefsStore.settingsFlow.flatMapLatest { rawSettings ->
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), rawSettings.resetHour)
            val startDay = yearMonth.atDay(1)
            val endDay = yearMonth.atEndOfMonth()
            val startKey = startDay.toString()
            val endKey = endDay.toString()
            val adaptiveHistoryStart = today.minusDays(29).toString()

            combine(
                dao.observeDailyRollupsInRange(startKey, endKey),
                dao.observeDailySnapshotsInRange(startKey, endKey),
                dao.observeSessionCountsInRange(startKey, endKey),
                dao.observeDailyRollupsSince(adaptiveHistoryStart),
                dao.observeDailySnapshotsSince(adaptiveHistoryStart),
            ) { rollups, snapshots, sessionCounts, recentRollups, recentSnapshots ->
                val rollupMap = rollups.associateBy { it.logicalDay }
                val snapshotMap = snapshots.associateBy { it.logicalDay }
                val sessionCountMap = sessionCounts.associate { it.logicalDay to it.sessionCount }
                val resolvedSettings = QuotaPolicyEngine.resolveEffectiveSettingsForDay(rawSettings, today)
                val todayResolution = AdaptiveQuotaEngine.resolve(
                    settings = rawSettings,
                    today = today,
                    dailyRollups = recentRollups.associate { LocalDate.parse(it.logicalDay) to it.reelCount },
                    dailyOutcomes = buildDayOutcomes(recentRollups, recentSnapshots),
                )

                (1..yearMonth.lengthOfMonth()).map { dayOfMonth ->
                    val date = yearMonth.atDay(dayOfMonth)
                    val key = date.toString()
                    val isFuture = date.isAfter(today)
                    val rollup = rollupMap[key]
                    val snap = snapshotMap[key]
                    val count = rollup?.reelCount ?: 0
                    val totalDwell = rollup?.totalDwellMs ?: 0L
                    val sessions = sessionCountMap[key] ?: 0
                    val (effectiveLimit, isUncapped) = resolveDayLimit(
                        date = date,
                        today = today,
                        snapshot = snap,
                        todayResolution = todayResolution,
                        settings = resolvedSettings,
                    )
                    val status = if (isFuture) {
                        DayStatus.EMPTY
                    } else {
                        classifyDayStatus(count, effectiveLimit, isUncapped)
                    }
                    CalendarDaySummary(
                        date = date,
                        reelCount = count,
                        totalDwellMs = totalDwell,
                        sessionCount = sessions,
                        effectiveLimit = effectiveLimit,
                        isUncapped = isUncapped,
                        status = status,
                        isFuture = isFuture,
                    )
                }
            }
        }

    override fun observeDayDetail(date: LocalDate): Flow<DayDetail> =
        prefsStore.settingsFlow.flatMapLatest { rawSettings ->
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), rawSettings.resetHour)
            val dateKey = date.toString()
            val streakStartKey = date.minusDays(59).toString()
            val adaptiveStartKey = today.minusDays(29).toString()
            val rangeStart = minOf(streakStartKey, adaptiveStartKey)
            val rangeEnd = maxOf(dateKey, today.toString())

            combine(
                dao.observeTodayDwellSummary(dateKey),
                dao.observeDailySnapshot(dateKey),
                dao.observeSessionDetailsForDay(dateKey),
                dao.observeDailyRollupsInRange(rangeStart, rangeEnd),
                dao.observeDailySnapshotsInRange(rangeStart, rangeEnd),
            ) { dwell, snapshot, sessionTuples, rangeRollups, rangeSnapshots ->
                val resolvedSettings = QuotaPolicyEngine.resolveEffectiveSettingsForDay(rawSettings, today)
                val todayResolution = AdaptiveQuotaEngine.resolve(
                    settings = rawSettings,
                    today = today,
                    dailyRollups = rangeRollups.associate { LocalDate.parse(it.logicalDay) to it.reelCount },
                    dailyOutcomes = buildDayOutcomes(rangeRollups, rangeSnapshots),
                )
                val isToday = date == today
                val (effectiveLimit, isUncapped) = resolveDayLimit(
                    date = date,
                    today = today,
                    snapshot = snapshot,
                    todayResolution = todayResolution,
                    settings = resolvedSettings,
                )
                val baseLimit = if (isUncapped) {
                    Int.MAX_VALUE
                } else {
                    snapshot?.effectiveBaseLimit?.takeIf { it > 0 }
                        ?: if (isToday) todayResolution.resolvedDailyLimit else resolvedSettings.dailyLimit
                }
                val snoozeUsed = snapshot?.snoozeUsed ?: false
                val quotaState = QuotaPolicyEngine.evaluateQuotaState(
                    watchedCount = dwell.reelCount,
                    baseLimit = baseLimit,
                    snoozeUsedToday = snoozeUsed,
                    warning80Shown = snapshot?.warning80Shown ?: false,
                    enforceBlock = resolvedSettings.enforceReelsBlock,
                    logicalDay = date,
                    mode = if (isToday) todayResolution.mode else if (isUncapped) QuotaMode.BASELINE_OBSERVATION else QuotaMode.FIXED_LIMIT,
                    isUncapped = isUncapped,
                    baselineDayIndex = if (isToday) todayResolution.baselineDayIndex else null,
                )
                val avgDwell = if (dwell.reelCount > 0) dwell.totalDwellMs / dwell.reelCount else 0L
                val status = if (date.isAfter(today)) {
                    DayStatus.EMPTY
                } else {
                    classifyDayStatus(dwell.reelCount, effectiveLimit, isUncapped)
                }
                val sessions = sessionTuples.map { tuple ->
                    val surface = runCatching { ReelSurfaceType.valueOf(tuple.primarySurface) }
                        .getOrDefault(ReelSurfaceType.UNKNOWN)
                    SessionDetailRecord(
                        sessionId = tuple.sessionId,
                        logicalDay = LocalDate.parse(tuple.logicalDay),
                        startedAtEpochMs = tuple.startedAtEpochMs,
                        endedAtEpochMs = tuple.endedAtEpochMs,
                        reelCount = tuple.reelCount,
                        totalDwellMs = tuple.totalDwellMs,
                        primarySurface = surface,
                    )
                }
                val streak = computeUnderLimitStreak(
                    today = date,
                    defaultLimit = if (isUncapped) 0 else effectiveLimit,
                    rollups = rangeRollups.associate { it.logicalDay to it.reelCount },
                    snapshots = rangeSnapshots.associateBy { it.logicalDay },
                )
                DayDetail(
                    date = date,
                    reelCount = dwell.reelCount,
                    effectiveLimit = effectiveLimit,
                    isUncapped = isUncapped,
                    status = status,
                    level = quotaState.level,
                    totalDwellMs = dwell.totalDwellMs,
                    avgDwellMs = avgDwell,
                    streakUpToDay = streak,
                    snoozeUsed = snoozeUsed,
                    enforceBlock = resolvedSettings.enforceReelsBlock,
                    baselineDayIndex = if (isToday) todayResolution.baselineDayIndex else null,
                    mode = quotaState.mode,
                    sessions = sessions,
                    isToday = isToday,
                )
            }
        }

    override fun observeMonthInsights(yearMonth: YearMonth): Flow<MonthInsights> =
        prefsStore.settingsFlow.flatMapLatest { rawSettings ->
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), rawSettings.resetHour)
            val prevMonth = yearMonth.minusMonths(1)
            val startKey = yearMonth.atDay(1).toString()
            val endKey = yearMonth.atEndOfMonth().toString()
            val prevStartKey = prevMonth.atDay(1).toString()
            val prevEndKey = prevMonth.atEndOfMonth().toString()

            combine(
                combine(
                    dao.observeDailyRollupsInRange(startKey, endKey),
                    dao.observeDailySnapshotsInRange(startKey, endKey),
                ) { r, s -> r to s },
                combine(
                    dao.observeDailyRollupsInRange(prevStartKey, prevEndKey),
                    dao.observeDailySnapshotsInRange(prevStartKey, prevEndKey),
                ) { r, s -> r to s },
                dao.observeHourlyCountsInRange(startKey, endKey),
                dao.observeSurfaceBreakdownInRange(startKey, endKey),
                dao.observeDwellBucketsInRange(startKey, endKey),
            ) { curData, prevData, hourlyTuples, surfaces, dwellBuckets ->
                val (rollups, snapshots) = curData
                val (prevRollups, _) = prevData
                val resolvedSettings = QuotaPolicyEngine.resolveEffectiveSettingsForDay(rawSettings, today)
                val rollupMap = rollups.associateBy { it.logicalDay }
                val snapshotMap = snapshots.associateBy { it.logicalDay }

                val currentYm = YearMonth.from(today)
                val elapsedDays = when {
                    yearMonth.isAfter(currentYm) -> 0
                    yearMonth == currentYm -> today.dayOfMonth
                    else -> yearMonth.lengthOfMonth()
                }
                val prevElapsedDays = when {
                    prevMonth.isAfter(currentYm) -> 0
                    prevMonth == currentYm -> today.dayOfMonth
                    else -> prevMonth.lengthOfMonth()
                }

                var totalReels = 0
                var totalDwellMs = 0L
                var trackedDays = 0
                var daysUnderLimit = 0

                val dailyBars = (1..yearMonth.lengthOfMonth()).map { day ->
                    val date = yearMonth.atDay(day)
                    val key = date.toString()
                    val rollup = rollupMap[key]
                    val snap = snapshotMap[key]
                    val count = rollup?.reelCount ?: 0
                    val dwellMs = rollup?.totalDwellMs ?: 0L
                    val isUncapped = if (snap != null) {
                        snap.effectiveBaseLimit <= 0
                    } else {
                        resolvedSettings.quotaMode == QuotaMode.BASELINE_OBSERVATION
                    }
                    val limitAtDay = if (isUncapped) {
                        0
                    } else {
                        val base = snap?.effectiveBaseLimit?.takeIf { it > 0 } ?: resolvedSettings.dailyLimit
                        base + if (snap?.snoozeUsed == true) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
                    }
                    val status = if (date.isAfter(today)) {
                        DayStatus.EMPTY
                    } else {
                        classifyDayStatus(count, limitAtDay, isUncapped)
                    }
                    if (!date.isAfter(today) && (count > 0 || snap != null)) {
                        trackedDays++
                        if (status == DayStatus.HEALTHY || status == DayStatus.WARNING) {
                            daysUnderLimit++
                        }
                    }
                    totalReels += count
                    totalDwellMs += dwellMs
                    MonthDayBarPoint(
                        day = day,
                        date = date,
                        reelCount = count,
                        limitAtDay = limitAtDay,
                        totalDwellMs = dwellMs,
                        status = status,
                    )
                }

                val dailyAvg = if (elapsedDays > 0) totalReels.toFloat() / elapsedDays.toFloat() else 0f
                val prevTotalReels = prevRollups.sumOf { it.reelCount }
                val prevDailyAvg = if (prevElapsedDays > 0) prevTotalReels.toFloat() / prevElapsedDays.toFloat() else 0f
                val deltaPct = if (prevDailyAvg > 0f && elapsedDays > 0) {
                    (((dailyAvg - prevDailyAvg) / prevDailyAvg) * 100f).roundToInt()
                } else {
                    null
                }

                val hourlyDist = MutableList(24) { 0 }
                hourlyTuples.forEach { tuple ->
                    if (tuple.hourOfDay in 0..23) {
                        hourlyDist[tuple.hourOfDay] = tuple.eventCount
                    }
                }
                val peakHour = hourlyDist.indices
                    .maxByOrNull { hourlyDist[it] }
                    ?.takeIf { hourlyDist[it] > 0 }
                val totalHourly = hourlyDist.sum()
                val lateNightCount = hourlyDist.indices
                    .filter { it >= 22 || it <= 3 }
                    .sumOf { hourlyDist[it] }
                val lateNightSharePct = if (totalHourly > 0) {
                    ((lateNightCount.toDouble() / totalHourly.toDouble()) * 100.0).roundToInt()
                } else {
                    0
                }

                val surfaceMap = ReelSurfaceType.entries.associateWith { type ->
                    surfaces.firstOrNull { it.surfaceType == type.name }?.eventCount ?: 0
                }

                MonthInsights(
                    yearMonth = yearMonth,
                    dailyAvg = dailyAvg,
                    prevMonthDailyAvg = prevDailyAvg,
                    deltaPctVsPrevMonth = deltaPct,
                    totalReels = totalReels,
                    totalDwellMs = totalDwellMs,
                    peakHour = peakHour,
                    lateNightSharePct = lateNightSharePct,
                    dailyBars = dailyBars,
                    hourlyDistribution = hourlyDist,
                    surfaceBreakdown = surfaceMap,
                    dwellDistribution = DwellDistribution(
                        quickSkipsUnder4s = dwellBuckets.quickSkipsUnder4s,
                        standard4To15s = dwellBuckets.standard4To15s,
                        deepWatchOver15s = dwellBuckets.deepWatchOver15s,
                    ),
                    daysUnderLimit = daysUnderLimit,
                    trackedDays = trackedDays,
                )
            }
        }

    override fun observeYearOverview(year: Int): Flow<List<MonthSummary>> =
        prefsStore.settingsFlow.flatMapLatest { rawSettings ->
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), rawSettings.resetHour)
            val startKey = LocalDate.of(year, 1, 1).toString()
            val endKey = LocalDate.of(year, 12, 31).toString()

            combine(
                dao.observeDailyRollupsInRange(startKey, endKey),
                dao.observeDailySnapshotsInRange(startKey, endKey),
            ) { rollups, snapshots ->
                val resolvedSettings = QuotaPolicyEngine.resolveEffectiveSettingsForDay(rawSettings, today)
                val rollupMap = rollups.associateBy { it.logicalDay }
                val snapshotMap = snapshots.associateBy { it.logicalDay }
                val currentYm = YearMonth.from(today)

                (1..12).map { month ->
                    val ym = YearMonth.of(year, month)
                    var totalReels = 0
                    var totalDwell = 0L
                    var trackedDays = 0
                    var daysUnderLimit = 0
                    for (day in 1..ym.lengthOfMonth()) {
                        val date = ym.atDay(day)
                        if (date.isAfter(today)) continue
                        val key = date.toString()
                        val rollup = rollupMap[key]
                        val snap = snapshotMap[key]
                        val count = rollup?.reelCount ?: 0
                        totalReels += count
                        totalDwell += rollup?.totalDwellMs ?: 0L
                        if (count > 0 || snap != null) {
                            trackedDays++
                            val isUncapped = if (snap != null) {
                                snap.effectiveBaseLimit <= 0
                            } else {
                                resolvedSettings.quotaMode == QuotaMode.BASELINE_OBSERVATION
                            }
                            val limit = if (isUncapped) {
                                0
                            } else {
                                (snap?.effectiveBaseLimit?.takeIf { it > 0 } ?: resolvedSettings.dailyLimit) +
                                    if (snap?.snoozeUsed == true) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
                            }
                            val status = classifyDayStatus(count, limit, isUncapped)
                            if (status == DayStatus.HEALTHY || status == DayStatus.WARNING) {
                                daysUnderLimit++
                            }
                        }
                    }
                    val elapsed = when {
                        ym.isAfter(currentYm) -> 0
                        ym == currentYm -> today.dayOfMonth
                        else -> ym.lengthOfMonth()
                    }
                    val dailyAvg = if (elapsed > 0) totalReels.toFloat() / elapsed.toFloat() else 0f
                    MonthSummary(
                        yearMonth = ym,
                        totalReels = totalReels,
                        dailyAvg = dailyAvg,
                        daysUnderLimit = daysUnderLimit,
                        trackedDays = trackedDays,
                        totalDwellMs = totalDwell,
                    )
                }
            }
        }

    override fun observeYearDailyStatus(year: Int): Flow<List<CalendarDaySummary>> =
        prefsStore.settingsFlow.flatMapLatest { rawSettings ->
            val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), rawSettings.resetHour)
            val start = LocalDate.of(year, 1, 1)
            val end = LocalDate.of(year, 12, 31)

            dao.observeYearDailyStatus(start.toString(), end.toString()).map { rows ->
                val resolvedSettings = QuotaPolicyEngine.resolveEffectiveSettingsForDay(rawSettings, today)
                val rowMap = rows.associateBy { it.logicalDay }
                val totalDays = start.lengthOfYear()
                (0 until totalDays).map { dayOffset ->
                    val date = start.plusDays(dayOffset.toLong())
                    val isFuture = date.isAfter(today)
                    val row = rowMap[date.toString()]
                    val count = row?.reelCount ?: 0
                    val dwellMs = row?.totalDwellMs ?: 0L
                    val baseLimit = row?.effectiveBaseLimit
                    val isUncapped = if (baseLimit != null) {
                        baseLimit <= 0
                    } else {
                        resolvedSettings.quotaMode == QuotaMode.BASELINE_OBSERVATION
                    }
                    val effectiveLimit = if (isUncapped) {
                        0
                    } else {
                        (baseLimit?.takeIf { it > 0 } ?: resolvedSettings.dailyLimit) +
                            if (row?.snoozeUsed == true) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
                    }
                    val status = if (isFuture) {
                        DayStatus.EMPTY
                    } else {
                        classifyDayStatus(count, effectiveLimit, isUncapped)
                    }
                    CalendarDaySummary(
                        date = date,
                        reelCount = count,
                        totalDwellMs = dwellMs,
                        sessionCount = 0,
                        effectiveLimit = effectiveLimit,
                        isUncapped = isUncapped,
                        status = status,
                        isFuture = isFuture,
                    )
                }
            }
        }

    override fun observeAvailableYears(): Flow<List<Int>> =
        combine(
            prefsStore.settingsFlow,
            dao.observeAvailableYears(),
        ) { settings, dbYears ->
            val currentYear = LogicalDayCalculator.logicalDayFor(
                System.currentTimeMillis(),
                settings.resetHour,
            ).year
            val parsed = dbYears.mapNotNull { it.toIntOrNull() }
            (parsed + currentYear).distinct().sortedDescending()
        }

    private fun resolveDayLimit(
        date: LocalDate,
        today: LocalDate,
        snapshot: DailyQuotaSnapshotEntity?,
        todayResolution: AdaptiveResolution,
        settings: QuotaSettings,
    ): Pair<Int, Boolean> {
        if (snapshot != null) {
            return if (snapshot.effectiveBaseLimit <= 0) {
                0 to true
            } else {
                val limit = snapshot.effectiveBaseLimit +
                    if (snapshot.snoozeUsed) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
                limit to false
            }
        }
        if (date == today) {
            return if (todayResolution.isUncapped) {
                0 to true
            } else {
                todayResolution.resolvedDailyLimit to false
            }
        }
        return if (settings.quotaMode == QuotaMode.BASELINE_OBSERVATION) {
            0 to true
        } else {
            settings.dailyLimit to false
        }
    }

    private fun classifyDayStatus(
        reelCount: Int,
        effectiveLimit: Int,
        isUncapped: Boolean,
    ): DayStatus {
        if (reelCount <= 0) return DayStatus.EMPTY
        if (isUncapped || effectiveLimit <= 0) return DayStatus.BASELINE
        val warningThreshold = ceil(effectiveLimit * 0.8).toInt()
        return when {
            reelCount >= effectiveLimit -> DayStatus.OVER_LIMIT
            reelCount >= warningThreshold -> DayStatus.WARNING
            else -> DayStatus.HEALTHY
        }
    }

    override suspend fun getResolvedSettings(nowEpochMs: Long): QuotaSettings {
        return resolveAdaptive(nowEpochMs).updatedSettings
    }

    override suspend fun reconcileDailyState(nowEpochMs: Long): QuotaSettings {
        return resolveAdaptive(nowEpochMs).updatedSettings
    }

    override suspend fun getCurrentQuotaState(nowEpochMs: Long): DailyQuotaState {
        val resolution = resolveAdaptive(nowEpochMs)
        val settings = resolution.updatedSettings
        val today = LogicalDayCalculator.logicalDayFor(nowEpochMs, settings.resetHour)
        val dayKey = today.toString()
        val count = dao.getCountForDay(dayKey)
        val snapshot = dao.getDailySnapshot(dayKey)
        val baseLimit = when {
            resolution.isUncapped -> Int.MAX_VALUE
            resolution.mode == QuotaMode.ADAPTIVE_TAPER -> resolution.resolvedDailyLimit
            else -> snapshot?.effectiveBaseLimit?.takeIf { it > 0 } ?: resolution.resolvedDailyLimit
        }
        return QuotaPolicyEngine.evaluateQuotaState(
            watchedCount = count,
            baseLimit = baseLimit,
            snoozeUsedToday = snapshot?.snoozeUsed ?: false,
            warning80Shown = snapshot?.warning80Shown ?: false,
            enforceBlock = settings.enforceReelsBlock,
            logicalDay = today,
            mode = resolution.mode,
            isUncapped = resolution.isUncapped,
            baselineDayIndex = resolution.baselineDayIndex,
            baselineDaysCollected = resolution.baselineDaysCollected,
            runningBaselineAvg = resolution.runningBaselineAvg,
            projectedStartLimit = resolution.projectedStartLimit,
            taperWeekIndex = resolution.taperWeekIndex,
            goalFloorLimit = settings.goalFloorLimit,
            holdActiveThisWeek = resolution.holdActiveThisWeek,
        )
    }

    override suspend fun recordCountedReel(
        sessionId: String,
        surfaceType: ReelSurfaceType,
        observedAtMs: Long,
        initialDwellMs: Long,
    ): Long {
        val resolution = resolveAdaptive(observedAtMs)
        val settings = resolution.updatedSettings
        val logicalDay = LogicalDayCalculator.logicalDayFor(observedAtMs, settings.resetHour)
        val dayKey = logicalDay.toString()
        val snapshotLimit = if (resolution.isUncapped) 0 else resolution.resolvedDailyLimit
        val existingSnap = dao.getDailySnapshot(dayKey)
        if (existingSnap != null && existingSnap.effectiveBaseLimit != snapshotLimit &&
            resolution.mode != QuotaMode.FIXED_LIMIT
        ) {
            dao.updateSnapshotBaseLimit(dayKey, snapshotLimit)
        }
        val safeDwellMs = clampDwellMs(initialDwellMs)
        val event = ReelEventEntity(
            logicalDay = dayKey,
            hourOfDay = LogicalDayCalculator.hourOfDay(observedAtMs),
            dayOfWeekIso = LogicalDayCalculator.dayOfWeekIso(observedAtMs),
            timestampEpochMs = observedAtMs.coerceAtLeast(0L),
            dwellMs = safeDwellMs,
            sessionId = sessionId,
            surfaceType = surfaceType.name,
        )
        return dao.recordReelAndSession(event = event, baseLimitForDay = snapshotLimit)
    }

    override suspend fun updateReelDwell(eventId: Long, totalDwellMs: Long) {
        if (eventId > 0L) {
            dao.updateEventDwell(eventId = eventId, dwellMs = clampDwellMs(totalDwellMs))
        }
    }

    override suspend fun closeSession(sessionId: String, endedAtMs: Long) {
        dao.closeSession(sessionId = sessionId, endedAtEpochMs = endedAtMs.coerceAtLeast(0L))
    }

    private fun clampDwellMs(rawMs: Long): Long =
        rawMs.coerceIn(0L, com.reelpulse.app.domain.detector.ReelDetectorStateMachine.MAX_SINGLE_REEL_DWELL_MS)

    override suspend fun recordInstagramHeartbeat(epochMs: Long) {
        prefsStore.recordLastInstagramEvent(epochMs)
    }

    override suspend fun markWarning80Shown(logicalDay: LocalDate) {
        val key = logicalDay.toString()
        if (dao.getDailySnapshot(key) == null) {
            val settings = getResolvedSettings()
            dao.insertDailySnapshotIfMissing(
                DailyQuotaSnapshotEntity(
                    logicalDay = key,
                    effectiveBaseLimit = settings.dailyLimit,
                    snoozeUsed = false,
                    warning80Shown = true,
                )
            )
        } else {
            dao.markWarning80Shown(key)
        }
    }

    override suspend fun grantEmergencySnooze(
        logicalDay: LocalDate,
        cooldownElapsedMs: Long,
        intentionText: String,
    ): Boolean {
        val key = logicalDay.toString()
        val snapshot = dao.getDailySnapshot(key)
        val alreadyUsed = snapshot?.snoozeUsed ?: false
        if (!QuotaPolicyEngine.canGrantEmergencySnooze(alreadyUsed, cooldownElapsedMs, intentionText)) {
            return false
        }
        if (snapshot == null) {
            val settings = getResolvedSettings()
            dao.upsertDailySnapshot(
                DailyQuotaSnapshotEntity(
                    logicalDay = key,
                    effectiveBaseLimit = settings.dailyLimit,
                    snoozeUsed = true,
                    warning80Shown = true,
                )
            )
        } else {
            dao.markSnoozeUsed(key)
        }
        return true
    }

    override suspend fun requestDailyLimitChange(newLimit: Int, nowEpochMs: Long) {
        val current = getResolvedSettings(nowEpochMs)
        val today = LogicalDayCalculator.logicalDayFor(nowEpochMs, current.resetHour)
        val fixedBase = current.copy(quotaMode = QuotaMode.FIXED_LIMIT)
        val updated = QuotaPolicyEngine.applyLimitChange(fixedBase, newLimit, today)
        prefsStore.saveSettings(updated)

        // If reduced immediately, switched out of adaptive/baseline, or snapshot was uncapped (0),
        // reflect the new base limit on today's snapshot too.
        val todayKey = today.toString()
        val existing = dao.getDailySnapshot(todayKey)
        if (existing != null && (updated.dailyLimit < current.dailyLimit || current.quotaMode != QuotaMode.FIXED_LIMIT || existing.effectiveBaseLimit <= 0)) {
            dao.updateSnapshotBaseLimit(todayKey, updated.dailyLimit)
        }
    }

    override suspend fun updateQuotaMode(mode: QuotaMode, nowEpochMs: Long) {
        val current = prefsStore.settingsFlow.first()
        val today = LogicalDayCalculator.logicalDayFor(nowEpochMs, current.resetHour)
        val next = when (mode) {
            QuotaMode.BASELINE_OBSERVATION -> current.copy(
                quotaMode = QuotaMode.BASELINE_OBSERVATION,
                baselineStartLogicalDay = today.toString(),
                baselineAvgReels = null,
                adaptiveStartLogicalDay = null,
                taperHoldWeeks = 0,
                lastEvaluatedWeekIndex = -1,
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            )
            QuotaMode.ADAPTIVE_TAPER -> if (current.baselineStartLogicalDay == null) {
                current.copy(
                    quotaMode = QuotaMode.BASELINE_OBSERVATION,
                    baselineStartLogicalDay = today.toString(),
                    baselineAvgReels = null,
                    adaptiveStartLogicalDay = null,
                    taperHoldWeeks = 0,
                    lastEvaluatedWeekIndex = -1,
                    pendingDailyLimit = null,
                    pendingEffectiveLogicalDay = null,
                )
            } else {
                val nextMode = if (current.baselineAvgReels != null) QuotaMode.ADAPTIVE_TAPER else QuotaMode.BASELINE_OBSERVATION
                current.copy(quotaMode = nextMode)
            }
            QuotaMode.FIXED_LIMIT -> current.copy(quotaMode = QuotaMode.FIXED_LIMIT)
        }
        prefsStore.saveSettings(next)
        resolveAdaptive(nowEpochMs)
    }

    override suspend fun updateTaperPace(pace: TaperPace, nowEpochMs: Long) {
        val current = getResolvedSettings(nowEpochMs)
        prefsStore.saveSettings(current.copy(taperPace = pace))
        resolveAdaptive(nowEpochMs)
    }

    override suspend fun updateGoalFloorLimit(limit: Int, nowEpochMs: Long) {
        val current = getResolvedSettings(nowEpochMs)
        val clamped = limit.coerceIn(QuotaSettings.MIN_GOAL_FLOOR_LIMIT, QuotaSettings.MAX_GOAL_FLOOR_LIMIT)
        prefsStore.saveSettings(current.copy(goalFloorLimit = clamped))
        resolveAdaptive(nowEpochMs)
    }

    override suspend fun restartBaselineCalibration(nowEpochMs: Long) {
        val current = prefsStore.settingsFlow.first()
        val today = LogicalDayCalculator.logicalDayFor(nowEpochMs, current.resetHour)
        prefsStore.saveSettings(
            current.copy(
                quotaMode = QuotaMode.BASELINE_OBSERVATION,
                baselineStartLogicalDay = today.toString(),
                baselineAvgReels = null,
                adaptiveStartLogicalDay = null,
                taperHoldWeeks = 0,
                lastEvaluatedWeekIndex = -1,
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            ),
        )
        val todayKey = today.toString()
        if (dao.getDailySnapshot(todayKey) != null) {
            dao.updateSnapshotBaseLimit(todayKey, 0)
        }
    }

    override suspend fun updateResetHour(hour: Int) {
        val current = getResolvedSettings()
        val clampedHour = hour.coerceIn(0, 23)
        val nowMs = System.currentTimeMillis()
        val currentDay = LogicalDayCalculator.logicalDayFor(nowMs, current.resetHour)
        val nextDay = LogicalDayCalculator.logicalDayFor(nowMs, clampedHour)
        // Guard against mid-binge resetHour loophole: carry today's enforcement snapshot forward
        // if changing resetHour immediately advances the logical day.
        if (nextDay.isAfter(currentDay)) {
            val currentSnap = dao.getDailySnapshot(currentDay.toString())
            if (currentSnap != null) {
                dao.insertDailySnapshotIfMissing(
                    currentSnap.copy(logicalDay = nextDay.toString()),
                )
            }
        }
        prefsStore.saveSettings(current.copy(resetHour = clampedHour))
    }

    override suspend fun updateDwellThresholdMs(dwellMs: Long) {
        val current = getResolvedSettings()
        prefsStore.saveSettings(current.copy(dwellThresholdMs = dwellMs.coerceIn(500L, 5000L)))
    }

    override suspend fun updateShowInReelsPill(show: Boolean) {
        updateIslandMode(if (show) IslandMode.AUTO else IslandMode.OFF)
    }

    override suspend fun updateIslandMode(mode: IslandMode) {
        val current = getResolvedSettings()
        prefsStore.saveSettings(
            current.copy(
                islandMode = mode,
                showInReelsPill = mode != IslandMode.OFF,
            )
        )
    }

    override suspend fun updateIslandSmartYield(enabled: Boolean) {
        val current = getResolvedSettings()
        prefsStore.saveSettings(current.copy(islandSmartYieldEnabled = enabled))
    }

    override suspend fun updateEnforceBlock(enforce: Boolean) {
        val current = getResolvedSettings()
        prefsStore.saveSettings(current.copy(enforceReelsBlock = enforce))
    }

    override suspend fun updateDiagnosticLoggingEnabled(enabled: Boolean) {
        val current = prefsStore.settingsFlow.first()
        prefsStore.saveSettings(current.copy(diagnosticLoggingEnabled = enabled))
    }

    override suspend fun updateThemeMode(mode: ThemeMode) {
        val current = prefsStore.settingsFlow.first()
        prefsStore.saveSettings(current.copy(themeMode = mode))
    }

    override suspend fun updatePulseAt50Enabled(enabled: Boolean) {
        val current = prefsStore.settingsFlow.first()
        prefsStore.saveSettings(current.copy(pulseAt50Enabled = enabled))
    }

    override suspend fun updateBreathingPauseAt80Enabled(enabled: Boolean) {
        val current = prefsStore.settingsFlow.first()
        prefsStore.saveSettings(current.copy(breathingPauseAt80Enabled = enabled))
    }

    override suspend fun updateTrackingMode(mode: TrackingMode) {
        val current = prefsStore.settingsFlow.first()
        prefsStore.saveSettings(current.copy(trackingMode = mode))
    }

    override suspend fun updateLiteDailyMinutesLimit(minutes: Int) {
        val current = prefsStore.settingsFlow.first()
        val clamped = minutes.coerceIn(QuotaSettings.MIN_LITE_MINUTES_LIMIT, QuotaSettings.MAX_LITE_MINUTES_LIMIT)
        prefsStore.saveSettings(current.copy(liteDailyMinutesLimit = clamped))
    }

    override suspend fun updateIslandCalibration(calibration: IslandCalibration) {
        val current = prefsStore.settingsFlow.first()
        prefsStore.saveSettings(
            current.copy(
                islandOffsetXdp = calibration.offsetXdp.coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
                islandOffsetYdp = calibration.offsetYdp.coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
                islandWidthOffsetDp = calibration.widthOffsetDp.coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
                islandAnchor = calibration.anchor,
            )
        )
    }

    override suspend fun updateOnboardingCompleted(completed: Boolean) {
        prefsStore.updateOnboardingCompleted(completed)
    }

    override suspend fun clearAllHistory() {
        dao.clearAllHistory()
    }

    private fun computeUnderLimitStreak(
        today: LocalDate,
        defaultLimit: Int,
        rollups: Map<String, Int>,
        snapshots: Map<String, DailyQuotaSnapshotEntity>,
    ): Int {
        if (rollups.isEmpty() && snapshots.isEmpty()) return 0
        var streak = 0
        // Count consecutive tracked or recent days starting from today (if within limit) or yesterday
        val todayKey = today.toString()
        val todaySnap = snapshots[todayKey]
        val todayBaseLimit = todaySnap?.effectiveBaseLimit ?: defaultLimit
        if (todayBaseLimit <= 0) return 0
        val todayLimit = todayBaseLimit +
            if (todaySnap?.snoozeUsed == true) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
        val todayCount = rollups[todayKey] ?: 0
        val startOffset = if (todayCount <= todayLimit && (rollups.containsKey(todayKey) || snapshots.containsKey(todayKey))) 0 else 1

        for (offset in startOffset until 30) {
            val key = today.minusDays(offset.toLong()).toString()
            val hasActivity = rollups.containsKey(key) || snapshots.containsKey(key)
            if (!hasActivity && offset > 0) break
            val snap = snapshots[key]
            val baseLimit = snap?.effectiveBaseLimit ?: defaultLimit
            if (baseLimit <= 0) break
            val limit = baseLimit +
                if (snap?.snoozeUsed == true) QuotaSettings.EMERGENCY_SNOOZE_BONUS else 0
            val count = rollups[key] ?: 0
            if (count <= limit) {
                streak++
            } else {
                break
            }
        }
        return streak
    }

    private suspend fun resolveAdaptive(nowEpochMs: Long): AdaptiveResolution = reconcileMutex.withLock {
        val raw = prefsStore.settingsFlow.first()
        val today = LogicalDayCalculator.logicalDayFor(nowEpochMs, raw.resetHour)
        val fromKey = raw.baselineStartLogicalDay?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }?.let { start ->
            val windowStart = today.minusDays(29)
            if (start.isBefore(windowStart)) start else windowStart
        } ?: today.minusDays(29)

        val rollups = dao.getDailyRollupsSince(fromKey.toString())
        val snapshots = dao.getDailySnapshotsSince(fromKey.toString())
        val rollupByDate = rollups.associate { LocalDate.parse(it.logicalDay) to it.reelCount }
        val outcomeByDate = buildDayOutcomes(rollups, snapshots)

        val resolution = AdaptiveQuotaEngine.resolve(
            settings = raw,
            today = today,
            dailyRollups = rollupByDate,
            dailyOutcomes = outcomeByDate,
        )
        if (resolution.settingsChanged && resolution.updatedSettings != raw) {
            prefsStore.saveSettings(resolution.updatedSettings)
        }
        resolution
    }

    private fun buildDayOutcomes(
        rollups: List<com.reelpulse.app.data.local.DailyRollupTuple>,
        snapshots: List<DailyQuotaSnapshotEntity>,
    ): Map<LocalDate, DayQuotaOutcome> {
        val countsByDay = rollups.associate { it.logicalDay to it.reelCount }
        return snapshots.mapNotNull { snap ->
            runCatching { LocalDate.parse(snap.logicalDay) }.getOrNull()?.let { date ->
                date to DayQuotaOutcome(
                    logicalDay = date,
                    baseLimit = snap.effectiveBaseLimit,
                    watchedCount = countsByDay[snap.logicalDay] ?: 0,
                    snoozeUsed = snap.snoozeUsed,
                )
            }
        }.toMap()
    }
}
