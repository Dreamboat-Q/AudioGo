package com.apir.gemacast

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings toggle, the same one-tap affordance audio-share has.
 *
 * Tap when idle: bring the app forward so it can connect — the app owns the
 * PC-choice and pairing flows, and a tile cannot invent a target on its own.
 * Tap while streaming: send the same Disconnect the notification uses, which
 * Rust acknowledges, so the stream really stops rather than just quieting down.
 */
class AudioGoTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (GemaCastService.isRunning) {
            startService(Intent(this, GemaCastService::class.java).apply {
                action = "USER_DISCONNECT"
            })
            updateTile()
            return
        }

        // Opening the app is the only way to pick a PC; unlock first when the
        // device is locked, since a background activity start would be dropped.
        if (isLocked) {
            unlockAndRun { openApp() }
        } else {
            openApp()
        }
    }

    private fun openApp() {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14 removed the Intent overload: a tile may only collapse
            // the shade through a PendingIntent.
            val pending = PendingIntent.getActivity(
                this,
                0,
                launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launch)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val active = GemaCastService.isRunning
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "AudioGo"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "正在传输" else "未连接"
        }
        // A tile icon must be a flat 24dp single-colour drawable. The adaptive
        // launcher icon has no bitmap at that size, so the system drew nothing
        // but its background — the solid square from the field report.
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.updateTile()
    }
}
