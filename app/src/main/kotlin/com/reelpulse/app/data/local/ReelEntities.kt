package com.reelpulse.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reel_events",
    indices = [
        Index(value = ["logicalDay"]),
        Index(value = ["sessionId"]),
        Index(value = ["timestampEpochMs"]),
    ],
)
data class ReelEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val logicalDay: String,
    val hourOfDay: Int,
    val dayOfWeekIso: Int,
    val timestampEpochMs: Long,
    val dwellMs: Long,
    val sessionId: String,
    val surfaceType: String,
)

@Entity(
    tableName = "reel_sessions",
    indices = [
        Index(value = ["logicalDay"]),
        Index(value = ["startedAtEpochMs"]),
    ],
)
data class ReelSessionEntity(
    @PrimaryKey
    val sessionId: String,
    val logicalDay: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val reelCount: Int,
)

@Entity(tableName = "daily_quota_snapshots")
data class DailyQuotaSnapshotEntity(
    @PrimaryKey
    val logicalDay: String,
    val effectiveBaseLimit: Int,
    val snoozeUsed: Boolean,
    val warning80Shown: Boolean,
)
