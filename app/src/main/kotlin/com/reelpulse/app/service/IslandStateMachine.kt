package com.reelpulse.app.service

import com.reelpulse.app.domain.model.IslandMode

enum class IslandVisualState {
    HIDDEN,
    COLLAPSED_PILL,
    EXPANDED_CARD,
    YIELDED,
    BLOCKED,
}

enum class IslandBackend {
    NONE,
    CUTOUT_OVERLAY,
    NATIVE_LIVE_UPDATE,
}

data class IslandMachineOutput(
    val state: IslandVisualState,
    val backend: IslandBackend,
    val tearDownOverlay: Boolean = false,
    val tearDownNative: Boolean = false,
    val showBlocker: Boolean = false,
    val showOverlayPill: Boolean = false,
    val showExpandedCard: Boolean = false,
    val publishNative: Boolean = false,
)

/**
 * Pure Kotlin finite state machine governing the Dynamic Island & Reels Blocker.
 * Guarantees deterministic teardown on exit/screen-off/disableSelf and a 1.5-second
 * hysteresis debounce when switching backends in [IslandMode.AUTO].
 */
class IslandStateMachine(
    private val autoHysteresisMs: Long = AUTO_HYSTERESIS_MS,
) {
    var state: IslandVisualState = IslandVisualState.HIDDEN
        private set

    var activeBackend: IslandBackend = IslandBackend.NONE
        private set

    private var pendingAutoBackend: IslandBackend? = null
    private var pendingAutoSinceMs: Long = 0L

    fun onReelsUpdate(
        mode: IslandMode,
        nativePromoted: Boolean,
        isBlocked: Boolean,
        conflictActive: Boolean,
        dismissedBySwipe: Boolean = false,
        nowMs: Long,
    ): IslandMachineOutput {
        // Hard block always preempts every island state
        if (isBlocked) {
            clearPendingHysteresis()
            val wasShowingOverlay = activeBackend == IslandBackend.CUTOUT_OVERLAY ||
                state == IslandVisualState.COLLAPSED_PILL ||
                state == IslandVisualState.EXPANDED_CARD
            val wasShowingNative = activeBackend == IslandBackend.NATIVE_LIVE_UPDATE
            state = IslandVisualState.BLOCKED
            activeBackend = IslandBackend.NONE
            return IslandMachineOutput(
                state = state,
                backend = activeBackend,
                tearDownOverlay = wasShowingOverlay,
                tearDownNative = wasShowingNative,
                showBlocker = true,
            )
        }

        if (mode == IslandMode.OFF || dismissedBySwipe) {
            return onForceHide()
        }

        if (conflictActive) {
            clearPendingHysteresis()
            val tearOverlay = activeBackend == IslandBackend.CUTOUT_OVERLAY ||
                state == IslandVisualState.COLLAPSED_PILL ||
                state == IslandVisualState.EXPANDED_CARD
            val tearNative = activeBackend == IslandBackend.NATIVE_LIVE_UPDATE
            state = IslandVisualState.YIELDED
            activeBackend = IslandBackend.NONE
            return IslandMachineOutput(
                state = state,
                backend = activeBackend,
                tearDownOverlay = tearOverlay,
                tearDownNative = tearNative,
            )
        }

        val desiredBackend = when (mode) {
            IslandMode.CUTOUT_ISLAND -> IslandBackend.CUTOUT_OVERLAY
            IslandMode.NATIVE_LIVE_UPDATE -> IslandBackend.NATIVE_LIVE_UPDATE
            IslandMode.AUTO -> if (nativePromoted) IslandBackend.NATIVE_LIVE_UPDATE else IslandBackend.CUTOUT_OVERLAY
            IslandMode.OFF -> IslandBackend.NONE
        }

        val resolvedBackend = if (mode == IslandMode.AUTO && activeBackend != IslandBackend.NONE && desiredBackend != activeBackend) {
            if (pendingAutoBackend != desiredBackend) {
                pendingAutoBackend = desiredBackend
                pendingAutoSinceMs = nowMs
                activeBackend
            } else if ((nowMs - pendingAutoSinceMs) >= autoHysteresisMs) {
                clearPendingHysteresis()
                desiredBackend
            } else {
                activeBackend
            }
        } else {
            clearPendingHysteresis()
            desiredBackend
        }

        val previousBackend = activeBackend
        activeBackend = resolvedBackend

        val nextVisualState = when {
            resolvedBackend == IslandBackend.CUTOUT_OVERLAY && state == IslandVisualState.EXPANDED_CARD ->
                IslandVisualState.EXPANDED_CARD
            resolvedBackend != IslandBackend.NONE -> IslandVisualState.COLLAPSED_PILL
            else -> IslandVisualState.HIDDEN
        }
        state = nextVisualState

        return IslandMachineOutput(
            state = state,
            backend = activeBackend,
            tearDownOverlay = previousBackend == IslandBackend.CUTOUT_OVERLAY && resolvedBackend != IslandBackend.CUTOUT_OVERLAY,
            tearDownNative = previousBackend == IslandBackend.NATIVE_LIVE_UPDATE && resolvedBackend != IslandBackend.NATIVE_LIVE_UPDATE,
            showOverlayPill = resolvedBackend == IslandBackend.CUTOUT_OVERLAY && nextVisualState == IslandVisualState.COLLAPSED_PILL,
            showExpandedCard = resolvedBackend == IslandBackend.CUTOUT_OVERLAY && nextVisualState == IslandVisualState.EXPANDED_CARD,
            publishNative = resolvedBackend == IslandBackend.NATIVE_LIVE_UPDATE,
        )
    }

    fun onExpand(): IslandMachineOutput {
        if (state != IslandVisualState.COLLAPSED_PILL || activeBackend != IslandBackend.CUTOUT_OVERLAY) {
            return IslandMachineOutput(state = state, backend = activeBackend)
        }
        state = IslandVisualState.EXPANDED_CARD
        return IslandMachineOutput(
            state = state,
            backend = activeBackend,
            showExpandedCard = true,
        )
    }

    fun onCollapse(): IslandMachineOutput {
        if (state != IslandVisualState.EXPANDED_CARD) {
            return IslandMachineOutput(state = state, backend = activeBackend)
        }
        state = IslandVisualState.COLLAPSED_PILL
        return IslandMachineOutput(
            state = state,
            backend = activeBackend,
            showOverlayPill = activeBackend == IslandBackend.CUTOUT_OVERLAY,
        )
    }

    fun onSwipeDismiss(wasConflict: Boolean): IslandMachineOutput {
        clearPendingHysteresis()
        val tearOverlay = activeBackend == IslandBackend.CUTOUT_OVERLAY ||
            state == IslandVisualState.COLLAPSED_PILL ||
            state == IslandVisualState.EXPANDED_CARD
        val tearNative = activeBackend == IslandBackend.NATIVE_LIVE_UPDATE
        activeBackend = IslandBackend.NONE
        state = if (wasConflict) IslandVisualState.YIELDED else IslandVisualState.HIDDEN
        return IslandMachineOutput(
            state = state,
            backend = activeBackend,
            tearDownOverlay = tearOverlay,
            tearDownNative = tearNative,
        )
    }

    /**
     * Immediately transitions to [IslandVisualState.HIDDEN] and requests teardown of
     * both overlay windows and native Live Update notifications.
     */
    fun onForceHide(): IslandMachineOutput {
        clearPendingHysteresis()
        state = IslandVisualState.HIDDEN
        activeBackend = IslandBackend.NONE
        return IslandMachineOutput(
            state = IslandVisualState.HIDDEN,
            backend = IslandBackend.NONE,
            tearDownOverlay = true,
            tearDownNative = true,
        )
    }

    fun reset() {
        clearPendingHysteresis()
        state = IslandVisualState.HIDDEN
        activeBackend = IslandBackend.NONE
    }

    private fun clearPendingHysteresis() {
        pendingAutoBackend = null
        pendingAutoSinceMs = 0L
    }

    companion object {
        const val AUTO_HYSTERESIS_MS = 1_500L
    }
}
