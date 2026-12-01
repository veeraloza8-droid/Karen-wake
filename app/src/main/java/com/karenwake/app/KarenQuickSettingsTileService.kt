package com.karenwake.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Quick Settings control for starting/stopping Karen's microphone foreground service.
 * A tile tap is an explicit user action; it does not grant permission to launch
 * another app's activity later when a wake phrase is detected.
 */
class KarenQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = getSharedPreferences(WakeListenerService.PREFS, MODE_PRIVATE)
        val state = prefs.getString("state", "stopped") ?: "stopped"

        if (state in ACTIVE_STATES) {
            stopService(Intent(this, WakeListenerService::class.java))
            prefs.edit()
                .putString("state", "stopped")
                .putString("message", "Karen Wake is stopped")
                .apply()
        } else {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Open Karen Wake and grant microphone permission first.", Toast.LENGTH_LONG).show()
                syncTile()
                return
            }

            try {
                val intent = Intent(this, WakeListenerService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Could not start Karen. Open the app and try again.", Toast.LENGTH_LONG).show()
            }
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val prefs = getSharedPreferences(WakeListenerService.PREFS, MODE_PRIVATE)
        val state = prefs.getString("state", "stopped") ?: "stopped"
        val active = state in ACTIVE_STATES
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Karen"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Listening control" else "Start listening"
        }
        tile.contentDescription = if (active) "Stop Karen Wake" else "Start Karen Wake"
        tile.updateTile()
    }

    companion object {
        private val ACTIVE_STATES = setOf("starting", "downloading", "listening", "recovering", "activated")
    }
}
