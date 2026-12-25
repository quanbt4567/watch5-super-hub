package com.watch5.hub

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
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

        @Volatile var instance: MusicNotificationListener? = null
        @Volatile var isConnected: Boolean = false

        /**
         * Requests Android / HyperOS to rebind this NotificationListenerService
         * (critical after OTA APK updates where MIUI/HyperOS leaves listeners unbound!).
         */
        fun ensureBound(context: Context) {
            if (isConnected && instance != null) return
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val cn = ComponentName(context.applicationContext, MusicNotificationListener::class.java)
                    requestRebind(cn)
                }
            } catch (e: Exception) {
                WatchHubEngine.addLog("Loi requestRebind Listener: ${e.message}")
            }
        }

        /**
         * Actively scans current Android status-bar notifications for Google Maps navigation
         * and syncs immediately into WatchHubEngine.
         * Returns a status message for UI toast feedback (or null if rebind was just triggered).
         */
        fun syncFromGoogleMapsNow(context: Context): Pair<Boolean, String> {
            val svc = instance
            if (svc == null || !isConnected) {
                ensureBound(context)
                return false to "Đang kết nối lại dịch vụ đọc thông báo Google Maps..."
            }
            return try {
                val active = svc.activeNotifications ?: emptyArray()
                val mapsRecords = active.filter { it.packageName == PKG_GOOGLE_MAPS }
                if (mapsRecords.isEmpty()) {
                    return false to "Chưa thấy thông báo dẫn đường từ Google Maps (hãy bấm Bắt đầu dẫn đường & bật Thông báo cho Maps)."
                }
                for (sbn in mapsRecords) {
                    val parsed = svc.extractMapsNav(sbn)
                    if (parsed != null) {
                        WatchHubEngine.onGoogleMapsNotificationUpdate(
                            parsed.instruction,
                            parsed.detail,
                            parsed.etaSub
                        )
                        return true to "Đã đồng bộ Google Maps: ${parsed.instruction}"
                    }
                }
                false to "Google Maps có thông báo nhưng chưa phải chế độ dẫn đường."
            } catch (e: Exception) {
                false to "Lỗi đồng bộ Google Maps: ${e.message}"
            }
        }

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
            //   title = "" or "200 m" or "Rẽ phải vào đường A"
            //   text  = "Đi về hướng Tây Bắc" or "Rẽ phải vào đường A"
            //   subText = "10 giờ 41 phút · 706 km · Dự kiến 17:51"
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
        instance = this
        isConnected = true
        WatchHubEngine.addLog("NotificationListener da ket noi!")
        Watch5BridgeService.onListenerConnected()
        // If Google Maps navigation is already running when Hub connects, sync immediately!
        try {
            activeNotifications?.forEach { sbn ->
                if (sbn.packageName == PKG_GOOGLE_MAPS) {
                    handleMapsNotificationPosted(sbn)
                }
            }
        } catch (_: Exception) {}
        WatchHubEngine.notifyChanged()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        if (instance === this) instance = null
        Watch5BridgeService.onListenerDisconnected()
        WatchHubEngine.notifyChanged()
    }

    override fun onDestroy() {
        isConnected = false
        if (instance === this) instance = null
        super.onDestroy()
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
        if (sbn.packageName == PKG_GOOGLE_MAPS && (sbn.isOngoing || sbn.notification?.category == Notification.CATEGORY_NAVIGATION)) {
            WatchHubEngine.onGoogleMapsNavigationStopped()
        }
    }

    internal fun extractMapsNav(sbn: StatusBarNotification): ParsedMapsNav? {
        val notif = sbn.notification ?: return null
        val extras = notif.extras ?: return null
        val isOngoing = sbn.isOngoing ||
            (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            notif.category == Notification.CATEGORY_NAVIGATION
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        return parseGoogleMapsExtras(title, text, subText, bigText, isOngoing)
    }

    private fun handleMapsNotificationPosted(sbn: StatusBarNotification) {
        if (!WatchHubEngine.gmapsLiveSyncEnabled) return
        val parsed = extractMapsNav(sbn) ?: return
        WatchHubEngine.onGoogleMapsNotificationUpdate(parsed.instruction, parsed.detail, parsed.etaSub)
    }

    override fun onBind(intent: Intent?): IBinder? {
        return super.onBind(intent)
    }
}
