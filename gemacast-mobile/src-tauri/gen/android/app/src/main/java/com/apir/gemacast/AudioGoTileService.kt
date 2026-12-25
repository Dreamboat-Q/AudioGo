package com.apir.gemacast

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings toggle, matching audio-share's background behaviour.
 *
 * Tap while streaming: send the same Disconnect the notification uses, which
 * Rust acknowledges, so the stream really stops rather than just quieting down.
 * Tap while idle: start the last paired computer without bringing the full UI
 * forward. Cold starts launch MainActivity behind the current task so Tauri and
 * the WebView can initialise and auto-connect; warm processes just tell the
 * native playback service to reconnect, leaving the existing task untouched.
 */
class AudioGoTileService : TileService() {
    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        private var pendingProcessKill: Runnable? = null
        private var lastColdStartAt = 0L
        private const val COLD_START_COALESCE_MS = 800L

        /** Elapsed-realtime of the latest user tile tap; lets the service try to claim the mic FGS type. */
        @Volatile
        var lastUserInteractionAt = 0L
            private set

        /** Cancel the post-stop teardown if the user starts AudioGo again right away. */
        fun cancelPendingProcessKill() {
            pendingProcessKill?.let(mainHandler::removeCallbacks)
            pendingProcessKill = null
        }

        private fun scheduleProcessKill() {
            cancelPendingProcessKill()
            val runnable = Runnable {
                pendingProcessKill = null
                android.util.Log.i("AudioGoTile", "tile stop settled: exiting background process")
                android.os.Process.killProcess(android.os.Process.myPid())
            }
            pendingProcessKill = runnable
            // USER_DISCONNECT tears Rust + the notification down in <1s. If the
            // process (and its live WebView) stayed around, the idle auto-reconnect
            // path could dial the PC again a few seconds later; exiting guarantees
            // "off" really stays off. The next tile tap cold-starts in the
            // background again.
            mainHandler.postDelayed(runnable, 1500)
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        lastUserInteractionAt = android.os.SystemClock.elapsedRealtime()
        val running = GemaCastService.isRunning
        val portFile = java.io.File(cacheDir, ".ipc_port")
        android.util.Log.i(
            "AudioGoTile",
            "onClick running=$running hasInstance=${MainActivity.hasInstance} " +
                "port=${portFile.exists()} locked=$isLocked"
        )
        if (running) {
            startService(Intent(this, GemaCastService::class.java).apply {
                action = "USER_DISCONNECT"
            })
            scheduleProcessKill()
            updateTile()
            return
        }

        cancelPendingProcessKill()
        // Work even on the lock screen: the cold path launches behind the
        // current task, so no foreground activity or keyguard prompt is shown.
        startInBackground()
    }

    private fun startInBackground() {
        // A live Activity already owns the Tauri runtime and WebView. Send a
        // local IPC command instead of launching another intent, so a
        // backgrounded app does not pop to the foreground.
        val portFile = java.io.File(cacheDir, ".ipc_port")
        if (MainActivity.hasInstance && portFile.exists()) {
            android.util.Log.i("AudioGoTile", "warm start: sending TILE_START over IPC")
            sendIpcCommand(portFile.readText().trim())
            return
        }

        // HyperOS delivers one tile click to every bound tile instance at
        // once (~3 callbacks within 20 ms). Without coalescing, each call
        // cancels the previous PendingIntent (cancelReason 32) and nothing
        // launches. Let only the first callback in a short burst start.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastColdStartAt < COLD_START_COALESCE_MS) {
            android.util.Log.i("AudioGoTile", "cold start coalesced (duplicate tile callback)")
            return
        }
        lastColdStartAt = now
        val launch = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_TILE_START
            putExtra(MainActivity.EXTRA_START_IN_BACKGROUND, true)
            // ActivityStarter only honours launchTaskBehind with NEW_DOCUMENT,
            // and MainActivity must not be singleTask (checked in the manifest).
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14 removed the Intent overload. Launch behind the current
            // (shade/launcher) task so the cold Tauri bootstrap stays invisible;
            // the media notification is the only UI the user should see.
            val activityOptions = ActivityOptions.makeTaskLaunchBehind()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                // targetSdk 35+ strips a PendingIntent's background-launch
                // privilege unless the creator opts in explicitly. The
                // sender-side mode is rejected here and belongs to SystemUI.
                activityOptions.setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
            }
            val pending = PendingIntent.getActivity(
                this,
                1001,
                launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                activityOptions.toBundle()
            )
            // Send without startActivityAndCollapse: that API always collapses
            // the shade before the behind-task activity can start, which made
            // the panel flash shut and reopen just to connect. The creator-side
            // BAL opt-in above plus the user's tile tap allow the background
            // activity start while leaving Quick Settings open (audio-share
            // keeps its panel open because its tile starts the service directly).
            android.util.Log.i("AudioGoTile", "cold start: send behind without collapsing shade")
            try {
                pending.send()
            } catch (e: PendingIntent.CanceledException) {
                android.util.Log.w("AudioGoTile", "cold start PendingIntent canceled: ${e.message}")
            }
            // Some ROMs refuse background activity starts from a tile even
            // with the BAL opt-in. Fall back to the API that always launches
            // (and collapses the shade) if the hidden MainActivity did not come
            // up; without this a blocked send would leave the tile dead.
            mainHandler.postDelayed({
                if (!MainActivity.hasInstance) {
                    android.util.Log.w(
                        "AudioGoTile",
                        "cold start send did not reach MainActivity; falling back to startActivityAndCollapse"
                    )
                    try {
                        startActivityAndCollapse(pending)
                    } catch (e: Exception) {
                        android.util.Log.w("AudioGoTile", "cold start fallback failed: ${e.message}")
                    }
                }
            }, 1200)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launch)
        }
    }

    private fun sendIpcCommand(portText: String) {
        val port = portText.toIntOrNull() ?: return
        Thread {
            for (attempt in 0 until 6) {
                if (GemaCastService.isRunning) break
                try {
                    java.net.DatagramSocket().use { socket ->
                        val data = "TILE_START".toByteArray()
                        socket.send(
                            java.net.DatagramPacket(
                                data,
                                data.size,
                                java.net.InetAddress.getByName("127.0.0.1"),
                                port
                            )
                        )
                        android.util.Log.i(
                            "AudioGoTile",
                            "warm start: TILE_START sent to IPC port=$port attempt=$attempt"
                        )
                    }
                } catch (_: Exception) {
                }
                try {
                    Thread.sleep(350)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.start()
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
