package com.reelpulse.app.domain.detector

import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSurfaceType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelDetectorStateMachineTest {

    @Test
    fun quickSwipeUnderDwellThreshold_cancelsAndDoesNotCount() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1500L)

        val a1 = detector.onScreenObserved(true, true, "fp-1", ReelSurfaceType.REELS_TAB, 1_000L)
        assertEquals(listOf(ReelDetectorStateMachine.Action.ScheduleDwellCheck("fp-1", 1500L)), a1)

        // Swiped to fp-2 after only 600ms
        val a2 = detector.onScreenObserved(true, true, "fp-2", ReelSurfaceType.REELS_TAB, 1_600L)
        assertTrue(a2.contains(ReelDetectorStateMachine.Action.CancelDwellCheck))
        assertTrue(a2.contains(ReelDetectorStateMachine.Action.ScheduleDwellCheck("fp-2", 1500L)))

        // Stale timer firing for fp-1 produces nothing
        val stale = detector.onDwellTimerFired("fp-1", 2_500L)
        assertTrue(stale.isEmpty())
    }

    @Test
    fun dwellPastThreshold_countsOnceAndDeduplicatesBackScroll() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1500L)

        detector.onScreenObserved(true, true, "fp-1", ReelSurfaceType.REELS_TAB, 1_000L)
        val counted1 = detector.onDwellTimerFired("fp-1", 2_500L)
        assertEquals(1, counted1.size)
        val rec1 = counted1.first() as ReelDetectorStateMachine.Action.RecordCountedReel
        assertEquals("fp-1", rec1.fingerprint)
        assertTrue(rec1.isNewSession)

        // Move to fp-2 and count it
        val moveActions = detector.onScreenObserved(true, true, "fp-2", ReelSurfaceType.REELS_TAB, 5_000L)
        assertTrue(moveActions.any { it is ReelDetectorStateMachine.Action.FinalizeActiveReelDwell && it.totalDwellMs == 4_000L })

        val counted2 = detector.onDwellTimerFired("fp-2", 6_500L)
        val rec2 = counted2.first() as ReelDetectorStateMachine.Action.RecordCountedReel
        assertFalse(rec2.isNewSession)

        // Scroll back up to fp-1 in same session -> must NOT schedule another count
        val backScroll = detector.onScreenObserved(true, true, "fp-1", ReelSurfaceType.REELS_TAB, 8_000L)
        assertFalse(backScroll.any { it is ReelDetectorStateMachine.Action.ScheduleDwellCheck })
    }

    @Test
    fun leavingInstagram_closesSessionAndClearsSeenCache() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1500L)

        detector.onScreenObserved(true, true, "fp-1", ReelSurfaceType.DM_SHARED, 1_000L)
        detector.onDwellTimerFired("fp-1", 2_500L)

        val exitActions = detector.onLeaveInstagram(6_000L)
        assertTrue(exitActions.any { it is ReelDetectorStateMachine.Action.FinalizeActiveReelDwell && it.totalDwellMs == 5_000L })
        assertTrue(exitActions.any { it is ReelDetectorStateMachine.Action.CloseActiveSession && it.endedAtMs == 6_000L })

        // New Instagram visit starts a new session
        val reentry = detector.onScreenObserved(true, true, "fp-1", ReelSurfaceType.DM_SHARED, 10_000L)
        assertTrue(reentry.any { it is ReelDetectorStateMachine.Action.ScheduleDwellCheck })
    }

    @Test
    fun defaultDwellThreshold_alignsWithQuotaSettingsDefault1000Ms() {
        val detector = ReelDetectorStateMachine()
        assertEquals(QuotaSettings.DEFAULT_DWELL_THRESHOLD_MS, detector.dwellThresholdMs)
        assertEquals(1000L, detector.dwellThresholdMs)
    }

    @Test
    fun fallbackFingerprint_countsVerticalScrollTransitionsButDeduplicatesStationaryFrames() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1000L)

        // First empty-text Reel commits
        detector.onScreenObserved(true, true, "fallback_const", ReelSurfaceType.REELS_TAB, 1_000L, isFallbackFingerprint = true, scrollTransitionDetected = false)
        val c1 = detector.onDwellTimerFired("fallback_const", 2_000L)
        assertEquals(1, c1.size)

        // Stationary refresh (no scroll transition) must NOT re-schedule or double-count
        val stationary = detector.onScreenObserved(true, true, "fallback_const", ReelSurfaceType.REELS_TAB, 3_000L, isFallbackFingerprint = true, scrollTransitionDetected = false)
        assertTrue(stationary.none { it is ReelDetectorStateMachine.Action.ScheduleDwellCheck })

        // Genuine vertical scroll transition with identical fallback hash MUST schedule & count
        val next = detector.onScreenObserved(true, true, "fallback_const", ReelSurfaceType.REELS_TAB, 5_000L, isFallbackFingerprint = true, scrollTransitionDetected = true)
        val scheduled = next.filterIsInstance<ReelDetectorStateMachine.Action.ScheduleDwellCheck>().single()
        val c2 = detector.onDwellTimerFired(scheduled.fingerprint, 6_000L)
        assertEquals(1, c2.size)
    }

    @Test
    fun updateDwellThreshold_preservesPendingTimerAndSeenCache() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1000L)
        detector.onScreenObserved(true, true, "fp-stay", ReelSurfaceType.REELS_TAB, 1_000L)

        detector.updateDwellThreshold(1500L)
        assertEquals(1500L, detector.dwellThresholdMs)
        assertTrue(detector.hasPendingDwell())

        val committed = detector.onDwellTimerFired("fp-stay", 2_600L)
        assertEquals(1, committed.size)
    }

    @Test
    fun stationaryDwellCommit_coroutineTimerFiresWithZeroTrailingEvents() = runTest {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1000L)
        val committed = mutableListOf<ReelDetectorStateMachine.Action.RecordCountedReel>()

        val actions = detector.onScreenObserved(true, true, "fp-stationary", ReelSurfaceType.REELS_TAB, 0L)
        val sched = actions.filterIsInstance<ReelDetectorStateMachine.Action.ScheduleDwellCheck>().single()

        // Simulate service scheduling a cancellable coroutine dwell timer with zero further AccessibilityEvents
        launch {
            delay(sched.delayMs)
            detector.onDwellTimerFired(sched.fingerprint, sched.delayMs)
                .filterIsInstance<ReelDetectorStateMachine.Action.RecordCountedReel>()
                .let { committed.addAll(it) }
        }

        advanceTimeBy(999L)
        runCurrent()
        assertTrue(committed.isEmpty())

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, committed.size)
        assertEquals("fp-stationary", committed.first().fingerprint)
    }

    @Test
    fun flushPendingDwellIfDue_commitsOverdueCandidate() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1000L)
        detector.onScreenObserved(true, true, "fp-due", ReelSurfaceType.REELS_TAB, 1_000L)

        assertTrue(detector.flushPendingDwellIfDue(1_500L).isEmpty())
        val due = detector.flushPendingDwellIfDue(2_100L)
        assertEquals(1, due.size)
        assertTrue(due.first() is ReelDetectorStateMachine.Action.RecordCountedReel)
    }

    @Test
    fun singleReelDwell_capsAt120SecondsAndClampsNegativeClockJumps() {
        val detector = ReelDetectorStateMachine(dwellThresholdMs = 1_000L)
        detector.onScreenObserved(true, true, "fp-loop", ReelSurfaceType.REELS_TAB, 10_000L)
        detector.onDwellTimerFired("fp-loop", 11_000L)

        // Left looping on a table for 10 minutes -> capped at 120_000ms
        val exitCapped = detector.onLeaveInstagram(610_000L)
        val finalizedCapped = exitCapped.filterIsInstance<ReelDetectorStateMachine.Action.FinalizeActiveReelDwell>().single()
        assertEquals(ReelDetectorStateMachine.MAX_SINGLE_REEL_DWELL_MS, finalizedCapped.totalDwellMs)

        // Backward clock jump (nowMs < startedAt) -> clamped safely to dwellThresholdMs (>= 0), never negative
        detector.onScreenObserved(true, true, "fp-jump", ReelSurfaceType.REELS_TAB, 50_000L)
        val counted = detector.onDwellTimerFired("fp-jump", 51_000L)
            .filterIsInstance<ReelDetectorStateMachine.Action.RecordCountedReel>()
            .single()
        assertTrue(counted.initialDwellMs >= 1_000L)

        val exitBackward = detector.onLeaveInstagram(5_000L)
        val finalizedBackward = exitBackward.filterIsInstance<ReelDetectorStateMachine.Action.FinalizeActiveReelDwell>().single()
        assertEquals(1_000L, finalizedBackward.totalDwellMs)
        val closedBackward = exitBackward.filterIsInstance<ReelDetectorStateMachine.Action.CloseActiveSession>().single()
        assertTrue(closedBackward.endedAtMs >= 51_000L)
    }
}
