package com.reelpulse.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.reelpulse.app.MainActivity
import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.domain.detector.ReelDetectorStateMachine
import com.reelpulse.app.domain.model.DailyQuotaState
import com.reelpulse.app.domain.model.IslandAnchor
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.quota.QuotaPolicyEngine
import com.reelpulse.app.domain.repository.ReelRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/**
 * Bounded retry helper for Instagram cold launches where `rootInActiveWindow` can be
 * transiently null or return an empty hierarchy while the activity window initializes.
 */
object ColdStartTreeRetryPolicy {
    const val DEFAULT_MAX_RETRIES = 3
    const val DEFAULT_RETRY_DELAY_MS = 200L

    suspend fun <T> retryUntilNonEmpty(
        maxRetries: Int = DEFAULT_MAX_RETRIES,
        retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
        delayFn: suspend (Long) -> Unit = { delay(it) },
        onAttempt: (attempt: Int, isEmpty: Boolean) -> Unit = { _, _ -> },
        fetch: suspend () -> List<T>,
    ): List<T> {
        var attempt = 0
        while (true) {
            val result = fetch()
            val isEmpty = result.isEmpty()
            onAttempt(attempt, isEmpty)
            if (!isEmpty || attempt >= maxRetries) {
                return result
            }
            attempt++
            delayFn(retryDelayMs)
        }
    }
}

/**
 * Thread-safe tracker ensuring each actual calendar logical-day rollover emits at most
 * one DAY_ROLLOVER event. Initial observation records the starting day without emitting
 * a rollover, and cache invalidations never reset this tracker.
 */
class LogicalDayRolloverTracker {
    private val lock = Any()
    private var lastObservedLogicalDay: LocalDate? = null

    fun currentDay(): LocalDate? = synchronized(lock) { lastObservedLogicalDay }

    /**
     * Atomically initializes or advances the tracked logical day.
     * Returns `true` ONLY when transitioning from a previously observed day to a different day.
     */
    fun checkAndAdvance(day: LocalDate): Boolean = synchronized(lock) {
        val prev = lastObservedLogicalDay
        if (prev == null) {
            lastObservedLogicalDay = day
            return false
        }
        if (prev == day) {
            return false
        }
        lastObservedLogicalDay = day
        true
    }

    fun reset() = synchronized(lock) {
        lastObservedLogicalDay = null
    }
}

/**
 * Subset of [QuotaSettings] that actually affects tracking, quota evaluation, or island overlay.
 * Explicitly excludes heartbeat timestamps, diagnostic logging toggles, and UI-only preferences
 * so 30s heartbeat writes or theme switches never clear the quota cache or emit `settings_changed`.
 */
data class ServiceRelevantSettingsKey(
    val dailyLimit: Int,
    val pendingDailyLimit: Int?,
    val pendingEffectiveLogicalDay: String?,
    val resetHour: Int,
    val dwellThresholdMs: Long,
    val islandMode: IslandMode,
    val enforceReelsBlock: Boolean,
    val quotaMode: QuotaMode,
    val baselineStartLogicalDay: String?,
    val baselineAvgReels: Int?,
    val taperPace: TaperPace,
    val goalFloorLimit: Int,
    val adaptiveStartLogicalDay: String?,
    val taperHoldWeeks: Int,
    val lastEvaluatedWeekIndex: Int,
    val islandSmartYieldEnabled: Boolean,
    val pulseAt50Enabled: Boolean,
    val breathingPauseAt80Enabled: Boolean,
    val islandOffsetXdp: Int,
    val islandOffsetYdp: Int,
    val islandWidthOffsetDp: Int,
    val islandAnchor: IslandAnchor,
) {
    companion object {
        fun from(settings: QuotaSettings): ServiceRelevantSettingsKey = ServiceRelevantSettingsKey(
            dailyLimit = settings.dailyLimit,
            pendingDailyLimit = settings.pendingDailyLimit,
            pendingEffectiveLogicalDay = settings.pendingEffectiveLogicalDay,
            resetHour = settings.resetHour,
            dwellThresholdMs = settings.dwellThresholdMs,
            islandMode = settings.islandMode,
            enforceReelsBlock = settings.enforceReelsBlock,
            quotaMode = settings.quotaMode,
            baselineStartLogicalDay = settings.baselineStartLogicalDay,
            baselineAvgReels = settings.baselineAvgReels,
            taperPace = settings.taperPace,
            goalFloorLimit = settings.goalFloorLimit,
            adaptiveStartLogicalDay = settings.adaptiveStartLogicalDay,
            taperHoldWeeks = settings.taperHoldWeeks,
            lastEvaluatedWeekIndex = settings.lastEvaluatedWeekIndex,
            islandSmartYieldEnabled = settings.islandSmartYieldEnabled,
            pulseAt50Enabled = settings.pulseAt50Enabled,
            breathingPauseAt80Enabled = settings.breathingPauseAt80Enabled,
            islandOffsetXdp = settings.islandOffsetXdp,
            islandOffsetYdp = settings.islandOffsetYdp,
            islandWidthOffsetDp = settings.islandWidthOffsetDp,
            islandAnchor = settings.islandAnchor,
        )
    }
}

