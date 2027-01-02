package com.apir.gemacast

import android.os.Handler
import android.os.Looper

/**
 * Exits the background process shortly after the user explicitly swipes the
 * media player card away while the screen is on. Tile stop and screen-off
 * system cleanup keep the process alive; they only disconnect/ignore.
 *
 * A surviving WebView still runs the idle auto-reconnect path and can dial the
 * PC again a few seconds later, so an explicit screen-on card dismissal exits
 * the process to guarantee "off" stays off. Cancelling on a new foreground
 * launch or tile start keeps an immediate reopen responsive.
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
