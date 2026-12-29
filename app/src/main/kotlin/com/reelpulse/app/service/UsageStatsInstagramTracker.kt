package com.reelpulse.app.service

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.domain.model.CalendarDaySummary
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.SessionDetailRecord
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

data class UsageEventSample(
    val packageName: String,
    val eventType: Int,
    val timestampEpochMs: Long,
) {
    companion object {
        const val TYPE_FOREGROUND = 1 // UsageEvents.Event.ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
        const val TYPE_BACKGROUND = 2 // UsageEvents.Event.ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
        const val TYPE_STOPPED = 23   // UsageEvents.Event.ACTIVITY_STOPPED
    }
}

data class LiteInstagramSession(
    val sessionId: String,
    val logicalDay: LocalDate,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
) {
    val durationMs: Long get() = (endedAtEpochMs - startedAtEpochMs).coerceAtLeast(0L)
}

data class LiteDayUsage(
    val date: LocalDate,
    val totalDurationMs: Long,
    val sessions: List<LiteInstagramSession>,
) {
    val totalMinutes: Int get() = (totalDurationMs / 60_000L).toInt().coerceAtLeast(0)
}

data class LiteUsageSnapshot(
    val hasPermission: Boolean = false,
    val daysByDate: Map<LocalDate, LiteDayUsage> = emptyMap(),
    val lastSyncedEpochMs: Long = 0L,
) {
    fun usageFor(date: LocalDate): LiteDayUsage? = daysByDate[date]

    fun toDayDetail(date: LocalDate, dailyMinutesLimit: Int, today: LocalDate): DayDetail {
        val day = daysByDate[date]
        val totalMs = day?.totalDurationMs ?: 0L
        val mins = (totalMs / 60_000L).toInt().coerceAtLeast(0)
        val safeLimit = dailyMinutesLimit.coerceAtLeast(5)
        val warningThreshold = ceil(safeLimit * 0.8).toInt()
        val level = when {
            mins >= safeLimit -> QuotaLevel.LIMIT_REACHED
            mins >= warningThreshold -> QuotaLevel.APPROACHING_WARNING
            else -> QuotaLevel.UNDER_LIMIT
        }
        val status = when {
            date.isAfter(today) || mins <= 0 -> DayStatus.EMPTY
            mins >= safeLimit -> DayStatus.OVER_LIMIT
            mins >= warningThreshold -> DayStatus.WARNING
            else -> DayStatus.HEALTHY
        }
        val sessions = day?.sessions.orEmpty().sortedByDescending { it.startedAtEpochMs }.map { s ->
            SessionDetailRecord(
                sessionId = s.sessionId,
                logicalDay = s.logicalDay,
                startedAtEpochMs = s.startedAtEpochMs,
                endedAtEpochMs = s.endedAtEpochMs,
                reelCount = ((s.durationMs / 60_000L).toInt()).coerceAtLeast(1),
                totalDwellMs = s.durationMs,
                primarySurface = ReelSurfaceType.UNKNOWN,
            )
        }
        return DayDetail(
            date = date,
            reelCount = mins,
            effectiveLimit = safeLimit,
            isUncapped = false,
            status = status,
            level = level,
            totalDwellMs = totalMs,
            avgDwellMs = if (sessions.isNotEmpty()) totalMs / sessions.size else 0L,
            streakUpToDay = computeStreak(date, safeLimit),
            snoozeUsed = false,
            enforceBlock = false,
            mode = QuotaMode.FIXED_LIMIT,
            sessions = sessions,
            isToday = date == today,
        )
    }

    fun toCalendarDay(date: LocalDate, dailyMinutesLimit: Int, today: LocalDate): CalendarDaySummary {
        val day = daysByDate[date]
        val totalMs = day?.totalDurationMs ?: 0L
        val mins = (totalMs / 60_000L).toInt().coerceAtLeast(0)
        val safeLimit = dailyMinutesLimit.coerceAtLeast(5)
        val isFuture = date.isAfter(today)
        val warningThreshold = ceil(safeLimit * 0.8).toInt()
        val status = when {
            isFuture || mins <= 0 -> DayStatus.EMPTY
            mins >= safeLimit -> DayStatus.OVER_LIMIT
            mins >= warningThreshold -> DayStatus.WARNING
            else -> DayStatus.HEALTHY
        }
        return CalendarDaySummary(
            date = date,
            reelCount = mins,
            totalDwellMs = totalMs,
            sessionCount = day?.sessions?.size ?: 0,
            effectiveLimit = safeLimit,
            isUncapped = false,
            status = status,
            isFuture = isFuture,
        )
    }

    private fun computeStreak(endDate: LocalDate, limitMinutes: Int): Int {
        var streak = 0
        for (offset in 0 until 60) {
            val date = endDate.minusDays(offset.toLong())
            val usage = daysByDate[date]
            if (usage == null && offset > 0) break
            val mins = ((usage?.totalDurationMs ?: 0L) / 60_000L).toInt()
            if (mins <= limitMinutes) {
                streak++
            } else {
                break
            }
        }
        return streak
    }
}

