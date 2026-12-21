package com.watch5.hub

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class Watch5TileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        WatchHubEngine.init(this)
        if (WatchHubEngine.isServiceRunning) {
            stopService(Intent(this, Watch5BridgeService::class.java))
        } else {
            val i = Intent(this, Watch5BridgeService::class.java).apply {
                action = Watch5BridgeService.ACTION_START
            }
            ContextCompat.startForegroundService(this, i)
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        tile.state = if (WatchHubEngine.isServiceRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Redmi Watch Hub"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = if (WatchHubEngine.isServiceRunning) WatchHubEngine.mode.label else "Tat"
        }
        tile.updateTile()
    }
}
