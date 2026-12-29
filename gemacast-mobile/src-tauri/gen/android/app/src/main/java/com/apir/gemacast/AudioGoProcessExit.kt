package com.apir.gemacast

import android.os.Handler
import android.os.Looper

/**
 * Exits the background process shortly after an explicit "stop" gesture
 * (tile stop or swiping the media player card away) has torn the stream down.
 *
 * USER_DISCONNECT/USER_DISMISS stops Rust and removes the notification in
 * well under a second, but a surviving WebView still runs the idle
 * auto-reconnect path and can dial the PC again a few seconds later. Exiting
 * the process guarantees "off" stays off. Cancelling on a new foreground launch
 * or tile start keeps an immediate reopen responsive.
 */
object AudioGoProcessExit {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private const val EXIT_DELAY_MS = 1500L

    fun cancel() {
        pending?.let(mainHandler::removeCallbacks)
        pending = null
    }

    fun schedule(reason: String) {
        cancel()
        val runnable = Runnable {
            pending = null
            android.util.Log.i("AudioGoExit", "$reason settled: exiting background process")
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        pending = runnable
        mainHandler.postDelayed(runnable, EXIT_DELAY_MS)
    }
}
