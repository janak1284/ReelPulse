package com.reelpulse.app.service

import com.reelpulse.app.domain.model.IslandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandStateMachineTest {

    @Test
    fun rapidShowYieldBlockHideTransitions_areDeterministic() {
        val fsm = IslandStateMachine()
        assertEquals(IslandVisualState.HIDDEN, fsm.state)
        assertEquals(IslandBackend.NONE, fsm.activeBackend)

        // Show cutout pill
        val shown = fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 1_000L,
        )
        assertEquals(IslandVisualState.COLLAPSED_PILL, shown.state)
        assertEquals(IslandBackend.CUTOUT_OVERLAY, shown.backend)
        assertTrue(shown.showOverlayPill)
        assertFalse(shown.tearDownOverlay)

        // Yield when another app island appears
        val yielded = fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = true,
            nowMs = 1_100L,
        )
        assertEquals(IslandVisualState.YIELDED, yielded.state)
        assertEquals(IslandBackend.NONE, yielded.backend)
        assertTrue(yielded.tearDownOverlay)

        // Recover immediately once conflict clears
        val recovered = fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 1_200L,
        )
        assertEquals(IslandVisualState.COLLAPSED_PILL, recovered.state)
        assertTrue(recovered.showOverlayPill)

        // Block preempts pill and requests overlay teardown
        val blocked = fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = true,
            conflictActive = false,
            nowMs = 1_300L,
        )
        assertEquals(IslandVisualState.BLOCKED, blocked.state)
        assertEquals(IslandBackend.NONE, blocked.backend)
        assertTrue(blocked.tearDownOverlay)
        assertTrue(blocked.showBlocker)

        // Force hide tears down both backends cleanly
        val hidden = fsm.onForceHide()
        assertEquals(IslandVisualState.HIDDEN, hidden.state)
        assertEquals(IslandBackend.NONE, hidden.backend)
        assertTrue(hidden.tearDownOverlay)
        assertTrue(hidden.tearDownNative)
    }

    @Test
    fun autoMode_applies1500msHysteresisWhenSwitchingBackends() {
        val fsm = IslandStateMachine(autoHysteresisMs = 1_500L)

        // Initial assignment picks native immediately (no active backend yet)
        val initial = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = true,
            isBlocked = false,
            conflictActive = false,
            nowMs = 10_000L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, initial.backend)
        assertTrue(initial.publishNative)

        // Flapping to non-promoted at t+0 starts hysteresis timer, keeps native
        val t0 = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 10_200L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, t0.backend)
        assertTrue(t0.publishNative)
        assertFalse(t0.tearDownNative)

        // Still under 1500ms -> stays on native
        val t1 = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 11_699L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, t1.backend)
        assertFalse(t1.showOverlayPill)

        // Revert before threshold -> resets hysteresis timer
        val reverted = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = true,
            isBlocked = false,
            conflictActive = false,
            nowMs = 11_700L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, reverted.backend)

        // Drop again -> needs a fresh 1500ms window
        val dropAgain = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 12_000L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, dropAgain.backend)

        val beforeThreshold = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 13_499L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, beforeThreshold.backend)

        // At >= 1500ms -> switches cleanly to overlay and tears down native
        val switched = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 13_500L,
        )
        assertEquals(IslandBackend.CUTOUT_OVERLAY, switched.backend)
        assertTrue(switched.tearDownNative)
        assertTrue(switched.showOverlayPill)

        // Switching back from overlay to native also waits 1500ms
        val backStart = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = true,
            isBlocked = false,
            conflictActive = false,
            nowMs = 14_000L,
        )
        assertEquals(IslandBackend.CUTOUT_OVERLAY, backStart.backend)
        assertFalse(backStart.tearDownOverlay)

        val backSwitched = fsm.onReelsUpdate(
            mode = IslandMode.AUTO,
            nativePromoted = true,
            isBlocked = false,
            conflictActive = false,
            nowMs = 15_500L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, backSwitched.backend)
        assertTrue(backSwitched.tearDownOverlay)
        assertTrue(backSwitched.publishNative)
    }

    @Test
    fun expandCollapseAndSwipeDismiss_behaveProperly() {
        val fsm = IslandStateMachine()

        // Expanding while hidden is a no-op
        val noopExpand = fsm.onExpand()
        assertEquals(IslandVisualState.HIDDEN, noopExpand.state)

        fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 1_000L,
        )

        val expanded = fsm.onExpand()
        assertEquals(IslandVisualState.EXPANDED_CARD, expanded.state)
        assertTrue(expanded.showExpandedCard)

        // Subsequent updates keep card expanded while in Reels
        val stayedExpanded = fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            nowMs = 2_000L,
        )
        assertEquals(IslandVisualState.EXPANDED_CARD, stayedExpanded.state)
        assertTrue(stayedExpanded.showExpandedCard)

        val collapsed = fsm.onCollapse()
        assertEquals(IslandVisualState.COLLAPSED_PILL, collapsed.state)
        assertTrue(collapsed.showOverlayPill)

        val swipeConflict = fsm.onSwipeDismiss(wasConflict = true)
        assertEquals(IslandVisualState.YIELDED, swipeConflict.state)
        assertEquals(IslandBackend.NONE, swipeConflict.backend)
        assertTrue(swipeConflict.tearDownOverlay)

        // Dismissed by swipe stays hidden even if conflict clears
        val stayedHidden = fsm.onReelsUpdate(
            mode = IslandMode.CUTOUT_ISLAND,
            nativePromoted = false,
            isBlocked = false,
            conflictActive = false,
            dismissedBySwipe = true,
            nowMs = 3_000L,
        )
        assertEquals(IslandVisualState.HIDDEN, stayedHidden.state)
        assertTrue(stayedHidden.tearDownOverlay)
        assertTrue(stayedHidden.tearDownNative)
    }

    @Test
    fun forceHideFromNativeAndExpanded_alwaysRequestsFullTeardown() {
        val fsm = IslandStateMachine()
        fsm.onReelsUpdate(
            mode = IslandMode.NATIVE_LIVE_UPDATE,
            nativePromoted = true,
            isBlocked = false,
            conflictActive = false,
            nowMs = 1_000L,
        )
        assertEquals(IslandBackend.NATIVE_LIVE_UPDATE, fsm.activeBackend)

        val off = fsm.onReelsUpdate(
            mode = IslandMode.OFF,
            nativePromoted = true,
            isBlocked = false,
            conflictActive = false,
            nowMs = 1_500L,
        )
        assertEquals(IslandVisualState.HIDDEN, off.state)
        assertTrue(off.tearDownOverlay)
        assertTrue(off.tearDownNative)
    }
}
