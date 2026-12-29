package com.reelpulse.app.domain.detector

import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSurfaceType

/**
 * Pure state machine for accurate Reel counting:
 * - Requires a configurable dwell threshold (default [QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS] = 1,000ms)
 *   before counting a Reel view.
 * - Deduplicates back-scrolls within the same session using a bounded in-memory LRU set.
 * - Applies a transition safety cap when a Reel only yields a fallback/structural fingerprint:
 *   genuine vertical scroll transitions still count instead of freezing the counter indefinitely.
 * - Splits sessions when the user leaves Reels/Instagram for > 90 seconds.
 * - Emits dwell finalization events so average watch duration stays accurate.
 */
class ReelDetectorStateMachine(
    dwellThresholdMs: Long = QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS,
    private val sessionGapMs: Long = 90_000L,
    private val maxSessionFingerprintCache: Int = 60,
) {
    sealed interface Action {
        data class ScheduleDwellCheck(val fingerprint: String, val delayMs: Long) : Action
        data object CancelDwellCheck : Action
        data class RecordCountedReel(
            val fingerprint: String,
            val surfaceType: ReelSurfaceType,
            val observedAtMs: Long,
            val initialDwellMs: Long,
            val isNewSession: Boolean,
        ) : Action
        data class FinalizeActiveReelDwell(val totalDwellMs: Long) : Action
        data class CloseActiveSession(val endedAtMs: Long) : Action
    }

    var dwellThresholdMs: Long = dwellThresholdMs.coerceAtLeast(100L)
        private set

    private var pendingFingerprint: String? = null
    private var pendingSurfaceType: ReelSurfaceType = ReelSurfaceType.UNKNOWN
    private var pendingEnteredAtMs: Long = 0L

    private var activeCountedFingerprint: String? = null
    private var activeCountedAtMs: Long = 0L
    private var lastReelsActivityMs: Long? = null
    private var sessionActive: Boolean = false
    private var fallbackTransitionSeq: Long = 0L

    private val seenInSession = LinkedHashSet<String>()

    /**
     * Updates the dwell threshold in place without discarding session deduplication
     * or canceling an active candidate Reel's dwell timer.
     */
    fun updateDwellThreshold(newDwellThresholdMs: Long) {
        dwellThresholdMs = newDwellThresholdMs.coerceAtLeast(100L)
    }

    fun hasPendingDwell(): Boolean = pendingFingerprint != null

    /**
     * Commits any pending candidate Reel whose dwell window has already elapsed,
     * providing a safety net alongside the primary coroutine dwell timer.
     */
    fun flushPendingDwellIfDue(nowMs: Long): List<Action> {
        val pending = pendingFingerprint ?: return emptyList()
        return if ((nowMs - pendingEnteredAtMs) >= dwellThresholdMs) {
            onDwellTimerFired(pending, nowMs)
        } else {
            emptyList()
        }
    }

    fun onScreenObserved(
        inInstagram: Boolean,
        inReelsViewer: Boolean,
        reelFingerprint: String?,
        surfaceType: ReelSurfaceType,
        nowMs: Long,
        isFallbackFingerprint: Boolean = false,
        scrollTransitionDetected: Boolean = false,
    ): List<Action> {
        if (!inInstagram || !inReelsViewer || reelFingerprint.isNullOrBlank()) {
            return leaveReels(nowMs, closeSessionImmediately = !inInstagram)
        }

        val actions = mutableListOf<Action>()

        // Check if session timed out while user was elsewhere in Instagram or screen off
        val lastActive = lastReelsActivityMs
        if (sessionActive && lastActive != null && nowMs > lastActive && (nowMs - lastActive) > sessionGapMs) {
            actions += finalizeActiveDwellIfAny(nowMs)
            actions += Action.CloseActiveSession(endedAtMs = lastActive.coerceAtLeast(0L))
            resetSessionMemory()
        }
        lastReelsActivityMs = if (lastActive != null && nowMs < lastActive) lastActive else nowMs.coerceAtLeast(0L)

        val effectiveFingerprint = if (
            isFallbackFingerprint &&
            scrollTransitionDetected &&
            (reelFingerprint == activeCountedFingerprint || seenInSession.contains(reelFingerprint))
        ) {
            fallbackTransitionSeq += 1L
            "${reelFingerprint}#t$fallbackTransitionSeq"
        } else {
            reelFingerprint
        }

        // Same Reel still on screen -> keep existing dwell timer or active watch running
        if (effectiveFingerprint == pendingFingerprint || effectiveFingerprint == activeCountedFingerprint) {
            // If pending dwell already exceeded threshold before coroutine fired, commit now
            if (effectiveFingerprint == pendingFingerprint && (nowMs - pendingEnteredAtMs) >= dwellThresholdMs) {
                actions += onDwellTimerFired(effectiveFingerprint, nowMs)
            }
            return actions
        }

        // Moved to a different Reel -> finalize dwell on previously counted Reel if any
        actions += finalizeActiveDwellIfAny(nowMs)

        // Cancel any uncounted dwell timer for a quickly skipped Reel
        if (pendingFingerprint != null) {
            actions += Action.CancelDwellCheck
            pendingFingerprint = null
        }

        // Back-scroll deduplication: already counted in this session
        if (seenInSession.contains(effectiveFingerprint)) {
            return actions
        }

        pendingFingerprint = effectiveFingerprint
        pendingSurfaceType = surfaceType
        pendingEnteredAtMs = nowMs
        actions += Action.ScheduleDwellCheck(fingerprint = effectiveFingerprint, delayMs = dwellThresholdMs)
        return actions
    }

    fun onDwellTimerFired(fingerprint: String, nowMs: Long): List<Action> {
        if (fingerprint != pendingFingerprint) return emptyList()

        val enteredAt = pendingEnteredAtMs
        val surface = pendingSurfaceType
        pendingFingerprint = null

        if (seenInSession.contains(fingerprint)) {
            return emptyList()
        }

        val isNewSession = !sessionActive
        sessionActive = true
        lastReelsActivityMs = nowMs
        activeCountedFingerprint = fingerprint
        activeCountedAtMs = enteredAt
        recordSeenFingerprint(fingerprint)

        val initialDwell = (nowMs - enteredAt).coerceIn(dwellThresholdMs, MAX_SINGLE_REEL_DWELL_MS)
        return listOf(
            Action.RecordCountedReel(
                fingerprint = fingerprint,
                surfaceType = surface,
                observedAtMs = enteredAt,
                initialDwellMs = initialDwell,
                isNewSession = isNewSession,
            )
        )
    }

    fun onLeaveInstagram(nowMs: Long): List<Action> =
        leaveReels(nowMs, closeSessionImmediately = true)

    private fun leaveReels(nowMs: Long, closeSessionImmediately: Boolean): List<Action> {
        val actions = mutableListOf<Action>()
        if (pendingFingerprint != null) {
            actions += Action.CancelDwellCheck
            pendingFingerprint = null
        }
        actions += finalizeActiveDwellIfAny(nowMs)
        val safeEndMs = maxOf(nowMs, lastReelsActivityMs ?: nowMs).coerceAtLeast(0L)
        if (closeSessionImmediately && sessionActive) {
            actions += Action.CloseActiveSession(endedAtMs = safeEndMs)
            resetSessionMemory()
        } else if (sessionActive) {
            lastReelsActivityMs = safeEndMs
        }
        return actions
    }

    private fun finalizeActiveDwellIfAny(nowMs: Long): List<Action> {
        val active = activeCountedFingerprint ?: return emptyList()
        val startedAt = activeCountedAtMs
        activeCountedFingerprint = null
        val dwell = (nowMs - startedAt).coerceIn(dwellThresholdMs, MAX_SINGLE_REEL_DWELL_MS)
        return listOf(Action.FinalizeActiveReelDwell(totalDwellMs = dwell))
    }

    private fun recordSeenFingerprint(fingerprint: String) {
        if (seenInSession.size >= maxSessionFingerprintCache) {
            val oldest = seenInSession.firstOrNull()
            if (oldest != null) seenInSession.remove(oldest)
        }
        seenInSession.add(fingerprint)
    }

    private fun resetSessionMemory() {
        sessionActive = false
        activeCountedFingerprint = null
        lastReelsActivityMs = null
        fallbackTransitionSeq = 0L
        seenInSession.clear()
    }

    companion object {
        const val MAX_SINGLE_REEL_DWELL_MS = 120_000L
    }
}
