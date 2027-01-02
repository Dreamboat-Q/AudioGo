package com.apir.gemacast

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * One localhost-UDP retry loop shared by the tile and notification entry points.
 *
 * Rust writes .ipc_port before the WebView registers its JS command listener, so
 * the first TILE_START can arrive before anyone is listening. Retrying every
 * 120 ms (instead of the old copy-pasted 350/400/500 ms loops) keeps the same
 * total timeout while cutting the worst-case resume delay by about a second.
 */
object LocalIpc {
    const val POLL_INTERVAL_MS = 120L

    fun replayTileStart(
        context: Context,
        logTag: String,
        threadName: String,
        timeoutMs: Long,
        isDone: () -> Boolean,
    ) {
        Thread({
            val startedAt = SystemClock.elapsedRealtime()
            val deadline = startedAt + timeoutMs
            var sent = 0
            var portErrorLogged = false
            while (!isDone()) {
                val portFile = File(context.cacheDir, ".ipc_port")
                val port = if (portFile.exists()) {
                    portFile.readText().trim().toIntOrNull()
                } else {
                    null
                }
                if (port != null && port in 1..65535) {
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
                        }
                        sent++
                    } catch (e: Exception) {
                        if (!portErrorLogged) {
                            portErrorLogged = true
                            Log.w(logTag, "local IPC send failed port=$port error=${e.message}")
                        }
                    }
                }
                if (isDone()) break
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0L) break
                try {
                    Thread.sleep(minOf(POLL_INTERVAL_MS, remaining))
                } catch (_: InterruptedException) {
                    break
                }
            }
            Log.i(
                logTag,
                "$threadName local IPC finished sent=$sent elapsedMs=${SystemClock.elapsedRealtime() - startedAt} done=${isDone()}"
            )
        }, threadName).apply {
            isDaemon = true
            start()
        }
    }
}
