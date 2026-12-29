package com.reelpulse.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.reelpulse.app.domain.model.IslandAnchor
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.domain.model.TrackingMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.reelPulseDataStore: DataStore<Preferences> by preferencesDataStore(name = "reelpulse_prefs")

@Singleton
class UserPreferencesStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private object Keys {
        val DAILY_LIMIT = intPreferencesKey("daily_limit")
        val PENDING_DAILY_LIMIT = intPreferencesKey("pending_daily_limit")
        val PENDING_EFFECTIVE_DAY = stringPreferencesKey("pending_effective_day")
        val RESET_HOUR = intPreferencesKey("reset_hour")
        val DWELL_THRESHOLD_MS = longPreferencesKey("dwell_threshold_ms")
        val SHOW_IN_REELS_PILL = booleanPreferencesKey("show_in_reels_pill")
        val ISLAND_MODE = stringPreferencesKey("island_mode")
        val ENFORCE_REELS_BLOCK = booleanPreferencesKey("enforce_reels_block")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val LAST_INSTAGRAM_EVENT_MS = longPreferencesKey("last_instagram_event_ms")
        val QUOTA_MODE = stringPreferencesKey("quota_mode")
        val BASELINE_START_DAY = stringPreferencesKey("baseline_start_day")
        val BASELINE_AVG_REELS = intPreferencesKey("baseline_avg_reels")
        val TAPER_PACE = stringPreferencesKey("taper_pace")
        val GOAL_FLOOR_LIMIT = intPreferencesKey("goal_floor_limit")
        val ADAPTIVE_START_DAY = stringPreferencesKey("adaptive_start_day")
        val TAPER_HOLD_WEEKS = intPreferencesKey("taper_hold_weeks")
        val LAST_EVALUATED_WEEK_INDEX = intPreferencesKey("last_evaluated_week_index")
        val ISLAND_SMART_YIELD = booleanPreferencesKey("island_smart_yield")
        val DIAGNOSTIC_LOGGING_ENABLED = booleanPreferencesKey("diagnostic_logging_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PULSE_AT_50_ENABLED = booleanPreferencesKey("pulse_at_50_enabled")
        val BREATHING_PAUSE_AT_80_ENABLED = booleanPreferencesKey("breathing_pause_at_80_enabled")
        val TRACKING_MODE = stringPreferencesKey("tracking_mode")
        val LITE_DAILY_MINUTES_LIMIT = intPreferencesKey("lite_daily_minutes_limit")
        val ISLAND_OFFSET_X_DP = intPreferencesKey("island_offset_x_dp")
        val ISLAND_OFFSET_Y_DP = intPreferencesKey("island_offset_y_dp")
        val ISLAND_WIDTH_OFFSET_DP = intPreferencesKey("island_width_offset_dp")
        val ISLAND_ANCHOR = stringPreferencesKey("island_anchor")
    }