sealed interface InstagramWindowRead {
    data object NonInstagramPackage : InstagramWindowRead
    data object EmptyOrNullInstagram : InstagramWindowRead
    data class Ready(val snapshots: List<UiNodeSnapshot>) : InstagramWindowRead
}

/**
 * Strictly Instagram-scoped, event-driven AccessibilityService.
 * Uses Instagram-only package filtering while idle (0% standby CPU) and dynamically watches
 * foreground exits and screen-off transitions only while an Instagram session/island is active.
 */
@AndroidEntryPoint
class ReelPulseAccessibilityService : AccessibilityService() {

    @Inject
    lateinit var repository: ReelRepository

    @Inject
    lateinit var diagnosticsLog: ServiceDiagnosticsLog

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val eventMutex = Mutex()
    private val islandStateMachine = IslandStateMachine()
    private lateinit var overlayController: AccessibilityOverlayController
    private lateinit var liveUpdatePublisher: LiveUpdateIslandPublisher
    private var detector = ReelDetectorStateMachine(dwellThresholdMs = QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS)

    @Volatile
    private var cachedSettings: QuotaSettings = QuotaSettings()
    private var lastRelevantSettingsKey: ServiceRelevantSettingsKey? = null
    private val rolloverTracker = LogicalDayRolloverTracker()
    private var cachedQuotaState: DailyQuotaState? = null
    private var lastQuotaSyncMs: Long = 0L
    private var dwellJob: Job? = null
    private var pendingDwellFingerprint: String? = null
    private var pendingDwellScheduledAtMs: Long = 0L
    private var pendingDwellTargetMs: Long = 0L
    private var coldStartRetryJob: Job? = null
    private var scopeWatchdogJob: Job? = null
    private var lastInstagramActivityMs: Long = 0L
    private var activeSessionId: String? = null
    private var activeSessionReelCount: Int = 0
    private var activeSessionStartMs: Long = 0L
    private var lastRecordedEventId: Long = -1L
    private var currentDwellThresholdMs: Long = QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS
    private var lastHeartbeatWriteMs: Long = 0L
    private var lastShownIslandCount: Int = -1
    private var lastShownIslandMode: IslandMode? = null
    private var islandActiveInReels: Boolean = false
    private var sessionDismissedBySwipe: Boolean = false
    private var sessionYieldedForOtherApp: Boolean = false
    private var isWatchingExitTransitions: Boolean = false
    private var screenOffReceiver: BroadcastReceiver? = null
    private var scrollGeneration: Long = 0L
    private var lastProcessedScrollGen: Long = 0L
    private var lastClassifyReason: String? = null
    private var lastBackActionMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        BankingPauseTileService.cancelResumeNotification(this)
        val wm = getSystemService(WindowManager::class.java)
        overlayController = AccessibilityOverlayController(this, wm)
        liveUpdatePublisher = LiveUpdateIslandPublisher(this)
        returnToIdleInstagramOnlyScope()
        serviceScope.launch {
            val reconciled = repository.reconcileDailyState()
            cachedSettings = reconciled
            lastRelevantSettingsKey = ServiceRelevantSettingsKey.from(reconciled)
            rolloverTracker.checkAndAdvance(
                LogicalDayCalculator.logicalDayFor(System.currentTimeMillis(), reconciled.resetHour),
            )
            diagnosticsLog.setEnabled(reconciled.diagnosticLoggingEnabled)
            updateDetectorDwellIfNeeded(reconciled.dwellThresholdMs)
            applyRuntimeAccessibilityFlags(reconciled)
            invalidateQuotaCache("service_connected")
        }
        serviceScope.launch {
            repository.observeSettings().collect { settings ->
                cachedSettings = settings
                diagnosticsLog.setEnabled(settings.diagnosticLoggingEnabled)
                val nextKey = ServiceRelevantSettingsKey.from(settings)
                val prevKey = lastRelevantSettingsKey
                if (prevKey != null && nextKey == prevKey) {
                    return@collect
                }
                lastRelevantSettingsKey = nextKey
                updateDetectorDwellIfNeeded(settings.dwellThresholdMs)
                applyRuntimeAccessibilityFlags(settings)
                if (prevKey != null) {
                    invalidateQuotaCache("settings_changed")
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        val nowMs = System.currentTimeMillis()

        if (pkg != InstagramUiClassifier.INSTAGRAM_PACKAGE) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                val rootPkg = readRootPackageSafely()
                if (shouldTreatWindowChangeAsExit(
                        eventPackage = pkg,
                        rootWindowPackage = rootPkg,
                        selfPackage = packageName,
                        eventClassName = event.className?.toString(),
                    )
                ) {
                    handleLeaveInstagram(nowMs)
                }
            }
            return
        }

        val wasIdle = !isWatchingExitTransitions
        enterActiveInstagramScope()
        if (wasIdle) {
            invalidateQuotaCache("instagram_wake")
            serviceScope.launch {
                val reconciled = repository.reconcileDailyState(System.currentTimeMillis())
                cachedSettings = reconciled
            }
        }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (isMeaningfulVerticalScroll(event)) {
                scrollGeneration += 1L
            }
        }

