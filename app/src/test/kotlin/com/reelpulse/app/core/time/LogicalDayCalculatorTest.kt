package com.reelpulse.app.core.time

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class LogicalDayCalculatorTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun logicalDay_before4Am_belongsToPreviousDay() {
        val ts = ZonedDateTime.of(2026, 12, 12, 3, 59, 59, 0, zone).toInstant().toEpochMilli()
        val result = LogicalDayCalculator.logicalDayFor(ts, resetHour = 4, zoneId = zone)
        assertEquals(LocalDate.of(2026, 12, 11), result)
    }

    @Test
    fun logicalDay_at4Am_belongsToCurrentDay() {
        val ts = ZonedDateTime.of(2026, 12, 12, 4, 0, 0, 0, zone).toInstant().toEpochMilli()
        val result = LogicalDayCalculator.logicalDayFor(ts, resetHour = 4, zoneId = zone)
        assertEquals(LocalDate.of(2026, 12, 12), result)
    }

    @Test
    fun logicalDay_midnightReset_switchesAtZeroZero() {
        val before = ZonedDateTime.of(2026, 12, 12, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val after = ZonedDateTime.of(2026, 12, 13, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 12, 12), LogicalDayCalculator.logicalDayFor(before, 0, zone))
        assertEquals(LocalDate.of(2026, 12, 13), LogicalDayCalculator.logicalDayFor(after, 0, zone))
    }

    @Test
    fun durationUntilReset_calculatesExactRemainingTime() {
        val ts = ZonedDateTime.of(2026, 12, 12, 3, 30, 0, 0, zone).toInstant().toEpochMilli()
        val remaining = LogicalDayCalculator.durationUntilReset(ts, resetHour = 4, zoneId = zone)
        assertEquals(Duration.ofMinutes(30), remaining)
    }
}
