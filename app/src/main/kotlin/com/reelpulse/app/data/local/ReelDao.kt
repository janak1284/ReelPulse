package com.reelpulse.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class DailyRollupTuple(
    val logicalDay: String,
    val reelCount: Int,
    val totalDwellMs: Long,
)

data class HeatmapTuple(
    val dayOfWeekIso: Int,
    val hourOfDay: Int,
    val eventCount: Int,
)

data class SurfaceCountTuple(
    val surfaceType: String,
    val eventCount: Int,
)

data class DwellBucketsTuple(
    val quickSkipsUnder4s: Int,
    val standard4To15s: Int,
    val deepWatchOver15s: Int,
)

data class TodayDwellTuple(
    val reelCount: Int,
    val totalDwellMs: Long,
)

data class SessionCountTuple(
    val logicalDay: String,
    val sessionCount: Int,
)

data class SessionDetailTuple(
    val sessionId: String,
    val logicalDay: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val reelCount: Int,
    val totalDwellMs: Long,
    val primarySurface: String,
)

data class HourCountTuple(
    val hourOfDay: Int,
    val eventCount: Int,
)

data class YearDayStatusTuple(
    val logicalDay: String,
    val reelCount: Int,
    val totalDwellMs: Long,
    val effectiveBaseLimit: Int?,
    val snoozeUsed: Boolean?,
)

@Dao
interface ReelDao {

