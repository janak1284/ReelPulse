package com.reelpulse.app.debug

import android.content.Context
import com.reelpulse.app.data.preferences.UserPreferencesStore
import com.reelpulse.app.domain.detector.ReelDetectorStateMachine
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.quota.QuotaPolicyEngine
import com.reelpulse.app.domain.repository.ReelRepository
import com.reelpulse.app.service.ActiveLiveAlertRegistry
import com.reelpulse.app.service.DynamicIslandConflictDetector
import com.reelpulse.app.service.LiveUpdateIslandPublisher
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

data class SimulationResult(
    val scenario: String,
    val ok: Boolean,
    val watchedCount: Int,
    val effectiveLimit: Int,
    val deltaCounted: Int,
    val isBlocked: Boolean,
    val quotaLevel: String,
    val conflictActive: Boolean,
    val message: String,
) {
    fun toJson(): String = buildString {
        append('{')
        append("\"scenario\":\"").append(escape(scenario)).append("\",")
        append("\"ok\":").append(ok).append(',')
        append("\"watchedCount\":").append(watchedCount).append(',')
        append("\"effectiveLimit\":").append(effectiveLimit).append(',')
        append("\"deltaCounted\":").append(deltaCounted).append(',')
        append("\"isBlocked\":").append(isBlocked).append(',')
        append("\"quotaLevel\":\"").append(escape(quotaLevel)).append("\",")
        append("\"conflictActive\":").append(conflictActive).append(',')
        append("\"message\":\"").append(escape(message)).append('"')
        append('}')
    }

    private fun escape(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
}

data class SimulatorStatus(
    val lastScenario: String = "idle",
    val lastMessage: String = "Ready to inject synthetic Reel events",
    val lastFingerprint: String? = null,
    val rapidSkipsRejected: Int = 0,
    val backScrollsDeduped: Int = 0,
    val totalSimulatedWatches: Int = 0,
    val conflictActive: Boolean = false,
    val previewState: String? = null,
)

/**
 * Debug-only deterministic test harness that drives the real [ReelDetectorStateMachine],
 * [ReelRepository], [ActiveLiveAlertRegistry], and [LiveUpdateIslandPublisher] so counting,
 * warnings, blocking, and island conflict states can be tested without Instagram installed.
 */
class ReelEventSimulator(
    private val appContext: Context,
    private val repository: ReelRepository,
    private val prefsStore: UserPreferencesStore,
) {
    private val mutex = Mutex()
    private val fingerprintCounter = AtomicInteger(1)
    private val liveUpdatePublisher = LiveUpdateIslandPublisher(appContext)

    private var currentDwellThresholdMs: Long = QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS
    private var detector = ReelDetectorStateMachine(dwellThresholdMs = currentDwellThresholdMs)
    private var activeSessionId: String? = null
    private var lastCountedFingerprint: String? = null
    private var virtualClockMs: Long = System.currentTimeMillis()
    private var conflictActive: Boolean = false

    private val _status = MutableStateFlow(SimulatorStatus())
    val status: StateFlow<SimulatorStatus> = _status.asStateFlow()

    suspend fun runScenario(
        scenario: String,
        count: Int = 1,
        dwellMs: Long = 8_000L,
        surface: ReelSurfaceType = ReelSurfaceType.REELS_TAB,
        limitOverride: Int? = null,
        fingerprint: String? = null,
    ): SimulationResult = mutex.withLock {
        val normalized = scenario.trim().lowercase()
        val nowMs = nextTimestampMs()
        val settings = repository.getResolvedSettings(nowMs)
        rebuildDetectorIfNeeded(settings.dwellThresholdMs)

        when (normalized) {
            SCENARIO_RAPID_SKIP -> simulateRapidSkip(dwellMs, surface, fingerprint)
            SCENARIO_NORMAL_WATCH -> simulateNormalWatch(count.coerceIn(1, 100), dwellMs, surface, fingerprint)
            SCENARIO_BACK_SCROLL -> simulateBackScroll(surface, fingerprint)
            SCENARIO_WARNING_80 -> simulateWarning80(limitOverride)
            SCENARIO_BLOCK_100 -> simulateBlock100(limitOverride)
            SCENARIO_ISLAND_CONFLICT -> simulateIslandConflict(setActive = true)
            SCENARIO_CLEAR_CONFLICT -> simulateIslandConflict(setActive = false)
            SCENARIO_COLLAPSED_PILL -> setPreviewState("COLLAPSED_PILL")
            SCENARIO_EXPANDED_CARD -> setPreviewState("EXPANDED_CARD")
            SCENARIO_YIELDED -> setPreviewState("YIELDED")
            SCENARIO_BLOCKED -> setPreviewState("BLOCKED")
            SCENARIO_CLEAR_PREVIEW -> setPreviewState(null)
            SCENARIO_RESET_TODAY, SCENARIO_CLEAR_ALL -> simulateResetAll()
            else -> buildResult(
                scenario = normalized,
                ok = false,
                deltaCounted = 0,
                message = "Unknown scenario '$scenario'. Use: rapid_skip, normal_watch, back_scroll, warning_80, block_100, island_conflict, clear_conflict, collapsed_pill, expanded_card, yielded, blocked, clear_preview, reset_today",
            )
        }
    }

    private suspend fun simulateRapidSkip(
        requestedDwellMs: Long,
        surface: ReelSurfaceType,
        customFingerprint: String?,
    ): SimulationResult {
        val skipDurationMs = requestedDwellMs.coerceIn(100L, (currentDwellThresholdMs - 100L).coerceAtLeast(100L))
        val fp = customFingerprint ?: "sim_skip_${fingerprintCounter.getAndIncrement()}"
        val startMs = nextTimestampMs()

        val initialActions = detector.onScreenObserved(
            inInstagram = true,
            inReelsViewer = true,
            reelFingerprint = fp,
            surfaceType = surface,
            nowMs = startMs,
        )
        // User scrolls away before dwell threshold expires
        val cancelActions = detector.onScreenObserved(
            inInstagram = true,
            inReelsViewer = true,
            reelFingerprint = "${fp}_next",
            surfaceType = surface,
            nowMs = startMs + skipDurationMs,
        )
        // Clean up the pending timer on the replacement fingerprint
        detector.onScreenObserved(
            inInstagram = true,
            inReelsViewer = false,
            reelFingerprint = null,
            surfaceType = ReelSurfaceType.UNKNOWN,
            nowMs = startMs + skipDurationMs + 50L,
        )

        val scheduled = initialActions.any { it is ReelDetectorStateMachine.Action.ScheduleDwellCheck }
        val cancelled = cancelActions.any { it is ReelDetectorStateMachine.Action.CancelDwellCheck }
        val counted = (initialActions + cancelActions).count { it is ReelDetectorStateMachine.Action.RecordCountedReel }

        val message = "Rapid skip ${skipDurationMs}ms (<${currentDwellThresholdMs}ms): scheduled=$scheduled cancelled=$cancelled counted=$counted"
        _status.value = _status.value.copy(
            lastScenario = SCENARIO_RAPID_SKIP,
            lastMessage = message,
            rapidSkipsRejected = _status.value.rapidSkipsRejected + if (counted == 0) 1 else 0,
        )
        return buildResult(SCENARIO_RAPID_SKIP, ok = counted == 0, deltaCounted = counted, message = message)
    }

    private suspend fun simulateNormalWatch(
        count: Int,
        requestedDwellMs: Long,
        surface: ReelSurfaceType,
        customFingerprint: String?,
    ): SimulationResult {
        val dwell = requestedDwellMs.coerceAtLeast(currentDwellThresholdMs)
        var deltaCounted = 0
        var latestFp = lastCountedFingerprint

        repeat(count) { idx ->
            val fp = if (count == 1 && !customFingerprint.isNullOrBlank()) {
                customFingerprint
            } else {
                "sim_watch_${fingerprintCounter.getAndIncrement()}"
            }
            val counted = injectCountedReel(fp, surface, dwell)
            if (counted) {
                deltaCounted++
                latestFp = fp
                lastCountedFingerprint = fp
            }
            // Keep timestamp spacing realistic between reels inside same session
            if (idx < count - 1) {
                virtualClockMs += 500L
            }
        }

        val quota = repository.getCurrentQuotaState(virtualClockMs)
        maybePublishIslandPreview(quota)

        val message = "Normal watch x$count (${dwell}ms, $surface): counted=$deltaCounted (${quota.watchedCount}/${if (quota.isUncapped) "uncapped" else quota.effectiveLimit})"
        _status.value = _status.value.copy(
            lastScenario = SCENARIO_NORMAL_WATCH,
            lastMessage = message,
            lastFingerprint = latestFp,
            totalSimulatedWatches = _status.value.totalSimulatedWatches + deltaCounted,
        )
        return buildResult(SCENARIO_NORMAL_WATCH, ok = deltaCounted > 0 || count == 0, deltaCounted = deltaCounted, message = message)
    }

    private suspend fun simulateBackScroll(
        surface: ReelSurfaceType,
        customFingerprint: String?,
    ): SimulationResult {
        // Seed a counted reel first if the session has none yet
        val targetFp = customFingerprint?.takeIf { it.isNotBlank() } ?: lastCountedFingerprint ?: run {
            val seedFp = "sim_seed_${fingerprintCounter.getAndIncrement()}"
            injectCountedReel(seedFp, surface, currentDwellThresholdMs + 1_000L)
            lastCountedFingerprint = seedFp
            seedFp
        }

        val replayMs = nextTimestampMs(advanceByMs = 2_000L)
        val actions = detector.onScreenObserved(
            inInstagram = true,
            inReelsViewer = true,
            reelFingerprint = targetFp,
            surfaceType = surface,
            nowMs = replayMs,
        )
        val scheduledOrCounted = actions.count {
            it is ReelDetectorStateMachine.Action.ScheduleDwellCheck ||
                it is ReelDetectorStateMachine.Action.RecordCountedReel
        }

        val message = if (scheduledOrCounted == 0) {
            "Back-scroll deduped for '$targetFp' (0 added)"
        } else {
            "Back-scroll unexpectedly emitted $scheduledOrCounted actions for '$targetFp'"
        }
        _status.value = _status.value.copy(
            lastScenario = SCENARIO_BACK_SCROLL,
            lastMessage = message,
            lastFingerprint = targetFp,
            backScrollsDeduped = _status.value.backScrollsDeduped + if (scheduledOrCounted == 0) 1 else 0,
        )
        return buildResult(SCENARIO_BACK_SCROLL, ok = scheduledOrCounted == 0, deltaCounted = 0, message = message)
    }

    private suspend fun simulateWarning80(limitOverride: Int?): SimulationResult {
        val nowMs = nextTimestampMs()
        val settings = ensureFixedLimitForSimulation(limitOverride, nowMs)
        var quota = repository.getCurrentQuotaState(nowMs)
        val target = ceil(quota.effectiveLimit * 0.8).toInt().coerceAtLeast(1)
        val needed = (target - quota.watchedCount).coerceAtLeast(0)
        var added = 0
        repeat(needed) {
            val fp = "sim_warn80_${fingerprintCounter.getAndIncrement()}"
            if (injectCountedReel(fp, ReelSurfaceType.REELS_TAB, 6_000L)) {
                lastCountedFingerprint = fp
                added++
            }
        }
        quota = repository.getCurrentQuotaState(virtualClockMs)
        if (QuotaPolicyEngine.shouldTrigger80PercentWarning(quota)) {
            repository.markWarning80Shown(quota.logicalDay)
            quota = repository.getCurrentQuotaState(virtualClockMs)
        }
        liveUpdatePublisher.publishAndCheckPromoted(
            watchedCount = quota.watchedCount,
            effectiveLimit = quota.effectiveLimit,
            level = quota.level,
            isWarning = true,
            isUncapped = false,
            baselineDayIndex = null,
        )
        val message = "80% warning simulated: +$added reels → ${quota.watchedCount}/${quota.effectiveLimit} (${quota.level})"
        _status.value = _status.value.copy(
            lastScenario = SCENARIO_WARNING_80,
            lastMessage = message,
            totalSimulatedWatches = _status.value.totalSimulatedWatches + added,
        )
        return buildResult(
            scenario = SCENARIO_WARNING_80,
            ok = quota.level == QuotaLevel.APPROACHING_WARNING || quota.level == QuotaLevel.LIMIT_REACHED,
            deltaCounted = added,
            message = message,
        )
    }

    private suspend fun simulateBlock100(limitOverride: Int?): SimulationResult {
        val nowMs = nextTimestampMs()
        ensureFixedLimitForSimulation(limitOverride, nowMs)
        repository.updateEnforceBlock(true)
        var quota = repository.getCurrentQuotaState(nowMs)
        val needed = (quota.effectiveLimit - quota.watchedCount).coerceAtLeast(0)
        var added = 0
        repeat(needed) {
            val fp = "sim_block100_${fingerprintCounter.getAndIncrement()}"
            if (injectCountedReel(fp, ReelSurfaceType.REELS_TAB, 7_000L)) {
                lastCountedFingerprint = fp
                added++
            }
        }
        quota = repository.getCurrentQuotaState(virtualClockMs)
        liveUpdatePublisher.cancel()
        val message = "100% block simulated: +$added reels → ${quota.watchedCount}/${quota.effectiveLimit} (blocked=${quota.isBlocked})"
        _status.value = _status.value.copy(
            lastScenario = SCENARIO_BLOCK_100,
            lastMessage = message,
            totalSimulatedWatches = _status.value.totalSimulatedWatches + added,
        )
        return buildResult(
            scenario = SCENARIO_BLOCK_100,
            ok = quota.isBlocked,
            deltaCounted = added,
            message = message,
        )
    }

    private suspend fun simulateIslandConflict(setActive: Boolean): SimulationResult {
        if (setActive) {
            ActiveLiveAlertRegistry.record(SIMULATED_CONFLICT_KEY, "com.spotify.music")
        } else {
            ActiveLiveAlertRegistry.remove(SIMULATED_CONFLICT_KEY)
        }
        conflictActive = ActiveLiveAlertRegistry.hasExternalAlert()
        val conflictEval = DynamicIslandConflictDetector.evaluateConflict(
            inCall = false,
            externalLiveAlertActive = conflictActive,
            systemCapsuleWindowActive = false,
        )
        val scenarioName = if (setActive) SCENARIO_ISLAND_CONFLICT else SCENARIO_CLEAR_CONFLICT
        val message = if (setActive) {
            "Island conflict active (reason=${conflictEval.reason})"
        } else {
            "Island conflict cleared (hasOtherIsland=${conflictEval.hasOtherIsland})"
        }
        _status.value = _status.value.copy(
            lastScenario = scenarioName,
            lastMessage = message,
            conflictActive = conflictEval.hasOtherIsland,
        )
        return buildResult(
            scenario = scenarioName,
            ok = conflictEval.hasOtherIsland == setActive,
            deltaCounted = 0,
            message = message,
        )
    }

    private suspend fun setPreviewState(preview: String?): SimulationResult {
        _status.value = _status.value.copy(
            lastScenario = preview?.lowercase() ?: SCENARIO_CLEAR_PREVIEW,
            lastMessage = if (preview != null) "Previewing island state: $preview" else "Cleared island preview state",
            previewState = preview,
        )
        return buildResult(
            scenario = preview?.lowercase() ?: SCENARIO_CLEAR_PREVIEW,
            ok = true,
            deltaCounted = 0,
            message = _status.value.lastMessage,
        )
    }

    private suspend fun simulateResetAll(): SimulationResult {
        repository.clearAllHistory()
        val current = repository.getResolvedSettings(virtualClockMs)
        prefsStore.saveSettings(
            current.copy(
                quotaMode = QuotaMode.BASELINE_OBSERVATION,
                dailyLimit = QuotaSettings.DEFAULT_DAILY_LIMIT,
                pendingDailyLimit = null,
                pendingEffectiveLogicalDay = null,
            )
        )
        ActiveLiveAlertRegistry.remove(SIMULATED_CONFLICT_KEY)
        liveUpdatePublisher.cancel()
        activeSessionId = null
        lastCountedFingerprint = null
        conflictActive = false
        detector = ReelDetectorStateMachine(dwellThresholdMs = currentDwellThresholdMs)
        val message = "Cleared local history, simulator session, and island conflict state"
        _status.value = SimulatorStatus(
            lastScenario = SCENARIO_RESET_TODAY,
            lastMessage = message,
        )
        return buildResult(SCENARIO_RESET_TODAY, ok = true, deltaCounted = 0, message = message)
    }

    private suspend fun ensureFixedLimitForSimulation(limitOverride: Int?, nowMs: Long): QuotaSettings {
        val current = repository.getResolvedSettings(nowMs)
        val desiredLimit = (limitOverride ?: current.dailyLimit)
            .coerceIn(QuotaSettings.MIN_DAILY_LIMIT, QuotaSettings.MAX_DAILY_LIMIT)
        if (current.quotaMode != QuotaMode.FIXED_LIMIT || limitOverride != null) {
            // Debug harness applies explicit limit overrides immediately so tests stay deterministic
            // even after Monkey/manual runs lowered the persisted daily limit.
            prefsStore.saveSettings(
                current.copy(
                    quotaMode = QuotaMode.FIXED_LIMIT,
                    dailyLimit = desiredLimit,
                    pendingDailyLimit = null,
                    pendingEffectiveLogicalDay = null,
                )
            )
            // Update today's snapshot if one already exists from an earlier uncapped/other-limit watch
            repository.requestDailyLimitChange(desiredLimit, nowMs)
        }
        return repository.getResolvedSettings(nowMs)
    }

    private suspend fun injectCountedReel(
        fingerprint: String,
        surface: ReelSurfaceType,
        dwellMs: Long,
    ): Boolean {
        val enteredAt = nextTimestampMs(advanceByMs = 1_500L)
        val observeActions = detector.onScreenObserved(
            inInstagram = true,
            inReelsViewer = true,
            reelFingerprint = fingerprint,
            surfaceType = surface,
            nowMs = enteredAt,
        )
        val hasSchedule = observeActions.any { it is ReelDetectorStateMachine.Action.ScheduleDwellCheck }
        if (!hasSchedule) return false

        val firedAt = enteredAt + currentDwellThresholdMs
        virtualClockMs = firedAt
        val dwellActions = detector.onDwellTimerFired(fingerprint, firedAt)
        val recordAction = dwellActions.filterIsInstance<ReelDetectorStateMachine.Action.RecordCountedReel>()
            .firstOrNull() ?: return false

        if (recordAction.isNewSession || activeSessionId == null) {
            activeSessionId = "sim-${UUID.randomUUID()}"
        }
        val sessionId = activeSessionId!!
        val eventId = repository.recordCountedReel(
            sessionId = sessionId,
            surfaceType = recordAction.surfaceType,
            observedAtMs = recordAction.observedAtMs,
            initialDwellMs = recordAction.initialDwellMs,
        )
        repository.updateReelDwell(eventId, dwellMs)
        repository.recordInstagramHeartbeat(firedAt)
        virtualClockMs = enteredAt + dwellMs
        return true
    }

    private fun maybePublishIslandPreview(quota: com.reelpulse.app.domain.model.DailyQuotaState) {
        if (quota.isBlocked) {
            liveUpdatePublisher.cancel()
        } else {
            liveUpdatePublisher.publishAndCheckPromoted(
                watchedCount = quota.watchedCount,
                effectiveLimit = quota.effectiveLimit,
                level = quota.level,
                isWarning = quota.level == QuotaLevel.APPROACHING_WARNING,
                isUncapped = quota.isUncapped,
                baselineDayIndex = quota.baselineDayIndex,
            )
        }
    }

    private suspend fun buildResult(
        scenario: String,
        ok: Boolean,
        deltaCounted: Int,
        message: String,
    ): SimulationResult {
        val quota = repository.getCurrentQuotaState(virtualClockMs)
        return SimulationResult(
            scenario = scenario,
            ok = ok,
            watchedCount = quota.watchedCount,
            effectiveLimit = if (quota.isUncapped) -1 else quota.effectiveLimit,
            deltaCounted = deltaCounted,
            isBlocked = quota.isBlocked,
            quotaLevel = quota.level.name,
            conflictActive = ActiveLiveAlertRegistry.hasExternalAlert(),
            message = message,
        )
    }

    private fun rebuildDetectorIfNeeded(dwellMs: Long) {
        if (dwellMs != currentDwellThresholdMs) {
            currentDwellThresholdMs = dwellMs
            detector = ReelDetectorStateMachine(dwellThresholdMs = dwellMs)
        }
    }

    private fun nextTimestampMs(advanceByMs: Long = 100L): Long {
        val wall = System.currentTimeMillis()
        virtualClockMs = maxOf(wall, virtualClockMs + advanceByMs)
        return virtualClockMs
    }

    companion object {
        const val ACTION_SIMULATE_REEL = "com.reelpulse.app.DEBUG_SIMULATE_REEL"
        const val EXTRA_SCENARIO = "scenario"
        const val EXTRA_COUNT = "count"
        const val EXTRA_DWELL_MS = "dwell_ms"
        const val EXTRA_SURFACE = "surface"
        const val EXTRA_LIMIT = "limit"
        const val EXTRA_FINGERPRINT = "fingerprint"

        const val SCENARIO_RAPID_SKIP = "rapid_skip"
        const val SCENARIO_NORMAL_WATCH = "normal_watch"
        const val SCENARIO_BACK_SCROLL = "back_scroll"
        const val SCENARIO_WARNING_80 = "warning_80"
        const val SCENARIO_BLOCK_100 = "block_100"
        const val SCENARIO_ISLAND_CONFLICT = "island_conflict"
        const val SCENARIO_CLEAR_CONFLICT = "clear_conflict"
        const val SCENARIO_COLLAPSED_PILL = "collapsed_pill"
        const val SCENARIO_EXPANDED_CARD = "expanded_card"
        const val SCENARIO_YIELDED = "yielded"
        const val SCENARIO_BLOCKED = "blocked"
        const val SCENARIO_CLEAR_PREVIEW = "clear_preview"
        const val SCENARIO_RESET_TODAY = "reset_today"
        const val SCENARIO_CLEAR_ALL = "clear_all"

        const val SIMULATED_CONFLICT_KEY = "debug_simulated_external_island"

        @Volatile
        private var instance: ReelEventSimulator? = null

        fun get(context: Context): ReelEventSimulator {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appCtx,
                        SeederHarnessEntryPoint::class.java,
                    )
                    ReelEventSimulator(
                        appContext = appCtx,
                        repository = entryPoint.reelRepository(),
                        prefsStore = entryPoint.userPreferencesStore(),
                    ).also { instance = it }
                }
            }
        }
    }
}
