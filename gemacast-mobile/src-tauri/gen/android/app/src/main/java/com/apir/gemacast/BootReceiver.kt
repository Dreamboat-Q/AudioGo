package com.apir.gemacast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Restores the background playback session after a reboot.
 *
 * AudioGo's media session, notification and glasses' double-tap handling live in
 * GemaCastService, which is only started after Tauri/WebView boots. Without this
 * receiver a reboot leaves no active media player, so the glasses' KEYCODE_MEDIA_PLAY
 * is dropped by the system ("internal active player is null").
 */
class BootReceiver : BroadcastReceiver() {
    companion object {
        // BOOT_COMPLETED can arrive twice in some ROM/test flows; one restore
        // is enough to bring the media session back.
        @Volatile private var lastRestoreElapsed: Long = 0L
        private const val RESTORE_DEBOUNCE_MS = 3000L
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        Log.i("AudioGoBoot", "${intent.action} received, restoring background session")

        synchronized(BootReceiver::class.java) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastRestoreElapsed < RESTORE_DEBOUNCE_MS) {
                Log.i("AudioGoBoot", "boot restore duplicate ignored (${now - lastRestoreElapsed}ms)")
                return
            }
            lastRestoreElapsed = now
        }

        // If the app is already alive (for example when testing the receiver),
        // use the same warm path as the Quick Settings tile instead of stacking
        // another Activity instance on top.
        val portFile = File(context.cacheDir, ".ipc_port")
        if (MainActivity.hasInstance && portFile.exists()) {
            val port = portFile.readText().trim().toIntOrNull()
            if (port != null && port in 1..65535) {
                Thread {
                    try {
                        DatagramSocket().use { socket ->
                            val data = "TILE_START".toByteArray()
                            socket.send(
                                DatagramPacket(
                                    data,
                                    data.size,
                                    InetAddress.getByName("127.0.0.1"),
                                    port
                                )
                            )
                            Log.i("AudioGoBoot", "warm boot restore: TILE_START sent port=$port")
                        }
                    } catch (e: Exception) {
                        Log.w("AudioGoBoot", "warm boot restore IPC failed: $e")
                    }
                }.start()
                return
            }
        }

        val launch = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_TILE_START
            putExtra(MainActivity.EXTRA_START_IN_BACKGROUND, true)
            putExtra(MainActivity.EXTRA_BOOT_RESTORE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
        }

        try {
            context.startActivity(launch)
            Log.i("AudioGoBoot", "boot restore: background activity started")
        } catch (e: Exception) {
            Log.e("AudioGoBoot", "boot restore launch failed: $e")
        }
    }
}