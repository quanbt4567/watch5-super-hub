package com.watch5.hub

import android.media.session.MediaSessionManager
import android.os.IBinder
import android.service.notification.NotificationListenerService

class MusicNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        Watch5BridgeService.onListenerConnected()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Watch5BridgeService.onListenerDisconnected()
    }

    override fun onBind(intent: android.content.Intent?): IBinder? {
        return super.onBind(intent)
    }
}