package com.watch5.hub

import android.app.Notification
import android.content.Intent
import android.os.IBinder
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class ParsedMapsNav(
    val instruction: String,
    val detail: String,
    val etaSub: String
)

class MusicNotificationListener : NotificationListenerService() {

    companion object {
        const val PKG_GOOGLE_MAPS = "com.google.android.apps.maps"

        /**
         * Parses Google Maps ongoing turn-by-turn notification extras (supports Vietnamese & English).
         * Returns null if the notification is not an active navigation turn card (e.g. review prompt / promo).
         */
        fun parseGoogleMapsExtras(
            title: String?,
            text: String?,
            subText: String?,
            bigText: String?,
            isOngoing: Boolean
        ): ParsedMapsNav? {
            if (!isOngoing) return null
            val t = title?.trim().orEmpty()
            val body = (bigText?.trim().orEmpty().ifBlank { text?.trim().orEmpty() })
            val sub = subText?.trim().orEmpty()
            if (t.isBlank() && body.isBlank()) return null

            // Ignore non-navigation ongoing notifications (like "Downloading offline map")
            val combined = "$t $body $sub".lowercase()
            if (combined.contains("offline map") || combined.contains("bản đồ ngoại tuyến") ||
                combined.contains("tải xuống") || combined.contains("downloading")
            ) {
                return null
            }

            // Typical Google Maps notification:
            //   title = "200 m" or "Rẽ phải vào đường A"
            //   text  = "Rẽ phải vào đường A" or "200 m • Nguyễn Văn Linh"
            //   subText = "12 phút • 4,2 km • 07:15"
            val instruction = when {
                t.isNotBlank() && body.isNotBlank() && !body.equals(t, ignoreCase = true) -> "$t — $body"
                t.isNotBlank() -> t
                else -> body
            }.replace(Regex("\\s+"), " ").trim().take(120)

            val detail = body.ifBlank { t }.replace(Regex("\\s+"), " ").trim().take(160)
            val eta = sub.replace(Regex("\\s+"), " ").trim().take(80)
            return ParsedMapsNav(instruction, detail, eta)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Watch5BridgeService.onListenerConnected()
        // If Google Maps navigation is already running when Hub connects, sync immediately!
        try {
            activeNotifications?.forEach { sbn ->
                if (sbn.packageName == PKG_GOOGLE_MAPS) {
                    handleMapsNotificationPosted(sbn)
                }
            }
        } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Watch5BridgeService.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        if (sbn.packageName == PKG_GOOGLE_MAPS) {
            handleMapsNotificationPosted(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (sbn == null) return
        if (sbn.packageName == PKG_GOOGLE_MAPS && sbn.isOngoing) {
            WatchHubEngine.onGoogleMapsNavigationStopped()
        }
    }

    private fun handleMapsNotificationPosted(sbn: StatusBarNotification) {
        if (!WatchHubEngine.gmapsLiveSyncEnabled) return
        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return
        val isOngoing = sbn.isOngoing || (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        val parsed = parseGoogleMapsExtras(title, text, subText, bigText, isOngoing) ?: return
        WatchHubEngine.onGoogleMapsNotificationUpdate(parsed.instruction, parsed.detail, parsed.etaSub)
    }

    override fun onBind(intent: Intent?): IBinder? {
        return super.onBind(intent)
    }
}
