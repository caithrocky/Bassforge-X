package com.example.media

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.BassForgeApplication

/**
 * NotificationListenerService required by Android MediaSessionManager.getActiveSessions()
 * to discover external music player sessions (Spotify, YouTube Music, VLC, Poweramp, etc.).
 * Never reads or captures notification text outside MediaSession metadata.
 */
class BassForgeNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        val container = (applicationContext as? BassForgeApplication)?.container ?: return
        if (container.isAppOpened) {
            container.mediaSessionManager.refreshSessions()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val container = (applicationContext as? BassForgeApplication)?.container ?: return
        if (container.isAppOpened) {
            container.mediaSessionManager.refreshSessions()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val container = (applicationContext as? BassForgeApplication)?.container ?: return
        if (container.isAppOpened) {
            container.mediaSessionManager.refreshSessions()
        }
    }

    companion object {
        fun isPermissionGranted(context: Context): Boolean {
            val componentName = ComponentName(context, BassForgeNotificationListenerService::class.java)
            val enabledListeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            return enabledListeners.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == componentName
            }
        }
    }
}