    @Query("SELECT COUNT(*) FROM reel_events WHERE logicalDay = :logicalDay")
    fun observeCountForDay(logicalDay: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM reel_events WHERE logicalDay = :logicalDay")
    suspend fun getCountForDay(logicalDay: String): Int

    @Query("SELECT COUNT(*) AS reelCount, COALESCE(SUM(dwellMs), 0) AS totalDwellMs FROM reel_events WHERE logicalDay = :logicalDay")
    fun observeTodayDwellSummary(logicalDay: String): Flow<TodayDwellTuple>

    @Query("SELECT * FROM daily_quota_snapshots WHERE logicalDay = :logicalDay LIMIT 1")
    fun observeDailySnapshot(logicalDay: String): Flow<DailyQuotaSnapshotEntity?>

    @Query("SELECT * FROM daily_quota_snapshots WHERE logicalDay = :logicalDay LIMIT 1")
    suspend fun getDailySnapshot(logicalDay: String): DailyQuotaSnapshotEntity?

    @Query("SELECT * FROM daily_quota_snapshots WHERE logicalDay >= :fromLogicalDay ORDER BY logicalDay ASC")
    fun observeDailySnapshotsSince(fromLogicalDay: String): Flow<List<DailyQuotaSnapshotEntity>>

    @Query("SELECT * FROM daily_quota_snapshots WHERE logicalDay >= :fromLogicalDay ORDER BY logicalDay ASC")
    suspend fun getDailySnapshotsSince(fromLogicalDay: String): List<DailyQuotaSnapshotEntity>

    @Query("SELECT * FROM reel_sessions WHERE logicalDay = :logicalDay ORDER BY startedAtEpochMs DESC")
    fun observeSessionsForDay(logicalDay: String): Flow<List<ReelSessionEntity>>

    @Query(
        """
        SELECT
            s.sessionId AS sessionId,
            s.logicalDay AS logicalDay,
            s.startedAtEpochMs AS startedAtEpochMs,
            s.endedAtEpochMs AS endedAtEpochMs,
            s.reelCount AS reelCount,
            COALESCE((SELECT SUM(e.dwellMs) FROM reel_events e WHERE e.sessionId = s.sessionId), 0) AS totalDwellMs,
            COALESCE((
                SELECT e2.surfaceType FROM reel_events e2
                WHERE e2.sessionId = s.sessionId
                GROUP BY e2.surfaceType
                ORDER BY COUNT(*) DESC
                LIMIT 1
            ), 'UNKNOWN') AS primarySurface
        FROM reel_sessions s
        WHERE s.logicalDay = :logicalDay
        ORDER BY s.startedAtEpochMs DESC
        """
    )
    fun observeSessionDetailsForDay(logicalDay: String): Flow<List<SessionDetailTuple>>

    @Query(
        """
        SELECT logicalDay, COUNT(*) AS reelCount, COALESCE(SUM(dwellMs), 0) AS totalDwellMs
        FROM reel_events
        WHERE logicalDay BETWEEN :startDay AND :endDay
        GROUP BY logicalDay
        ORDER BY logicalDay ASC
        """
    )
    fun observeDailyRollupsInRange(startDay: String, endDay: String): Flow<List<DailyRollupTuple>>

    @Query(
        """
        SELECT logicalDay, COUNT(*) AS reelCount, COALESCE(SUM(dwellMs), 0) AS totalDwellMs
        FROM reel_events
        WHERE logicalDay BETWEEN :startDay AND :endDay
        GROUP BY logicalDay
        ORDER BY logicalDay ASC
        """
    )
    suspend fun getDailyRollupsInRange(startDay: String, endDay: String): List<DailyRollupTuple>

    @Query("SELECT * FROM daily_quota_snapshots WHERE logicalDay BETWEEN :startDay AND :endDay ORDER BY logicalDay ASC")
    fun observeDailySnapshotsInRange(startDay: String, endDay: String): Flow<List<DailyQuotaSnapshotEntity>>

    @Query("SELECT * FROM daily_quota_snapshots WHERE logicalDay BETWEEN :startDay AND :endDay ORDER BY logicalDay ASC")
    suspend fun getDailySnapshotsInRange(startDay: String, endDay: String): List<DailyQuotaSnapshotEntity>

    @Query(
        """
        SELECT logicalDay, COUNT(*) AS sessionCount
        FROM reel_sessions
        WHERE logicalDay BETWEEN :startDay AND :endDay
        GROUP BY logicalDay
        """
    )
    fun observeSessionCountsInRange(startDay: String, endDay: String): Flow<List<SessionCountTuple>>

    @Query(
        """
        SELECT hourOfDay, COUNT(*) AS eventCount
        FROM reel_events
        WHERE logicalDay BETWEEN :startDay AND :endDay
        GROUP BY hourOfDay
        ORDER BY hourOfDay ASC
        """
    )
    fun observeHourlyCountsInRange(startDay: String, endDay: String): Flow<List<HourCountTuple>>

    @Query("SELECT surfaceType, COUNT(*) AS eventCount FROM reel_events WHERE logicalDay BETWEEN :startDay AND :endDay GROUP BY surfaceType")
    fun observeSurfaceBreakdownInRange(startDay: String, endDay: String): Flow<List<SurfaceCountTuple>>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN dwellMs < 4000 THEN 1 ELSE 0 END), 0) AS quickSkipsUnder4s,
            COALESCE(SUM(CASE WHEN dwellMs >= 4000 AND dwellMs <= 15000 THEN 1 ELSE 0 END), 0) AS standard4To15s,
            COALESCE(SUM(CASE WHEN dwellMs > 15000 THEN 1 ELSE 0 END), 0) AS deepWatchOver15s
        FROM reel_events
        WHERE logicalDay BETWEEN :startDay AND :endDay
        """
    )
    fun observeDwellBucketsInRange(startDay: String, endDay: String): Flow<DwellBucketsTuple>

    @Query(
        """
        SELECT
            d.logicalDay AS logicalDay,
            COALESCE(e.reelCount, 0) AS reelCount,
            COALESCE(e.totalDwellMs, 0) AS totalDwellMs,
            s.effectiveBaseLimit AS effectiveBaseLimit,
            s.snoozeUsed AS snoozeUsed
        FROM (
            SELECT logicalDay FROM reel_events WHERE logicalDay BETWEEN :startDay AND :endDay
            UNION
            SELECT logicalDay FROM daily_quota_snapshots WHERE logicalDay BETWEEN :startDay AND :endDay
        ) d
        LEFT JOIN (
            SELECT logicalDay, COUNT(*) AS reelCount, COALESCE(SUM(dwellMs), 0) AS totalDwellMs
            FROM reel_events
            WHERE logicalDay BETWEEN :startDay AND :endDay
            GROUP BY logicalDay
        ) e ON e.logicalDay = d.logicalDay
        LEFT JOIN daily_quota_snapshots s ON s.logicalDay = d.logicalDay
        ORDER BY d.logicalDay ASC
        """
    )
    fun observeYearDailyStatus(startDay: String, endDay: String): Flow<List<YearDayStatusTuple>>

    @Query(
        """
        SELECT DISTINCT SUBSTR(logicalDay, 1, 4) AS yr FROM reel_events
        UNION
        SELECT DISTINCT SUBSTR(logicalDay, 1, 4) AS yr FROM daily_quota_snapshots
        """
    )
    fun observeAvailableYears(): Flow<List<String>>

    @Query("SELECT logicalDay, COUNT(*) AS reelCount, COALESCE(SUM(dwellMs), 0) AS totalDwellMs FROM reel_events WHERE logicalDay >= :fromLogicalDay GROUP BY logicalDay ORDER BY logicalDay ASC")
    fun observeDailyRollupsSince(fromLogicalDay: String): Flow<List<DailyRollupTuple>>

    @Query("SELECT logicalDay, COUNT(*) AS reelCount, COALESCE(SUM(dwellMs), 0) AS totalDwellMs FROM reel_events WHERE logicalDay >= :fromLogicalDay GROUP BY logicalDay ORDER BY logicalDay ASC")
    suspend fun getDailyRollupsSince(fromLogicalDay: String): List<DailyRollupTuple>

    @Query("SELECT dayOfWeekIso, hourOfDay, COUNT(*) AS eventCount FROM reel_events WHERE logicalDay >= :fromLogicalDay GROUP BY dayOfWeekIso, hourOfDay")
    fun observeHourlyHeatmapSince(fromLogicalDay: String): Flow<List<HeatmapTuple>>

    @Query("SELECT surfaceType, COUNT(*) AS eventCount FROM reel_events WHERE logicalDay >= :fromLogicalDay GROUP BY surfaceType")
    fun observeSurfaceBreakdownSince(fromLogicalDay: String): Flow<List<SurfaceCountTuple>>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN dwellMs < 4000 THEN 1 ELSE 0 END), 0) AS quickSkipsUnder4s,
            COALESCE(SUM(CASE WHEN dwellMs >= 4000 AND dwellMs <= 15000 THEN 1 ELSE 0 END), 0) AS standard4To15s,
            COALESCE(SUM(CASE WHEN dwellMs > 15000 THEN 1 ELSE 0 END), 0) AS deepWatchOver15s
        FROM reel_events
        WHERE logicalDay >= :fromLogicalDay
        """
    )
    fun observeDwellBucketsSince(fromLogicalDay: String): Flow<DwellBucketsTuple>

    @Query("SELECT COUNT(*) FROM reel_events")
    fun observeTotalEventCount(): Flow<Long>

    @Query("SELECT * FROM reel_events ORDER BY timestampEpochMs DESC")
    suspend fun getAllEventsForExport(): List<ReelEventEntity>

    @Query("SELECT * FROM reel_sessions ORDER BY startedAtEpochMs DESC")
    suspend fun getAllSessionsForExport(): List<ReelSessionEntity>

    @Insert
    suspend fun insertEvent(event: ReelEventEntity): Long

    @Query("UPDATE reel_events SET dwellMs = :dwellMs WHERE id = :eventId")
    suspend fun updateEventDwell(eventId: Long, dwellMs: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: ReelSessionEntity): Long

    @Query("UPDATE reel_sessions SET endedAtEpochMs = MAX(endedAtEpochMs, :endedAtEpochMs), reelCount = reelCount + 1 WHERE sessionId = :sessionId")
    suspend fun incrementSession(sessionId: String, endedAtEpochMs: Long)

    @Query("UPDATE reel_sessions SET endedAtEpochMs = :endedAtEpochMs WHERE sessionId = :sessionId AND endedAtEpochMs < :endedAtEpochMs")
    suspend fun closeSession(sessionId: String, endedAtEpochMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailySnapshot(snapshot: DailyQuotaSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDailySnapshotIfMissing(snapshot: DailyQuotaSnapshotEntity)

    @Query("UPDATE daily_quota_snapshots SET warning80Shown = 1 WHERE logicalDay = :logicalDay")
    suspend fun markWarning80Shown(logicalDay: String)

    @Query("UPDATE daily_quota_snapshots SET snoozeUsed = 1 WHERE logicalDay = :logicalDay")
    suspend fun markSnoozeUsed(logicalDay: String)

    @Query("UPDATE daily_quota_snapshots SET effectiveBaseLimit = :newLimit WHERE logicalDay = :logicalDay")
    suspend fun updateSnapshotBaseLimit(logicalDay: String, newLimit: Int)

    @Transaction
    suspend fun recordReelAndSession(
        event: ReelEventEntity,
        baseLimitForDay: Int,
    ): Long {
        insertDailySnapshotIfMissing(
            DailyQuotaSnapshotEntity(
                logicalDay = event.logicalDay,
                effectiveBaseLimit = baseLimitForDay,
                snoozeUsed = false,
                warning80Shown = false,
            )
        )
        val insertedSession = insertSession(
            ReelSessionEntity(
                sessionId = event.sessionId,
                logicalDay = event.logicalDay,
                startedAtEpochMs = event.timestampEpochMs,
                endedAtEpochMs = event.timestampEpochMs + event.dwellMs,
                reelCount = 1,
            )
        )
        if (insertedSession == -1L) {
            incrementSession(
                sessionId = event.sessionId,
                endedAtEpochMs = event.timestampEpochMs + event.dwellMs,
            )
        }
        return insertEvent(event)
    }

    @Transaction
    suspend fun clearAllHistory() {
        deleteAllEvents()
        deleteAllSessions()
        deleteAllSnapshots()
    }

    @Query("DELETE FROM reel_events")
    suspend fun deleteAllEvents()

    @Query("DELETE FROM reel_sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM daily_quota_snapshots")
    suspend fun deleteAllSnapshots()
}