/**
 * Zero-Accessibility, banking-safe Lite Mode tracker powered by Android's UsageStatsManager.
 * Lazily queries foreground/background Instagram events only on app open / screen resume.
 */
object UsageStatsInstagramTracker {

    const val INSTAGRAM_PACKAGE = "com.instagram.android"
    private const val MIN_SESSION_DURATION_MS = 1_000L
    private const val MERGE_GAP_MS = 5_000L

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openUsageAccessSettings(context: Context): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun queryRecentUsage(
        context: Context,
        resetHour: Int,
        daysBack: Int = 35,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LiteUsageSnapshot {
        if (!hasUsageStatsPermission(context)) {
            return LiteUsageSnapshot(hasPermission = false, daysByDate = emptyMap(), lastSyncedEpochMs = nowMs)
        }
        val usm = context.getSystemService(UsageStatsManager::class.java)
            ?: return LiteUsageSnapshot(hasPermission = false, daysByDate = emptyMap(), lastSyncedEpochMs = nowMs)

        val startMs = nowMs - (daysBack.toLong() * 86_400_000L)
        val events = mutableListOf<UsageEventSample>()
        runCatching {
            val usageEvents = usm.queryEvents(startMs, nowMs)
            val event = UsageEvents.Event()
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                if (event.packageName == INSTAGRAM_PACKAGE &&
                    (event.eventType == UsageEventSample.TYPE_FOREGROUND ||
                        event.eventType == UsageEventSample.TYPE_BACKGROUND ||
                        event.eventType == UsageEventSample.TYPE_STOPPED)
                ) {
                    events += UsageEventSample(
                        packageName = event.packageName,
                        eventType = event.eventType,
                        timestampEpochMs = event.timeStamp,
                    )
                }
            }
        }
        val days = aggregateSessions(
            events = events,
            targetPackage = INSTAGRAM_PACKAGE,
            resetHour = resetHour,
            zoneId = zoneId,
            nowMs = nowMs,
        )
        return LiteUsageSnapshot(
            hasPermission = true,
            daysByDate = days,
            lastSyncedEpochMs = nowMs,
        )
    }

    /**
     * Pure deterministic session aggregator pairing foreground/background UsageEvents
     * into merged Instagram sessions grouped by logical day.
     */
    fun aggregateSessions(
        events: List<UsageEventSample>,
        targetPackage: String = INSTAGRAM_PACKAGE,
        resetHour: Int = 4,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ): Map<LocalDate, LiteDayUsage> {
        if (events.isEmpty()) return emptyMap()
        val sorted = events
            .asSequence()
            .filter { it.packageName == targetPackage }
            .sortedBy { it.timestampEpochMs }
            .toList()
        if (sorted.isEmpty()) return emptyMap()

        val rawRanges = mutableListOf<Pair<Long, Long>>()
        var activeStart: Long? = null

        for (evt in sorted) {
            when (evt.eventType) {
                UsageEventSample.TYPE_FOREGROUND -> {
                    if (activeStart == null) {
                        activeStart = evt.timestampEpochMs
                    }
                }
                UsageEventSample.TYPE_BACKGROUND, UsageEventSample.TYPE_STOPPED -> {
                    val start = activeStart
                    if (start != null && evt.timestampEpochMs >= start) {
                        rawRanges += start to evt.timestampEpochMs
                        activeStart = null
                    }
                }
            }
        }
        // Close an ongoing foreground session only if recent (< 30 min)
        val openStart = activeStart
        if (openStart != null && nowMs >= openStart && (nowMs - openStart) <= 1_800_000L) {
            rawRanges += openStart to nowMs
        }

        // Merge tiny gaps between activity switches inside Instagram
        val merged = mutableListOf<Pair<Long, Long>>()
        for ((start, end) in rawRanges) {
            val prev = merged.lastOrNull()
            if (prev != null && (start - prev.second) <= MERGE_GAP_MS) {
                merged[merged.lastIndex] = prev.first to maxOf(prev.second, end)
            } else {
                merged += start to end
            }
        }

        val sessions = merged
            .filter { (start, end) -> (end - start) >= MIN_SESSION_DURATION_MS }
            .mapIndexed { idx, (start, end) ->
                val day = LogicalDayCalculator.logicalDayFor(start, resetHour, zoneId)
                LiteInstagramSession(
                    sessionId = "lite-$day-$start-$idx",
                    logicalDay = day,
                    startedAtEpochMs = start,
                    endedAtEpochMs = end,
                )
            }

        return sessions
            .groupBy { it.logicalDay }
            .mapValues { (date, list) ->
                LiteDayUsage(
                    date = date,
                    totalDurationMs = list.sumOf { it.durationMs },
                    sessions = list,
                )
            }
    }
}
