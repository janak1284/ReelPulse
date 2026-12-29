package com.reelpulse.app.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Optional zero-PII notification observer used strictly to detect whether another app
 * (e.g. Spotify, Timer, Call, Ride/Delivery) currently holds the ColorOS Dynamic Island.
 * Never reads or stores notification text, senders, or titles.
 */
class LiveAlertObserverService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        ActiveLiveAlertRegistry.clear()
        runCatching {
            activeNotifications?.forEach { sbn -> syncNotification(sbn) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) {
            syncNotification(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) {
            ActiveLiveAlertRegistry.remove(sbn.key)
        }
    }

    override fun onListenerDisconnected() {
        ActiveLiveAlertRegistry.clear()
        super.onListenerDisconnected()
    }

    private fun syncNotification(sbn: StatusBarNotification) {
        if (ActiveLiveAlertRegistry.isExternalIslandCandidate(
                notification = sbn.notification,
                sourcePackage = sbn.packageName,
                selfPackage = packageName,
            )
        ) {
            ActiveLiveAlertRegistry.record(sbn.key, sbn.packageName)
        } else {
            ActiveLiveAlertRegistry.remove(sbn.key)
        }
    }
}
