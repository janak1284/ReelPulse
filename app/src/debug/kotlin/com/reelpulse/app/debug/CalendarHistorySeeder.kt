package com.reelpulse.app.debug

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.data.local.DailyQuotaSnapshotEntity
import com.reelpulse.app.data.local.ReelDao
import com.reelpulse.app.data.local.ReelEventEntity
import com.reelpulse.app.data.local.ReelSessionEntity
import com.reelpulse.app.data.preferences.UserPreferencesStore
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.repository.ReelRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Debug-only seeder inserting realistic 60-day multi-month sample history
 * spanning the current and previous month for visual QA on Waydroid.
 */
@Singleton
class CalendarHistorySeeder @Inject constructor(
    private val dao: ReelDao,
    private val prefsStore: UserPreferencesStore,
) {
    suspend fun seed60Days(
        daysBack: Int = 60,
        dailyLimit: Int = 25,
        seed: Long = 20261229L,
    ): String {
        val rng = Random(seed)
        val currentSettings = prefsStore.settingsFlow.first()
        val resetHour = currentSettings.resetHour
        val zone = ZoneId.systemDefault()
        val today = LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), resetHour, zone)

        dao.clearAllHistory()
        prefsStore.saveSettings(
            currentSettings.copy(
                quotaMode = QuotaMode.FIXED_LIMIT,
                dailyLimit = dailyLimit,
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
                onboardingCompleted = true,
            )
        )

        var totalEvents = 0
        var totalSessions = 0
        val surfacePool = listOf(
            ReelSurfaceType.REELS_TAB,
            ReelSurfaceType.REELS_TAB,
            ReelSurfaceType.REELS_TAB,
            ReelSurfaceType.REELS_TAB,
            ReelSurfaceType.DM_SHARED,
            ReelSurfaceType.DM_SHARED,
            ReelSurfaceType.EXPLORE_OR_FEED,
        )
        val hourPool = listOf(8, 9, 12, 13, 18, 19, 20, 21, 22, 22, 23, 23, 0, 1)

        // Ensure a rich mix of HEALTHY, WARNING, OVER_LIMIT, and quiet days
        for (offset in (daysBack - 1) downTo 0) {
            val date = today.minusDays(offset.toLong())
            val dayKey = date.toString()

            val targetCount = when {
                offset == 0 -> 14 // Today looks healthy & crisp
                offset == 1 -> 22 // Warning
                offset == 2 -> 28 // Over limit
                offset == 3 -> 9  // Healthy
                offset == 4 -> 0  // Quiet rest day
                offset % 9 == 0 -> 0
                offset % 7 == 0 -> rng.nextInt(26, 35) // Over limit spike
                offset % 5 == 0 -> rng.nextInt(20, 25) // Warning day
                else -> rng.nextInt(5, 19)             // Healthy day
            }

            if (targetCount == 0) continue

            val baseLimit = if (offset >= 30) dailyLimit + 5 else dailyLimit
            dao.upsertDailySnapshot(
                DailyQuotaSnapshotEntity(
                    logicalDay = dayKey,
                    effectiveBaseLimit = baseLimit,
                    snoozeUsed = false,
                    warning80Shown = targetCount >= (baseLimit * 0.8),
                )
            )

            var remaining = targetCount
            val sessionCount = when {
                targetCount <= 6 -> 1
                targetCount <= 15 -> rng.nextInt(2, 4)
                else -> rng.nextInt(3, 5)
            }
            val chosenHours = hourPool.shuffled(rng).take(sessionCount).sorted()

            for (sIdx in 0 until sessionCount) {
                val reelsInSession = if (sIdx == sessionCount - 1) {
                    remaining
                } else {
                    val maxTake = (remaining - (sessionCount - 1 - sIdx)).coerceAtLeast(1)
                    val ideal = (remaining / (sessionCount - sIdx)).coerceAtLeast(1)
                    (ideal + rng.nextInt(-1, 2)).coerceIn(1, maxTake)
                }
                remaining -= reelsInSession
                if (reelsInSession <= 0) continue

                val hour = chosenHours[sIdx]
                val eventDate = if (hour < resetHour) date.plusDays(1) else date
                val startMinute = rng.nextInt(5, 50)
                val sessionStartMs = eventDate.atTime(hour, startMinute)
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
                val sessionId = "seed-$dayKey-$sIdx-${UUID.randomUUID().toString().take(6)}"
                val sessionSurface = surfacePool.random(rng)

                var cursorMs = sessionStartMs
                val eventsForSession = mutableListOf<ReelEventEntity>()
                repeat(reelsInSession) {
                    val dwellMs = when (rng.nextInt(10)) {
                        0, 1 -> rng.nextLong(1_500L, 3_800L)      // <4s
                        2, 3, 4, 5, 6 -> rng.nextLong(4_200L, 14_500L) // 4-15s
                        else -> rng.nextLong(16_000L, 38_000L)    // >15s
                    }
                    val surface = if (rng.nextInt(5) == 0) surfacePool.random(rng) else sessionSurface
                    eventsForSession += ReelEventEntity(
                        logicalDay = dayKey,
                        hourOfDay = hour,
                        dayOfWeekIso = date.dayOfWeek.value,
                        timestampEpochMs = cursorMs,
                        dwellMs = dwellMs,
                        sessionId = sessionId,
                        surfaceType = surface.name,
                    )
                    cursorMs += dwellMs + rng.nextLong(400L, 2_200L)
                }

                dao.insertSession(
                    ReelSessionEntity(
                        sessionId = sessionId,
                        logicalDay = dayKey,
                        startedAtEpochMs = sessionStartMs,
                        endedAtEpochMs = cursorMs,
                        reelCount = eventsForSession.size,
                    )
                )
                eventsForSession.forEach { dao.insertEvent(it) }
                totalEvents += eventsForSession.size
                totalSessions++
            }
        }

        prefsStore.recordLastInstagramEvent(System.currentTimeMillis() - 120_000L)
        return "{\"ok\":true,\"days\":$daysBack,\"sessions\":$totalSessions,\"events\":$totalEvents}"
    }

    companion object {
        const val ACTION_SEED_HISTORY = "com.reelpulse.app.DEBUG_SEED_HISTORY"
        const val EXTRA_DAYS = "days"
        const val EXTRA_LIMIT = "limit"
    }
}

@AndroidEntryPoint
class CalendarHistorySeederReceiver : BroadcastReceiver() {

    @Inject
    lateinit var seeder: CalendarHistorySeeder

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CalendarHistorySeeder.ACTION_SEED_HISTORY) return
        val pending = goAsync()
        val days = intent.getIntExtra(CalendarHistorySeeder.EXTRA_DAYS, 60).coerceIn(7, 365)
        val limit = intent.getIntExtra(CalendarHistorySeeder.EXTRA_LIMIT, 25).coerceIn(5, 200)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val json = seeder.seed60Days(daysBack = days, dailyLimit = limit)
                Log.i("CalendarHistorySeeder", "Seeded history: $json")
                pending.resultCode = Activity.RESULT_OK
                pending.resultData = json
            } catch (t: Throwable) {
                Log.e("CalendarHistorySeeder", "Seed failed", t)
                pending.resultCode = Activity.RESULT_CANCELED
                pending.resultData = "{\"ok\":false,\"error\":\"${t.message?.replace("\"", "'")}\"}"
            } finally {
                pending.finish()
            }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SeederHarnessEntryPoint {
    fun calendarHistorySeeder(): CalendarHistorySeeder
    fun reelRepository(): ReelRepository
    fun userPreferencesStore(): UserPreferencesStore
}
