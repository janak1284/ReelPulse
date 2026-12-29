package com.reelpulse.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ReelEventEntity::class,
        ReelSessionEntity::class,
        DailyQuotaSnapshotEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ReelPulseDatabase : RoomDatabase() {
    abstract fun reelDao(): ReelDao
}
