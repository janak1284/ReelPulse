package com.reelpulse.app.service

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.reelpulse.app.R
import com.reelpulse.app.domain.model.TrackingMode

data class BankingTileUiState(
    val tileState: Int,
    val label: String,
    val subtitle: String,
)

enum class BankingTileTapAction {
    DISABLE_SELF_AND_NOTIFY,
    OPEN_ACCESSIBILITY_SETTINGS,
    NO_OP_LITE_MODE,
}

/**
 * Pure testable state resolver for [BankingPauseTileService].
 */
object BankingPauseTileStateResolver {

    const val TILE_LABEL = "Pause ReelPulse"
    const val SUBTITLE_ACTIVE = "Tap to pause"
    const val SUBTITLE_BANKING_SAFE = "Banking-safe"
    const val SUBTITLE_LITE_MODE = "Lite mode"

    fun resolveDisplayState(
        isAccessibilityEnabled: Boolean,
        trackingMode: TrackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
    ): BankingTileUiState = when {
        trackingMode == TrackingMode.LITE_USAGE_STATS -> BankingTileUiState(
            tileState = Tile.STATE_INACTIVE,
            label = TILE_LABEL,
            subtitle = SUBTITLE_LITE_MODE,
        )
        isAccessibilityEnabled -> BankingTileUiState(
            tileState = Tile.STATE_ACTIVE,
            label = TILE_LABEL,
            subtitle = SUBTITLE_ACTIVE,
        )
        else -> BankingTileUiState(
            tileState = Tile.STATE_INACTIVE,
            label = TILE_LABEL,
            subtitle = SUBTITLE_BANKING_SAFE,
        )
    }

    fun resolveTapAction(
        isAccessibilityEnabled: Boolean,
        trackingMode: TrackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
    ): BankingTileTapAction = when {
        trackingMode == TrackingMode.LITE_USAGE_STATS -> BankingTileTapAction.NO_OP_LITE_MODE
        isAccessibilityEnabled -> BankingTileTapAction.DISABLE_SELF_AND_NOTIFY
        else -> BankingTileTapAction.OPEN_ACCESSIBILITY_SETTINGS
    }
}

/**
 * 1-Tap Quick Settings tile labeled "Pause ReelPulse" for banking/UPI app coexistence.
 * Calls [ReelPulseAccessibilityService.requestDisableSelf] immediately when tapped while active,
 * sets tile to STATE_INACTIVE ("Banking-safe"), and posts a silent dismissible notification
 * with a 1-tap action to re-enable Accessibility Settings afterwards.
 */
class BankingPauseTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val isEnabled = AccessibilityServiceStatus.isServiceEnabled(this)
        when (BankingPauseTileStateResolver.resolveTapAction(isEnabled)) {
            BankingTileTapAction.DISABLE_SELF_AND_NOTIFY -> {
                val disabledSelf = ReelPulseAccessibilityService.requestDisableSelf()
                qsTile?.let { tile ->
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = BankingPauseTileStateResolver.TILE_LABEL
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tile.subtitle = BankingPauseTileStateResolver.SUBTITLE_BANKING_SAFE
                    }
                    tile.updateTile()
                }
                postResumeNotification(this)
                if (!disabledSelf) {
                    Toast.makeText(
                        this,
                        "Service not running — open Accessibility Settings to toggle",
                        Toast.LENGTH_SHORT,
                    ).show()
                    openAccessibilitySettingsFromTile()
                }
            }
            BankingTileTapAction.OPEN_ACCESSIBILITY_SETTINGS -> {
                refreshTile(forceInactive = true)
                openAccessibilitySettingsFromTile()
            }
            BankingTileTapAction.NO_OP_LITE_MODE -> {
                refreshTile()
            }
        }
    }

    private fun refreshTile(forceInactive: Boolean = false) {
        val tile = qsTile ?: return
        val enabled = !forceInactive && AccessibilityServiceStatus.isServiceEnabled(this)
        val ui = BankingPauseTileStateResolver.resolveDisplayState(enabled)
        tile.state = ui.tileState
        tile.label = ui.label
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = ui.subtitle
        }
        tile.updateTile()
    }

    private fun openAccessibilitySettingsFromTile() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                REQUEST_CODE_REENABLE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            startActivityAndCollapseLegacy(intent)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun startActivityAndCollapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    companion object {
        const val CHANNEL_ID = "reelpulse_banking_pause"
        const val NOTIFICATION_ID = 4096
        private const val REQUEST_CODE_REENABLE = 4097

        /**
         * Posts a silent, dismissible local notification with a 1-tap action to reopen
         * Accessibility Settings once the user finishes banking / UPI payments.
         */
        fun postResumeNotification(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Banking Pause",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Silent reminder to resume ReelPulse after banking or UPI apps"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)

            val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_REENABLE,
                settingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_reelpulse_island)
                .setContentTitle("ReelPulse paused (Banking-safe)")
                .setContentText("Tap to re-enable Accessibility when done.")
                .setContentIntent(pendingIntent)
                .addAction(0, "Re-enable", pendingIntent)
                .setAutoCancel(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

            runCatching { nm.notify(NOTIFICATION_ID, notification) }
        }

        fun cancelResumeNotification(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.cancel(NOTIFICATION_ID) }
        }

        /**
         * Uses Android 13+ StatusBarManager.requestAddTileService for 1-tap tile addition.
         * Returns false on API < 33 so the UI can show a concise 1-line fallback instruction.
         */
        fun requestAddTile(
            context: Context,
            onResult: (Int) -> Unit = {},
        ): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
            val sbm = context.getSystemService(StatusBarManager::class.java) ?: return false
            return runCatching {
                sbm.requestAddTileService(
                    ComponentName(context, BankingPauseTileService::class.java),
                    BankingPauseTileStateResolver.TILE_LABEL,
                    Icon.createWithResource(context, R.drawable.ic_reelpulse_island),
                    context.mainExecutor,
                ) { resultCode ->
                    onResult(resultCode)
                }
                true
            }.getOrDefault(false)
        }
    }
}