        when (val read = readInstagramWindow()) {
            InstagramWindowRead.NonInstagramPackage -> {
                cancelColdStartRetry()
                return
            }
            InstagramWindowRead.EmptyOrNullInstagram -> {
                if (isWatchingExitTransitions) {
                    scheduleColdStartTreeRetry(pkg)
                }
                return
            }
            is InstagramWindowRead.Ready -> {
                cancelColdStartRetry()
                handleSnapshots(pkg, read.snapshots, scrollGeneration)
            }
        }
    }

    private fun scheduleColdStartTreeRetry(pkg: String) {
        if (coldStartRetryJob?.isActive == true) return
        coldStartRetryJob = serviceScope.launch {
            var abortedForExit = false
            val recovered = ColdStartTreeRetryPolicy.retryUntilNonEmpty(
                maxRetries = ColdStartTreeRetryPolicy.DEFAULT_MAX_RETRIES,
                retryDelayMs = ColdStartTreeRetryPolicy.DEFAULT_RETRY_DELAY_MS,
                onAttempt = { attempt, isEmpty ->
                    if (!abortedForExit && isWatchingExitTransitions) {
                        diagnosticsLog.record(
                            ServiceDiagnosticsLog.EVT_COLD_START_RETRY,
                            "attempt=$attempt empty=$isEmpty",
                        )
                    }
                },
            ) {
                if (!isWatchingExitTransitions) {
                    abortedForExit = true
                    return@retryUntilNonEmpty emptyList()
                }
                when (val read = readInstagramWindow()) {
                    InstagramWindowRead.NonInstagramPackage -> {
                        abortedForExit = true
                        emptyList()
                    }
                    InstagramWindowRead.EmptyOrNullInstagram -> emptyList()
                    is InstagramWindowRead.Ready -> read.snapshots
                }
            }
            if (!abortedForExit && recovered.isNotEmpty() && isWatchingExitTransitions) {
                handleSnapshots(pkg, recovered, scrollGeneration)
            }
        }
    }

    private fun handleSnapshots(
        pkg: String,
        snapshots: List<UiNodeSnapshot>,
        currentScrollGen: Long,
    ) {
        val scrollTransition = currentScrollGen > lastProcessedScrollGen
        if (scrollTransition) {
            lastProcessedScrollGen = currentScrollGen
        }
        val result = InstagramUiClassifier.classifyDetailed(
            packageName = pkg,
            nodes = snapshots,
            scrollGeneration = currentScrollGen,
        )
        val classification = result.classification
        if (result.reason != lastClassifyReason) {
            lastClassifyReason = result.reason
            val evtType = if (classification is ReelScreenClassification.InReelsViewer) {
                ServiceDiagnosticsLog.EVT_CLASSIFY_HIT
            } else {
                ServiceDiagnosticsLog.EVT_CLASSIFY_MISS
            }
            diagnosticsLog.record(evtType, "${result.reason} fallback=${result.isHeuristicMatch}")
        }

        serviceScope.launch {
            eventMutex.withLock {
                val eventNowMs = System.currentTimeMillis()
                val settings = resolveCachedSettings(eventNowMs)
                updateDetectorDwellIfNeeded(settings.dwellThresholdMs)

                if (eventNowMs - lastHeartbeatWriteMs >= 30_000L) {
                    lastHeartbeatWriteMs = eventNowMs
                    repository.recordInstagramHeartbeat(eventNowMs)
                }

                when (classification) {
                    is ReelScreenClassification.InReelsViewer -> {
                        val quota = resolveFreshQuotaState(eventNowMs, settings)
                        if (quota.isBlocked) {
                            cancelPendingDwell()
                            clearIslandState()
                            if (::liveUpdatePublisher.isInitialized) {
                                liveUpdatePublisher.cancel()
                            }
                            overlayController.showReelsBlockedOverlay(
                                watchedCount = quota.watchedCount,
                                effectiveLimit = quota.effectiveLimit,
                                snoozeUsedToday = quota.snoozeUsedToday,
                                resetTimeFormatted = String.format(java.util.Locale.US, "%02d:00", settings.resetHour),
                                onBackToDms = { performThrottledBack() },
                                onOpenApp = { launchMainActivity(openSnooze = false) },
                                onOpenSnooze = {
                                    performThrottledBack()
                                    launchMainActivity(openSnooze = true)
                                },
                                isDarkTheme = isDarkThemeActive(),
                            )
                            return@withLock
                        }

                        syncIslandVisibilityInReels(
                            settings = settings,
                            quota = quota,
                            nowMs = eventNowMs,
                            isWarningTrigger = quota.level == QuotaLevel.APPROACHING_WARNING,
                            animateIncrement = false,
                            forceUpdate = !islandActiveInReels ||
                                quota.watchedCount != lastShownIslandCount ||
                                settings.islandMode != lastShownIslandMode,
                        )

                        val actions = detector.onScreenObserved(
                            inInstagram = true,
                            inReelsViewer = true,
                            reelFingerprint = classification.fingerprint,
                            surfaceType = classification.surfaceType,
                            nowMs = eventNowMs,
                            isFallbackFingerprint = classification.isFallbackFingerprint,
                            scrollTransitionDetected = scrollTransition,
                        )
                        processActions(actions, settings)
                    }

                    ReelScreenClassification.OtherInstagramScreen -> {
                        clearIslandState()
                        sessionDismissedBySwipe = false
                        sessionYieldedForOtherApp = false
                        overlayController.clearAll()
                        if (::liveUpdatePublisher.isInitialized) {
                            liveUpdatePublisher.cancel()
                        }
                        val actions = detector.onScreenObserved(
                            inInstagram = true,
                            inReelsViewer = false,
                            reelFingerprint = null,
                            surfaceType = ReelSurfaceType.UNKNOWN,
                            nowMs = eventNowMs,
                        )
                        processActions(actions, settings)
                    }

                    ReelScreenClassification.OutsideInstagram -> {
                        leaveInstagramLocked(eventNowMs)
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            if (::overlayController.isInitialized) {
                overlayController.clearIsland()
            }
            clearIslandState()
        }
    }

    override fun onInterrupt() {
        handleLeaveInstagram(System.currentTimeMillis())
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        cancelPendingDwell()
        cancelColdStartRetry()
        cancelScopeWatchdog()
        unregisterScreenOffReceiver()
        if (::overlayController.isInitialized) {
            overlayController.clearAll()
        }
        if (::liveUpdatePublisher.isInitialized) {
            liveUpdatePublisher.cancel()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun readRootPackageSafely(): String? = runCatching {
        val root = rootInActiveWindow
        val p = root?.packageName?.toString()
        if (root != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            root.recycle()
        }
        p
    }.getOrNull()

    private fun readInstagramWindow(): InstagramWindowRead {
        val root = runCatching { rootInActiveWindow }.getOrNull()
            ?: return InstagramWindowRead.EmptyOrNullInstagram
        val rootPkg = root.packageName?.toString()
        if (rootPkg != InstagramUiClassifier.INSTAGRAM_PACKAGE) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                root.recycle()
            }
            return if (rootPkg == null) {
                InstagramWindowRead.EmptyOrNullInstagram
            } else {
                InstagramWindowRead.NonInstagramPackage
            }
        }
        val snapshots = InstagramUiClassifier.extractSnapshots(root)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            root.recycle()
        }
        return if (snapshots.isEmpty()) {
            InstagramWindowRead.EmptyOrNullInstagram
        } else {
            InstagramWindowRead.Ready(snapshots)
        }
    }

    private fun isMeaningfulVerticalScroll(event: AccessibilityEvent): Boolean {
        val dy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            kotlin.math.abs(event.scrollDeltaY)
        } else {
            0
        }
        val fromChanged = event.fromIndex >= 0
        return dy >= 120 || (event.scrollY >= 0 && fromChanged)
    }

    private fun enterActiveInstagramScope() {
        lastInstagramActivityMs = System.currentTimeMillis()
        if (!isWatchingExitTransitions) {
            isWatchingExitTransitions = true
            runCatching {
                serviceInfo = serviceInfo?.apply {
                    packageNames = null
                    flags = computeRuntimeAccessibilityFlags(
                        baseFlags = flags,
                        islandSmartYieldEnabled = cachedSettings.islandSmartYieldEnabled,
                        notificationListenerEnabled = AccessibilityServiceStatus.isNotificationListenerEnabled(this@ReelPulseAccessibilityService),
                    )
                }
            }
        }
        restartScopeWatchdog()
        if (screenOffReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                        handleLeaveInstagram(System.currentTimeMillis())
                    }
                }
            }
            screenOffReceiver = receiver
            runCatching {
                registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            }
        }
    }

    private fun returnToIdleInstagramOnlyScope() {
        isWatchingExitTransitions = false
        cancelScopeWatchdog()
        unregisterScreenOffReceiver()
        runCatching {
            serviceInfo = serviceInfo?.apply {
                packageNames = arrayOf(InstagramUiClassifier.INSTAGRAM_PACKAGE)
                flags = computeRuntimeAccessibilityFlags(
                    baseFlags = flags,
                    islandSmartYieldEnabled = cachedSettings.islandSmartYieldEnabled,
                    notificationListenerEnabled = AccessibilityServiceStatus.isNotificationListenerEnabled(this@ReelPulseAccessibilityService),
                )
            }
        }
    }

    private fun applyRuntimeAccessibilityFlags(settings: QuotaSettings) {
        val listenerEnabled = AccessibilityServiceStatus.isNotificationListenerEnabled(this)
        runCatching {
            serviceInfo = serviceInfo?.apply {
                flags = computeRuntimeAccessibilityFlags(
                    baseFlags = flags,
                    islandSmartYieldEnabled = settings.islandSmartYieldEnabled,
                    notificationListenerEnabled = listenerEnabled,
                )
            }
        }
    }

    private fun restartScopeWatchdog() {
        cancelScopeWatchdog()
        val scheduledAtMs = lastInstagramActivityMs
        scopeWatchdogJob = serviceScope.launch {
            delay(SCOPE_WATCHDOG_TIMEOUT_MS)
            val nowMs = System.currentTimeMillis()
            if (isWatchingExitTransitions &&
                shouldExpireActiveScope(
                    lastInstagramEventMs = maxOf(lastInstagramActivityMs, scheduledAtMs),
                    nowMs = nowMs,
                    timeoutMs = SCOPE_WATCHDOG_TIMEOUT_MS,
                )
            ) {
                diagnosticsLog.record(ServiceDiagnosticsLog.EVT_SESSION_END, "scope_watchdog_30s")
                handleLeaveInstagram(nowMs)
            }
        }
    }

    private fun cancelScopeWatchdog() {
        scopeWatchdogJob?.cancel()
        scopeWatchdogJob = null
    }

    private fun unregisterScreenOffReceiver() {
        screenOffReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenOffReceiver = null
    }

    private fun handleLeaveInstagram(nowMs: Long) {
        cancelPendingDwell()
        cancelColdStartRetry()
        clearIslandState()
        sessionDismissedBySwipe = false
        sessionYieldedForOtherApp = false
        returnToIdleInstagramOnlyScope()
        if (::overlayController.isInitialized) {
            overlayController.clearAll()
        }
        if (::liveUpdatePublisher.isInitialized) {
            liveUpdatePublisher.cancel()
        }
        serviceScope.launch {
            eventMutex.withLock {
                leaveInstagramLocked(nowMs)
            }
        }
    }

    private suspend fun leaveInstagramLocked(nowMs: Long) {
        cancelPendingDwell()
        cancelColdStartRetry()
        clearIslandState()
        sessionDismissedBySwipe = false
        sessionYieldedForOtherApp = false
        returnToIdleInstagramOnlyScope()
        if (::overlayController.isInitialized) {
            overlayController.clearAll()
        }
        if (::liveUpdatePublisher.isInitialized) {
            liveUpdatePublisher.cancel()
        }
        val actions = detector.onLeaveInstagram(nowMs)
        if (actions.isNotEmpty()) {
            processActions(actions, cachedSettings)
        }
    }

    private suspend fun processActions(
        actions: List<ReelDetectorStateMachine.Action>,
        settings: QuotaSettings,
        commitElapsedMs: Long = 0L,
        commitTargetMs: Long = 0L,
    ) {
        for (action in actions) {
            when (action) {
                is ReelDetectorStateMachine.Action.ScheduleDwellCheck -> {
                    // Skip rapid cancel/reschedule churn when the same candidate Reel is already armed
                    if (dwellJob?.isActive == true && pendingDwellFingerprint == action.fingerprint) {
                        continue
                    }
                    cancelPendingDwell()
                    val scheduledAtMs = System.currentTimeMillis()
                    pendingDwellFingerprint = action.fingerprint
                    pendingDwellScheduledAtMs = scheduledAtMs
                    pendingDwellTargetMs = action.delayMs
                    diagnosticsLog.record(
                        ServiceDiagnosticsLog.EVT_DWELL_SCHEDULED,
                        "delay=${action.delayMs}ms",
                    )
                    dwellJob = serviceScope.launch {
                        delay(action.delayMs)
                        eventMutex.withLock {
                            val firedAt = System.currentTimeMillis()
                            val elapsedMs = (firedAt - scheduledAtMs).coerceAtLeast(0L)
                            val targetMs = action.delayMs
                            pendingDwellFingerprint = null
                            val followUps = detector.onDwellTimerFired(action.fingerprint, firedAt)
                            val latestSettings = repository.getResolvedSettings(firedAt)
                            cachedSettings = latestSettings
                            processActions(followUps, latestSettings, commitElapsedMs = elapsedMs, commitTargetMs = targetMs)
                        }
                    }
                }

                ReelDetectorStateMachine.Action.CancelDwellCheck -> {
                    if (dwellJob?.isActive == true) {
                        diagnosticsLog.record(ServiceDiagnosticsLog.EVT_DWELL_CANCELLED, "quick_skip_or_exit")
                    }
                    cancelPendingDwell()
                }

                is ReelDetectorStateMachine.Action.RecordCountedReel -> {
                    if (action.isNewSession || activeSessionId == null) {
                        activeSessionId = UUID.randomUUID().toString()
                        activeSessionReelCount = 0
                        activeSessionStartMs = action.observedAtMs
                        sessionDismissedBySwipe = false
                        sessionYieldedForOtherApp = false
                        diagnosticsLog.record(
                            ServiceDiagnosticsLog.EVT_SESSION_START,
                            "surface=${action.surfaceType.name}",
                        )
                    }
                    activeSessionReelCount += 1
                    val sessionId = activeSessionId ?: UUID.randomUUID().toString()
                    lastRecordedEventId = repository.recordCountedReel(
                        sessionId = sessionId,
                        surfaceType = action.surfaceType,
                        observedAtMs = action.observedAtMs,
                        initialDwellMs = action.initialDwellMs,
                    )
                    // Always invalidate cache on every committed Reel and immediately re-sync fresh state
                    invalidateQuotaCache("reel_committed")
                    val quota = repository.getCurrentQuotaState(action.observedAtMs)
                    cachedQuotaState = quota
                    lastQuotaSyncMs = System.currentTimeMillis()
                    rolloverTracker.checkAndAdvance(quota.logicalDay)
                    val lagSuffix = if (commitElapsedMs > commitTargetMs + 500L && commitTargetMs > 0L) {
                        " elapsed=${commitElapsedMs}ms target=${commitTargetMs}ms"
                    } else {
                        ""
                    }
                    diagnosticsLog.record(
                        ServiceDiagnosticsLog.EVT_DWELL_COMMIT,
                        "count=${quota.watchedCount} limit=${if (quota.isUncapped) "uncapped" else quota.effectiveLimit} surface=${action.surfaceType.name}$lagSuffix",
                    )
                    val trigger80 = QuotaPolicyEngine.shouldTrigger80PercentWarning(quota)
                    if (trigger80) {
                        repository.markWarning80Shown(quota.logicalDay)
                    }

                    if (quota.isBlocked) {
                        clearIslandState()
                        if (::liveUpdatePublisher.isInitialized) {
                            liveUpdatePublisher.cancel()
                        }
                        overlayController.showReelsBlockedOverlay(
                            watchedCount = quota.watchedCount,
                            effectiveLimit = quota.effectiveLimit,
                            snoozeUsedToday = quota.snoozeUsedToday,
                            resetTimeFormatted = String.format(java.util.Locale.US, "%02d:00", settings.resetHour),
                            onBackToDms = { performThrottledBack() },
                            onOpenApp = { launchMainActivity(openSnooze = false) },
                            onOpenSnooze = {
                                performThrottledBack()
                                launchMainActivity(openSnooze = true)
                            },
                            isDarkTheme = isDarkThemeActive(),
                        )
                    } else {
                        val effectiveMode = if (trigger80 && settings.islandMode == IslandMode.OFF) {
                            IslandMode.AUTO
                        } else {
                            settings.islandMode
                        }
                        syncIslandVisibilityInReels(
                            settings = settings.copy(islandMode = effectiveMode),
                            quota = quota,
                            nowMs = System.currentTimeMillis(),
                            isWarningTrigger = trigger80,
                            animateIncrement = true,
                            forceUpdate = true,
                        )
                    }
                }

                is ReelDetectorStateMachine.Action.FinalizeActiveReelDwell -> {
                    if (lastRecordedEventId > 0L) {
                        repository.updateReelDwell(lastRecordedEventId, action.totalDwellMs)
                        lastRecordedEventId = -1L
                    }
                }

                is ReelDetectorStateMachine.Action.CloseActiveSession -> {
                    activeSessionId?.let { id ->
                        repository.closeSession(id, action.endedAtMs)
                    }
                    diagnosticsLog.record(
                        ServiceDiagnosticsLog.EVT_SESSION_END,
                        "reels=$activeSessionReelCount",
                    )
                    activeSessionId = null
                    activeSessionReelCount = 0
                    activeSessionStartMs = 0L
                    lastRecordedEventId = -1L
                    sessionDismissedBySwipe = false
                    sessionYieldedForOtherApp = false
                    lastClassifyReason = null
                }
            }
        }
    }

    private fun syncIslandVisibilityInReels(
        settings: QuotaSettings,
        quota: DailyQuotaState,
        nowMs: Long,
        isWarningTrigger: Boolean,
        animateIncrement: Boolean,
        forceUpdate: Boolean,
    ) {
        val wm = getSystemService(WindowManager::class.java)
        val geometry = CutoutGeometryResolver.resolve(this, wm, settings.islandCalibration)
        val conflict = if (settings.islandSmartYieldEnabled) {
            DynamicIslandConflictDetector.detect(
                context = this,
                windows = runCatching { windows }.getOrNull(),
                geometry = geometry,
            )
        } else {
            IslandConflictStatus(hasOtherIsland = false)
        }

        if (!conflict.hasOtherIsland) {
            sessionYieldedForOtherApp = false
        }

        val nativePromoted = if (settings.islandMode == IslandMode.AUTO || settings.islandMode == IslandMode.NATIVE_LIVE_UPDATE) {
            ::liveUpdatePublisher.isInitialized && liveUpdatePublisher.canPostPromotedNotifications()
        } else {
            false
        }

        val out = islandStateMachine.onReelsUpdate(
            mode = if (isLandscapeActive()) IslandMode.OFF else settings.islandMode,
            nativePromoted = nativePromoted,
            isBlocked = quota.isBlocked,
            conflictActive = conflict.hasOtherIsland,
            dismissedBySwipe = sessionDismissedBySwipe,
            nowMs = nowMs,
        )

        if (out.tearDownOverlay) {
            overlayController.clearIsland()
            clearIslandState()
        }
        if (out.tearDownNative && ::liveUpdatePublisher.isInitialized) {
            liveUpdatePublisher.cancel()
        }
        if (out.state == IslandVisualState.YIELDED || out.state == IslandVisualState.HIDDEN) {
            return
        }
        if (!forceUpdate && !out.tearDownOverlay && !out.tearDownNative) return

        val sessionDuration = if (activeSessionStartMs > 0L) {
            (nowMs - activeSessionStartMs).coerceAtLeast(0L)
        } else {
            0L
        }

        val state = IslandOverlayState(
            watchedCount = quota.watchedCount,
            effectiveLimit = quota.effectiveLimit,
            level = quota.level,
            is80PercentWarning = isWarningTrigger,
            isUncapped = quota.isUncapped,
            baselineDayIndex = quota.baselineDayIndex,
            runningBaselineAvg = quota.runningBaselineAvg,
            taperWeekIndex = quota.taperWeekIndex,
            goalFloorLimit = quota.goalFloorLimit,
            sessionReelCount = activeSessionReelCount,
            sessionDurationMs = sessionDuration,
            hasOtherAppIsland = conflict.hasOtherIsland,
            calibration = settings.islandCalibration,
        )

        when {
            out.publishNative -> {
                if (::liveUpdatePublisher.isInitialized) {
                    liveUpdatePublisher.publishAndCheckPromoted(
                        watchedCount = state.watchedCount,
                        effectiveLimit = state.effectiveLimit,
                        level = state.level,
                        isWarning = state.is80PercentWarning,
                        isUncapped = state.isUncapped,
                        baselineDayIndex = state.baselineDayIndex,
                    )
                }
            }
            out.showOverlayPill || out.showExpandedCard -> {
                showInteractiveCutoutIsland(state, animateIncrement)
            }
        }
        islandActiveInReels = out.state != IslandVisualState.HIDDEN
        lastShownIslandCount = quota.watchedCount
        lastShownIslandMode = settings.islandMode
    }

    private fun showInteractiveCutoutIsland(
        state: IslandOverlayState,
        animateIncrement: Boolean,
    ) {
        overlayController.showCutoutIsland(
            state = state,
            animateIncrement = animateIncrement,
            persistentWhileInReels = true,
            onOpenAnalytics = { launchMainActivity(openSnooze = false, openAnalytics = true) },
            onExitReels = { performGlobalAction(GLOBAL_ACTION_BACK) },
            onSwipeDismiss = { wasYield ->
                islandStateMachine.onSwipeDismiss(wasYield)
                islandActiveInReels = false
                lastShownIslandCount = -1
                lastShownIslandMode = null
                if (wasYield) {
                    sessionYieldedForOtherApp = true
                } else {
                    sessionDismissedBySwipe = true
                }
            },
        )
    }

    private fun isDarkThemeActive(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun isLandscapeActive(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun performThrottledBack() {
        val now = System.currentTimeMillis()
        if ((now - lastBackActionMs) < 1_500L) return
        lastBackActionMs = now
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private suspend fun resolveCachedSettings(nowMs: Long): QuotaSettings {
        val currentDay = LogicalDayCalculator.logicalDayFor(nowMs, cachedSettings.resetHour)
        if (rolloverTracker.checkAndAdvance(currentDay)) {
            diagnosticsLog.record(ServiceDiagnosticsLog.EVT_DAY_ROLLOVER, "day=$currentDay")
            invalidateQuotaCache("day_rollover")
            val resolved = repository.reconcileDailyState(nowMs)
            cachedSettings = resolved
            return resolved
        }
        if (lastQuotaSyncMs == 0L || (nowMs - lastQuotaSyncMs) >= QUOTA_SYNC_INTERVAL_MS) {
            val resolved = repository.getResolvedSettings(nowMs)
            cachedSettings = resolved
            return resolved
        }
        return cachedSettings
    }

    private suspend fun resolveFreshQuotaState(nowMs: Long, settings: QuotaSettings): DailyQuotaState {
        val currentDay = LogicalDayCalculator.logicalDayFor(nowMs, settings.resetHour)
        val rolledOver = rolloverTracker.checkAndAdvance(currentDay)
        val cached = cachedQuotaState
        if (!rolledOver && cached != null && cached.logicalDay == currentDay && lastQuotaSyncMs > 0L && (nowMs - lastQuotaSyncMs) < QUOTA_SYNC_INTERVAL_MS) {
            return cached
        }
        if (rolledOver) {
            diagnosticsLog.record(ServiceDiagnosticsLog.EVT_DAY_ROLLOVER, "day=$currentDay")
            repository.reconcileDailyState(nowMs)
        }
        val fresh = repository.getCurrentQuotaState(nowMs)
        cachedQuotaState = fresh
        lastQuotaSyncMs = nowMs
        return fresh
    }

    private fun invalidateQuotaCache(reason: String) {
        cachedQuotaState = null
        lastQuotaSyncMs = 0L
        diagnosticsLog.record(ServiceDiagnosticsLog.EVT_CACHE_INVALIDATED, reason)
    }

    private fun clearIslandState() {
        islandStateMachine.onForceHide()
        islandActiveInReels = false
        lastShownIslandCount = -1
        lastShownIslandMode = null
    }

    private fun cancelPendingDwell() {
        dwellJob?.cancel()
        dwellJob = null
        pendingDwellFingerprint = null
        pendingDwellScheduledAtMs = 0L
        pendingDwellTargetMs = 0L
    }

    private fun cancelColdStartRetry() {
        coldStartRetryJob?.cancel()
        coldStartRetryJob = null
    }

    private fun updateDetectorDwellIfNeeded(dwellMs: Long) {
        if (dwellMs != currentDwellThresholdMs) {
            currentDwellThresholdMs = dwellMs
            detector.updateDwellThreshold(dwellMs)
        }
    }

    private fun launchMainActivity(openSnooze: Boolean, openAnalytics: Boolean = false) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (openSnooze) {
                putExtra(MainActivity.EXTRA_OPEN_SNOOZE, true)
            }
            if (openAnalytics) {
                putExtra(MainActivity.EXTRA_OPEN_ANALYTICS, true)
            }
        }
        startActivity(intent)
    }

    companion object {
        private const val QUOTA_SYNC_INTERVAL_MS = 10_000L
        const val SCOPE_WATCHDOG_TIMEOUT_MS = 30_000L

        @Volatile
        private var activeInstance: ReelPulseAccessibilityService? = null

        /**
         * Immediately asks Android to turn off this AccessibilityService so banking/UPI apps
         * see zero active Accessibility services without routing through System Settings.
         */
        fun requestDisableSelf(): Boolean {
            val instance = activeInstance ?: return false
            return runCatching {
                instance.returnToIdleInstagramOnlyScope()
                instance.disableSelf()
                activeInstance = null
                true
            }.getOrDefault(false)
        }

        /**
         * Shows the real cutout Dynamic Island pill via WindowManager while calibrating in-app.
         * Returns `true` if the Accessibility Service is actively bound and rendered the live pill.
         */
        fun showIslandCalibrationPreview(state: IslandOverlayState): Boolean {
            val instance = activeInstance ?: return false
            if (!instance::overlayController.isInitialized) return false
            instance.overlayController.showCalibrationPreview(state)
            return true
        }

        fun hideIslandCalibrationPreview() {
            val instance = activeInstance ?: return
            if (instance::overlayController.isInitialized) {
                instance.overlayController.hideCalibrationPreview()
            }
        }

        /**
         * Gates FLAG_RETRIEVE_INTERACTIVE_WINDOWS dynamically at runtime so it is ONLY enabled
         * when island smart yield is turned on without NotificationListenerService.
         */
        fun computeRuntimeAccessibilityFlags(
            baseFlags: Int,
            islandSmartYieldEnabled: Boolean,
            notificationListenerEnabled: Boolean,
        ): Int {
            val needInteractiveWindows = islandSmartYieldEnabled && !notificationListenerEnabled
            return if (needInteractiveWindows) {
                baseFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            } else {
                baseFlags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS.inv()
            }
        }

        /**
         * Pure check for the 30-second inactivity watchdog that restores Instagram-only scope.
         */
        fun shouldExpireActiveScope(
            lastInstagramEventMs: Long,
            nowMs: Long,
            timeoutMs: Long = SCOPE_WATCHDOG_TIMEOUT_MS,
        ): Boolean {
            if (lastInstagramEventMs <= 0L) return true
            return (nowMs - lastInstagramEventMs) >= timeoutMs
        }

        private val IGNORED_TRANSIENT_PACKAGES = setOf(
            "com.google.android.inputmethod.latin",
            "com.touchtype.swiftkey",
            "com.samsung.android.honeyboard",
            "com.baidu.input_oppo",
        )

        fun shouldTreatWindowChangeAsExit(
            eventPackage: String?,
            rootWindowPackage: String?,
            selfPackage: String = "com.reelpulse.app",
            eventClassName: String? = null,
        ): Boolean {
            if (eventPackage == null) return false
            if (eventPackage == InstagramUiClassifier.INSTAGRAM_PACKAGE) return false
            if (eventPackage == selfPackage) {
                return eventClassName?.endsWith("MainActivity") == true
            }
            if (eventPackage in IGNORED_TRANSIENT_PACKAGES || eventPackage.contains("inputmethod")) {
                return false
            }
            if (rootWindowPackage == InstagramUiClassifier.INSTAGRAM_PACKAGE) {
                return false
            }
            if (eventPackage == "com.android.systemui" && rootWindowPackage == null) {
                return false
            }
            return true
        }
    }
}
