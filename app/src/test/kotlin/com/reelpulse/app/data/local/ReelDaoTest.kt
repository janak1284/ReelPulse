package com.reelpulse.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReelDaoTest {

    private lateinit var db: ReelPulseDatabase
    private lateinit var dao: ReelDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ReelPulseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.reelDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun recordReelAndSession_createsSnapshotAndIncrementsSession() = runTest {
        val id1 = dao.recordReelAndSession(
            event = ReelEventEntity(
                logicalDay = "2026-12-12",
                hourOfDay = 23,
                dayOfWeekIso = 6,
                timestampEpochMs = 1_000_000L,
                dwellMs = 2_000L,
                sessionId = "sess-1",
                surfaceType = "REELS_TAB",
            ),
            baseLimitForDay = 25,
        )
        assertTrue(id1 > 0L)

        val id2 = dao.recordReelAndSession(
            event = ReelEventEntity(
                logicalDay = "2026-12-12",
                hourOfDay = 23,
                dayOfWeekIso = 6,
                timestampEpochMs = 1_010_000L,
                dwellMs = 18_000L,
                sessionId = "sess-1",
                surfaceType = "DM_SHARED",
            ),
            baseLimitForDay = 25,
        )
        assertTrue(id2 > id1)

        dao.updateEventDwell(id1, 6_000L)

        val todaySummary = dao.observeTodayDwellSummary("2026-12-12").first()
        assertEquals(2, todaySummary.reelCount)
        assertEquals(24_000L, todaySummary.totalDwellMs)

        val sessions = dao.observeSessionsForDay("2026-12-12").first()
        assertEquals(1, sessions.size)
        assertEquals(2, sessions.first().reelCount)

        val buckets = dao.observeDwellBucketsSince("2026-12-01").first()
        assertEquals(0, buckets.quickSkipsUnder4s)
        assertEquals(1, buckets.standard4To15s)
        assertEquals(1, buckets.deepWatchOver15s)

        val heatmap = dao.observeHourlyHeatmapSince("2026-12-01").first()
        assertEquals(1, heatmap.size)
        assertEquals(23, heatmap.first().hourOfDay)
        assertEquals(2, heatmap.first().eventCount)

        // Verify new calendar range & session detail queries
        val sessionDetails = dao.observeSessionDetailsForDay("2026-12-12").first()
        assertEquals(1, sessionDetails.size)
        assertEquals(2, sessionDetails.first().reelCount)
        assertEquals(24_000L, sessionDetails.first().totalDwellMs)

        val sessionCounts = dao.observeSessionCountsInRange("2026-12-01", "2026-12-31").first()
        assertEquals(1, sessionCounts.size)
        assertEquals(1, sessionCounts.first().sessionCount)

        val rollupsInRange = dao.observeDailyRollupsInRange("2026-12-01", "2026-12-31").first()
        assertEquals(1, rollupsInRange.size)
        assertEquals(2, rollupsInRange.first().reelCount)

        val hourlyCounts = dao.observeHourlyCountsInRange("2026-12-01", "2026-12-31").first()
        assertEquals(1, hourlyCounts.size)
        assertEquals(23, hourlyCounts.first().hourOfDay)
        assertEquals(2, hourlyCounts.first().eventCount)

        val years = dao.observeAvailableYears().first()
        assertTrue(years.contains("2026"))

        val yearDaily = dao.observeYearDailyStatus("2026-01-01", "2026-12-31").first()
        assertEquals(1, yearDaily.size)
        assertEquals("2026-12-12", yearDaily.first().logicalDay)
        assertEquals(2, yearDaily.first().reelCount)
        assertEquals(25, yearDaily.first().effectiveBaseLimit)

        dao.clearAllHistory()
        assertEquals(0L, dao.observeTotalEventCount().first())
    }
}
