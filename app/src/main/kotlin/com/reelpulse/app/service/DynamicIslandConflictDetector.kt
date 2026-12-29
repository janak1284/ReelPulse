package com.reelpulse.app.service

import android.app.Notification
import android.content.Context
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.ConcurrentHashMap

data class IslandConflictStatus(
    val hasOtherIsland: Boolean,
    val reason: String? = null,
)

/**
 * Thread-safe, zero-PII in-memory registry updated only by [LiveAlertObserverService]
 * when external apps post ongoing Live Alerts / Media / Call / Promoted notifications.
 */
object ActiveLiveAlertRegistry {
    private val activeKeys = ConcurrentHashMap<String, String>()

    fun record(key: String, packageName: String) {
        activeKeys[key] = packageName
    }

    fun remove(key: String) {
        activeKeys.remove(key)
    }

    fun clear() {
        activeKeys.clear()
    }

    fun hasExternalAlert(): Boolean = activeKeys.isNotEmpty()

    fun isExternalIslandCandidate(
        notification: Notification,
        sourcePackage: String,
        selfPackage: String,
    ): Boolean {
        if (sourcePackage == selfPackage || sourcePackage == "com.instagram.android") return false
        val extras = notification.extras
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (!isOngoing) return false

        val promotedFlag = if (Build.VERSION.SDK_INT >= 36) {
            Notification.FLAG_PROMOTED_ONGOING
        } else {
            0x40000
        }
        if ((notification.flags and promotedFlag) != 0) return true

        val category = notification.category
        if (category == Notification.CATEGORY_CALL ||
            category == Notification.CATEGORY_NAVIGATION ||
            category == Notification.CATEGORY_PROGRESS
        ) {
            return true
        }

        val hasMediaToken = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
        val usesChronometer = extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) == true
        val hasProgress = (extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0) > 0
        return hasMediaToken || usesChronometer || hasProgress
    }
}

/**
 * Event-driven conflict detector checking whether another app is already rendering a
 * ColorOS Fluid Cloud / Android Live Update / Call / Media capsule at the top punch-hole.
 */
object DynamicIslandConflictDetector {

    fun detect(
        context: Context,
        windows: List<AccessibilityWindowInfo>?,
        geometry: CutoutIslandGeometry,
    ): IslandConflictStatus {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val inCall = audioManager != null && (
            audioManager.mode == AudioManager.MODE_IN_CALL ||
                audioManager.mode == AudioManager.MODE_IN_COMMUNICATION ||
                audioManager.mode == AudioManager.MODE_RINGTONE
            )
        val externalNotifAlert = ActiveLiveAlertRegistry.hasExternalAlert()

        val systemCapsuleWindow = hasActiveSystemCapsuleWindow(
            windows = windows,
            screenWidthPx = geometry.screenWidthPx,
            statusBarBottomPx = geometry.statusBarHeightPx.coerceAtLeast(geometry.cutoutBottomPx),
            cutoutWidthPx = (geometry.cutoutRightPx - geometry.cutoutLeftPx).coerceAtLeast(0),
            cutoutCenterX = geometry.islandCenterX,
        )

        return evaluateConflict(
            inCall = inCall,
            externalLiveAlertActive = externalNotifAlert,
            systemCapsuleWindowActive = systemCapsuleWindow,
        )
    }

    fun evaluateConflict(
        inCall: Boolean,
        externalLiveAlertActive: Boolean,
        systemCapsuleWindowActive: Boolean,
        @Suppress("UNUSED_PARAMETER") musicActive: Boolean = false,
    ): IslandConflictStatus = when {
        inCall -> IslandConflictStatus(hasOtherIsland = true, reason = "Ongoing call")
        externalLiveAlertActive -> IslandConflictStatus(hasOtherIsland = true, reason = "Active Live Alert")
        systemCapsuleWindowActive -> IslandConflictStatus(hasOtherIsland = true, reason = "SystemUI capsule")
        else -> IslandConflictStatus(hasOtherIsland = false, reason = null)
    }

    private fun hasActiveSystemCapsuleWindow(
        windows: List<AccessibilityWindowInfo>?,
        screenWidthPx: Int,
        statusBarBottomPx: Int,
        cutoutWidthPx: Int,
        cutoutCenterX: Int,
    ): Boolean {
        if (windows.isNullOrEmpty() || statusBarBottomPx <= 0 || screenWidthPx <= 0) return false
        val bounds = Rect()
        val minCapsuleWidth = (cutoutWidthPx + 120).coerceAtLeast(180)
        val maxCapsuleWidth = (screenWidthPx * 0.72f).toInt()
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            window.getBoundsInScreen(bounds)
            val width = bounds.width()
            val height = bounds.height()
            val spansCutoutCenter = bounds.left < cutoutCenterX && bounds.right > cutoutCenterX
            // An expanded/active SystemUI capsule centered across the cutout (ignores corner privacy dots).
            if (spansCutoutCenter &&
                bounds.top >= 0 &&
                bounds.bottom <= statusBarBottomPx + 48 &&
                width in minCapsuleWidth..maxCapsuleWidth &&
                height in 24..statusBarBottomPx + 24
            ) {
                return true
            }
        }
        return false
    }
}