    val settingsFlow: Flow<QuotaSettings> = context.reelPulseDataStore.data.map { prefs ->
        val legacyPill = prefs[Keys.SHOW_IN_REELS_PILL] ?: true
        val mode = prefs[Keys.ISLAND_MODE]?.let { raw ->
            runCatching { IslandMode.valueOf(raw) }.getOrNull()
        } ?: if (legacyPill) IslandMode.AUTO else IslandMode.OFF
        val quotaMode = prefs[Keys.QUOTA_MODE]?.let { raw ->
            runCatching { QuotaMode.valueOf(raw) }.getOrNull()
        } ?: QuotaMode.BASELINE_OBSERVATION
        val taperPace = prefs[Keys.TAPER_PACE]?.let { raw ->
            runCatching { TaperPace.valueOf(raw) }.getOrNull()
        } ?: TaperPace.BALANCED
        val themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
            runCatching { ThemeMode.valueOf(raw) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        val trackingMode = prefs[Keys.TRACKING_MODE]?.let { raw ->
            runCatching { TrackingMode.valueOf(raw) }.getOrNull()
        } ?: TrackingMode.PRECISION_ACCESSIBILITY
        val islandAnchor = prefs[Keys.ISLAND_ANCHOR]?.let { raw ->
            runCatching { IslandAnchor.valueOf(raw) }.getOrNull()
        } ?: IslandAnchor.AUTO_CUTOUT

        QuotaSettings(
            dailyLimit = prefs[Keys.DAILY_LIMIT] ?: QuotaSettings.DEFAULT_DAILY_LIMIT,
            pendingDailyLimit = prefs[Keys.PENDING_DAILY_LIMIT],
            pendingEffectiveLogicalDay = prefs[Keys.PENDING_EFFECTIVE_DAY],
            resetHour = prefs[Keys.RESET_HOUR] ?: QuotaSettings.DEFAULT_RESET_HOUR,
            dwellThresholdMs = prefs[Keys.DWELL_THRESHOLD_MS] ?: QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS,
            showInReelsPill = mode != IslandMode.OFF,
            islandMode = mode,
            enforceReelsBlock = prefs[Keys.ENFORCE_REELS_BLOCK] ?: true,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            quotaMode = quotaMode,
            baselineStartLogicalDay = prefs[Keys.BASELINE_START_DAY],
            baselineAvgReels = prefs[Keys.BASELINE_AVG_REELS],
            taperPace = taperPace,
            goalFloorLimit = (prefs[Keys.GOAL_FLOOR_LIMIT] ?: QuotaSettings.DEFAULT_GOAL_FLOOR_LIMIT)
                .coerceIn(QuotaSettings.MIN_GOAL_FLOOR_LIMIT, QuotaSettings.MAX_GOAL_FLOOR_LIMIT),
            adaptiveStartLogicalDay = prefs[Keys.ADAPTIVE_START_DAY],
            taperHoldWeeks = (prefs[Keys.TAPER_HOLD_WEEKS] ?: 0).coerceAtLeast(0),
            lastEvaluatedWeekIndex = prefs[Keys.LAST_EVALUATED_WEEK_INDEX] ?: -1,
            islandSmartYieldEnabled = prefs[Keys.ISLAND_SMART_YIELD] ?: true,
            diagnosticLoggingEnabled = prefs[Keys.DIAGNOSTIC_LOGGING_ENABLED] ?: false,
            themeMode = themeMode,
            pulseAt50Enabled = prefs[Keys.PULSE_AT_50_ENABLED] ?: true,
            breathingPauseAt80Enabled = prefs[Keys.BREATHING_PAUSE_AT_80_ENABLED] ?: false,
            trackingMode = trackingMode,
            liteDailyMinutesLimit = (prefs[Keys.LITE_DAILY_MINUTES_LIMIT] ?: QuotaSettings.DEFAULT_LITE_MINUTES_LIMIT)
                .coerceIn(QuotaSettings.MIN_LITE_MINUTES_LIMIT, QuotaSettings.MAX_LITE_MINUTES_LIMIT),
            islandOffsetXdp = (prefs[Keys.ISLAND_OFFSET_X_DP] ?: 0)
                .coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
            islandOffsetYdp = (prefs[Keys.ISLAND_OFFSET_Y_DP] ?: 0)
                .coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
            islandWidthOffsetDp = (prefs[Keys.ISLAND_WIDTH_OFFSET_DP] ?: 0)
                .coerceIn(IslandCalibration.MIN_OFFSET_DP, IslandCalibration.MAX_OFFSET_DP),
            islandAnchor = islandAnchor,
        )
    }

    val lastInstagramEventMsFlow: Flow<Long?> = context.reelPulseDataStore.data.map { prefs ->
        prefs[Keys.LAST_INSTAGRAM_EVENT_MS]
    }

    suspend fun saveSettings(settings: QuotaSettings) {
        context.reelPulseDataStore.edit { prefs ->
            prefs[Keys.DAILY_LIMIT] = settings.dailyLimit
            if (settings.pendingDailyLimit != null) {
                prefs[Keys.PENDING_DAILY_LIMIT] = settings.pendingDailyLimit
            } else {
                prefs.remove(Keys.PENDING_DAILY_LIMIT)
            }
            if (settings.pendingEffectiveLogicalDay != null) {
                prefs[Keys.PENDING_EFFECTIVE_DAY] = settings.pendingEffectiveLogicalDay
            } else {
                prefs.remove(Keys.PENDING_EFFECTIVE_DAY)
            }
            prefs[Keys.RESET_HOUR] = settings.resetHour
            prefs[Keys.DWELL_THRESHOLD_MS] = settings.dwellThresholdMs
            prefs[Keys.SHOW_IN_REELS_PILL] = settings.islandMode != IslandMode.OFF
            prefs[Keys.ISLAND_MODE] = settings.islandMode.name
            prefs[Keys.ENFORCE_REELS_BLOCK] = settings.enforceReelsBlock
            prefs[Keys.ONBOARDING_COMPLETED] = settings.onboardingCompleted
            prefs[Keys.QUOTA_MODE] = settings.quotaMode.name
            if (settings.baselineStartLogicalDay != null) {
                prefs[Keys.BASELINE_START_DAY] = settings.baselineStartLogicalDay
            } else {
                prefs.remove(Keys.BASELINE_START_DAY)
            }
            if (settings.baselineAvgReels != null) {
                prefs[Keys.BASELINE_AVG_REELS] = settings.baselineAvgReels
            } else {
                prefs.remove(Keys.BASELINE_AVG_REELS)
            }
            prefs[Keys.TAPER_PACE] = settings.taperPace.name
            prefs[Keys.GOAL_FLOOR_LIMIT] = settings.goalFloorLimit
            if (settings.adaptiveStartLogicalDay != null) {
                prefs[Keys.ADAPTIVE_START_DAY] = settings.adaptiveStartLogicalDay
            } else {
                prefs.remove(Keys.ADAPTIVE_START_DAY)
            }
            prefs[Keys.TAPER_HOLD_WEEKS] = settings.taperHoldWeeks
            prefs[Keys.LAST_EVALUATED_WEEK_INDEX] = settings.lastEvaluatedWeekIndex
            prefs[Keys.ISLAND_SMART_YIELD] = settings.islandSmartYieldEnabled
            prefs[Keys.DIAGNOSTIC_LOGGING_ENABLED] = settings.diagnosticLoggingEnabled
            prefs[Keys.THEME_MODE] = settings.themeMode.name
            prefs[Keys.PULSE_AT_50_ENABLED] = settings.pulseAt50Enabled
            prefs[Keys.BREATHING_PAUSE_AT_80_ENABLED] = settings.breathingPauseAt80Enabled
            prefs[Keys.TRACKING_MODE] = settings.trackingMode.name
            prefs[Keys.LITE_DAILY_MINUTES_LIMIT] = settings.liteDailyMinutesLimit
            prefs[Keys.ISLAND_OFFSET_X_DP] = settings.islandOffsetXdp
            prefs[Keys.ISLAND_OFFSET_Y_DP] = settings.islandOffsetYdp
            prefs[Keys.ISLAND_WIDTH_OFFSET_DP] = settings.islandWidthOffsetDp
            prefs[Keys.ISLAND_ANCHOR] = settings.islandAnchor.name
        }
    }

    suspend fun updateOnboardingCompleted(completed: Boolean) {
        context.reelPulseDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun recordLastInstagramEvent(epochMs: Long) {
        context.reelPulseDataStore.edit { prefs ->
            prefs[Keys.LAST_INSTAGRAM_EVENT_MS] = epochMs
        }
    }
}
