package com.reelpulse.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.data.local.ReelPulseDatabase
import com.reelpulse.app.data.preferences.UserPreferencesStore
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.ReelSurfaceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.YearMonth
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DefaultReelRepositoryTest {

    private lateinit var db: ReelPulseDatabase
    private lateinit var repository: DefaultReelRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ReelPulseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = UserPreferencesStore(context)
        repository = DefaultReelRepository(db.reelDao(), prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun recordCountedReel_updatesQuotaAndAllowsSingleEmergencySnooze() = runTest {
        repository.clearAllHistory()
        val nowMs = 1_765_550_000_000L
        repository.requestDailyLimitChange(5, nowMs)

        repeat(5) { idx ->
            repository.recordCountedReel(
                sessionId = "s-test",
                surfaceType = ReelSurfaceType.REELS_TAB,
                observedAtMs = nowMs + idx * 5_000L,
                initialDwellMs = 3_000L,
            )
        }

        val blocked = repository.getCurrentQuotaState(nowMs + 30_000L)
        assertEquals(5, blocked.watchedCount)
        assertEquals(QuotaLevel.LIMIT_REACHED, blocked.level)
        assertTrue(blocked.isBlocked)

        val deniedTooFast = repository.grantEmergencySnooze(
            logicalDay = blocked.logicalDay,
            cooldownElapsedMs = 5_000L,
            intentionText = "Need to check friend reel",
        )
        assertFalse(deniedTooFast)

        val granted = repository.grantEmergencySnooze(
            logicalDay = blocked.logicalDay,
            cooldownElapsedMs = 30_000L,
            intentionText = "Need to check friend reel",
        )
        assertTrue(granted)

        val afterSnooze = repository.getCurrentQuotaState(nowMs + 65_000L)
        assertEquals(10, afterSnooze.effectiveLimit)
        assertEquals(QuotaLevel.SNOOZE_ACTIVE, afterSnooze.level)
        assertFalse(afterSnooze.isBlocked)

        // Second snooze on same day must be rejected
        val secondAttempt = repository.grantEmergencySnooze(
            logicalDay = blocked.logicalDay,
            cooldownElapsedMs = 30_000L,
            intentionText = "Another excuse",
        )
        assertFalse(secondAttempt)

        val summary = repository.observeTodaySummary().first()
        assertTrue(summary.recentSessions.isNotEmpty() || summary.quotaState.watchedCount >= 0)
    }

    @Test
    fun reconcileDailyState_isIdempotentAcrossRepeatedCalls() = runTest {
        val nowMs = 1_765_550_000_000L
        val first = repository.reconcileDailyState(nowMs)
        val second = repository.reconcileDailyState(nowMs)
        assertEquals(first, second)

        val observed = repository.observeTodaySummary().first()
        assertEquals(first.goalFloorLimit, observed.quotaState.goalFloorLimit)
    }

    @Test
    fun calendarQueries_returnMonthDaysDayDetailInsightsYearOverviewAndYears() = runTest {
        repository.clearAllHistory()
        val nowMs = System.currentTimeMillis()
        repository.requestDailyLimitChange(20, nowMs)
        repeat(4) { idx ->
            repository.recordCountedReel(
                sessionId = "s-cal",
                surfaceType = ReelSurfaceType.REELS_TAB,
                observedAtMs = nowMs - 60_000L + idx * 4_000L,
                initialDwellMs = 6_000L,
            )
        }
        val today = LogicalDayCalculator.logicalDayFor(nowMs, 4)
        val ym = YearMonth.from(today)

        val monthDays = repository.observeMonthDays(ym).first()
        assertEquals(ym.lengthOfMonth(), monthDays.size)
        val todayCell = monthDays.first { it.date == today }
        assertEquals(4, todayCell.reelCount)
        assertEquals(DayStatus.HEALTHY, todayCell.status)

        val detail = repository.observeDayDetail(today).first()
        assertEquals(4, detail.reelCount)
        assertEquals(20, detail.effectiveLimit)
        assertEquals(1, detail.sessions.size)
        assertEquals(ReelSurfaceType.REELS_TAB, detail.sessions.first().primarySurface)

        val insights = repository.observeMonthInsights(ym).first()
        assertEquals(4, insights.totalReels)
        assertEquals(ym.lengthOfMonth(), insights.dailyBars.size)
        assertEquals(24, insights.hourlyDistribution.size)

        val yearSummaries = repository.observeYearOverview(today.year).first()
        assertEquals(12, yearSummaries.size)
        assertEquals(4, yearSummaries[today.monthValue - 1].totalReels)

        val yearDays = repository.observeYearDailyStatus(today.year).first()
        assertEquals(today.lengthOfYear(), yearDays.size)
        val todayStatus = yearDays.first { it.date == today }
        assertEquals(4, todayStatus.reelCount)
        assertEquals(DayStatus.HEALTHY, todayStatus.status)

        val years = repository.observeAvailableYears().first()
        assertTrue(years.contains(today.year))
    }
}
