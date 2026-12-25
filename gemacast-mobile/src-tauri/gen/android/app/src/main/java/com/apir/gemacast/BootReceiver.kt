package com.apir.gemacast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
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

        // The system can deliver a queued BOOT_COMPLETED at the exact moment the
        // user launches the app for the first time after a reboot (a package in
        // the stopped state only receives boot broadcasts once it is un-stopped).
        // Wait briefly and skip the restore if MainActivity is already being
        // opened by the user — otherwise the restore intent carries
        // EXTRA_BOOT_RESTORE and its onResume calls moveTaskToBack(), which makes
        // the app appear to open and immediately vanish ("点不开/啥也没有").
        private const val USER_LAUNCH_GRACE_MS = 1500L
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Only a real reboot restores the background session. Never react to
        // MY_PACKAGE_REPLACED: the system delivers it when the process next
        // starts after an in-place update, while the user may be tapping the
        // launcher icon, and the restore would immediately hide their UI.
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Log.i("AudioGoBoot", "${intent.action} received, checking whether to restore background session")

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                if (MainActivity.hasInstance || MainActivity.isUiVisible) {
                    Log.i("AudioGoBoot", "boot restore skipped: app already launched by user")
                    return@postDelayed
                }

                synchronized(BootReceiver::class.java) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastRestoreElapsed < RESTORE_DEBOUNCE_MS) {
                        Log.i("AudioGoBoot", "boot restore duplicate ignored (${now - lastRestoreElapsed}ms)")
                        return@postDelayed
                    }
                    lastRestoreElapsed = now
                }

                // If the app is already alive (for example when testing the receiver),
                // use the same warm path as the Quick Settings tile instead of stacking
                // another Activity instance on top.
                val portFile = File(appContext.cacheDir, ".ipc_port")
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
                        return@postDelayed
                    }
                }

                val launch = Intent(appContext, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_TILE_START
                    putExtra(MainActivity.EXTRA_START_IN_BACKGROUND, true)
                    putExtra(MainActivity.EXTRA_BOOT_RESTORE, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                }

                try {
                    appContext.startActivity(launch)
                    Log.i("AudioGoBoot", "boot restore: background activity started")
                } catch (e: Exception) {
                    Log.e("AudioGoBoot", "boot restore launch failed: $e")
                }
            } finally {
                pendingResult.finish()
            }
        }, USER_LAUNCH_GRACE_MS)
    }
}