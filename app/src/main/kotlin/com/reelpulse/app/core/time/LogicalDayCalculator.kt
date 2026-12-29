package com.reelpulse.app.core.time

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Computes logical days anchored at a configurable reset hour (default 4:00 AM) lazily on read
 * or event arrival so no background alarms or periodic jobs are required at midnight/reset.
 */
object LogicalDayCalculator {

    fun logicalDayFor(
        epochMs: Long,
        resetHour: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LocalDate {
        val clampedHour = resetHour.coerceIn(0, 23)
        val zoned = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zoneId)
        return zoned.minusHours(clampedHour.toLong()).toLocalDate()
    }

    fun nextResetInstant(
        nowEpochMs: Long,
        resetHour: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Instant {
        val clampedHour = resetHour.coerceIn(0, 23)
        val logicalDay = logicalDayFor(nowEpochMs, clampedHour, zoneId)
        val nextDay = logicalDay.plusDays(1)
        return ZonedDateTime.of(nextDay, LocalTime.of(clampedHour, 0), zoneId).toInstant()
    }

    fun durationUntilReset(
        nowEpochMs: Long,
        resetHour: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Duration {
        val next = nextResetInstant(nowEpochMs, resetHour, zoneId)
        val now = Instant.ofEpochMilli(nowEpochMs)
        val duration = Duration.between(now, next)
        return if (duration.isNegative) Duration.ZERO else duration
    }

    fun hourOfDay(
        epochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Int = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zoneId).hour

    fun dayOfWeekIso(
        epochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Int = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zoneId).dayOfWeek.value
}
