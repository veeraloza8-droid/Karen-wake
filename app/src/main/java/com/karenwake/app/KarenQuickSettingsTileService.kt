package com.karenwake.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings control for Karen Wake.
 * Starting microphone capture is delegated to MainActivity so the foreground
 * service is created while the app has a visible activity.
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
            syncTile()
            return
        }

        // A TileService is not a visible Activity. Android restricts starting a
        // microphone foreground service from this background context. Launch
        // MainActivity from this explicit tile tap; the Activity starts the
        // service once it is visible.
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_START_FROM_TILE, true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                31,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launch)
        }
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
