package com.apir.gemacast

import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException

internal data class AutoMicDemandTarget(
    val pcId: String,
    /** Configured PC address (IP literal) used as a loopback-safe fallback identity check. */
    val host: String = "",
)

internal data class AutoMicDemandBeacon(
    val inUse: Boolean,
    val deviceId: String,
    val epoch: Long,
    val seq: Long,
)

/**
 * Owns the UDP beacon listener used by automatic phone -> PC microphone mode.
 *
 * Keeping the socket, thread, duplicate-packet filter and shutdown ownership in
 * one object avoids the old service-level pairing of a raw thread + volatile
 * socket where an old stop/re-arm could close the replacement listener. All
 * state transitions stay on the service main handler via [onDemand].
 */
internal class AutoMicDemandListener(
    private val port: Int,
    private val isArmed: () -> Boolean,
    private val target: () -> AutoMicDemandTarget?,
    private val onDemand: (inUse: Boolean, remoteHost: String?) -> Unit,
) {
    companion object {
        private const val TAG = "GemaCastMic"

        /** Parse one UDP payload; malformed packets return null and are ignored. */
        internal fun parseBeacon(text: String): AutoMicDemandBeacon? {
            val json = try {
                JSONObject(text)
            } catch (_: Exception) {
                return null
            }
            if (json.optString("type") != "micDemand") return null
            return AutoMicDemandBeacon(
                inUse = json.optBoolean("in_use", false),
                deviceId = json.optString("device_id", "").trim(),
                epoch = json.optLong("epoch", 0L),
                seq = json.optLong("seq", 0L),
            )
        }

        /**
         * Once paired, only the paired PC may wake the microphone. A missing or
         * blank device_id must never bypass this check.
         *
         * If the configured PC IP matches the packet source and the beacon
         * carries a normal `PC_...` identity, accept it even when the stored
         * pcId is stale (for example after a hot reconnect or a native PC
         * identity refresh). The phone still connects to the configured host
         * and the microphone TCP session remains token-authenticated.
         */
        internal fun acceptsTarget(
            beacon: AutoMicDemandBeacon,
            target: AutoMicDemandTarget,
            remoteHost: String? = null,
        ): Boolean {
            if (target.pcId.isBlank() || beacon.deviceId == target.pcId) return true
            return !remoteHost.isNullOrBlank() &&
                target.host.isNotBlank() &&
                remoteHost == target.host &&
                beacon.deviceId.startsWith("PC_")
        }
    }

    private val filter = AutoMicBeaconFilter()
    @Volatile private var listenerThread: Thread? = null
    @Volatile private var listenerSocket: DatagramSocket? = null
    @Volatile var lastAcceptedBeaconAtMs: Long = 0L
        private set
    @Volatile private var lastInUse: Boolean? = null
    private var lastDropLogAtMs: Long = 0L

    val isRunning: Boolean
        get() {
            val thread = listenerThread
            val socket = listenerSocket
            return thread?.isAlive == true && socket != null && !socket.isClosed
        }

    /** Rebind the UDP socket without waiting for the app process to restart. */
    fun restart(reason: String) {
        Log.w(TAG, "Restarting auto microphone listener: $reason")
        stop()
        lastDropLogAtMs = 0L
        ensureRunning()
    }

    fun ensureRunning() {
        val existingThread = listenerThread
        val existingSocket = listenerSocket
        if (existingThread?.isAlive == true && existingSocket != null && !existingSocket.isClosed) return
        // A listener can die if its socket is closed by an old stop/re-arm race.
        // Drop the stale references before binding a replacement socket.
        if (existingSocket != null && listenerSocket === existingSocket) {
            try { existingSocket.close() } catch (_: Exception) {}
            listenerSocket = null
        }
        listenerThread = null
        // Capture the UDP port outside the DatagramSocket.apply block: inside
        // apply, an unqualified `port` resolves to DatagramSocket.getPort(),
        // which is -1 before bind().
        val listenPort = port
        val thread = Thread({
            var boundSocket: DatagramSocket? = null
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), listenPort))
                    soTimeout = 1000
                }
                boundSocket = socket
                listenerSocket = socket
                lastAcceptedBeaconAtMs = SystemClock.elapsedRealtime()
                lastInUse = null
                lastDropLogAtMs = 0L
                Log.i(TAG, "Auto microphone listening on UDP $listenPort")
                val buffer = ByteArray(2048)
                while (isArmed() && listenerSocket === socket && !socket.isClosed) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    } catch (_: SocketException) {
                        break
                    }
                    val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    val beacon = parseBeacon(text) ?: continue
                    val activeTarget = target() ?: continue
                    val remoteHost = packet.address?.hostAddress?.takeIf { it.isNotBlank() }
                    if (!acceptsTarget(beacon, activeTarget, remoteHost)) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastDropLogAtMs >= 5_000L) {
                            lastDropLogAtMs = now
                            Log.w(
                                TAG,
                                "Ignored micDemand from $remoteHost: device=${beacon.deviceId.take(32)} " +
                                    "target=${activeTarget.pcId.take(32)} host=${activeTarget.host}",
                            )
                        }
                        continue
                    }
                    if (!filter.accept(beacon.epoch, beacon.seq)) continue
                    lastAcceptedBeaconAtMs = SystemClock.elapsedRealtime()
                    if (lastInUse != beacon.inUse) {
                        lastInUse = beacon.inUse
                        Log.i(
                            TAG,
                            "Mic demand beacon in_use=${beacon.inUse} from ${remoteHost ?: "?"} " +
                                "epoch=${beacon.epoch} seq=${beacon.seq}",
                        )
                    }
                    onDemand(beacon.inUse, remoteHost)
                }
            } catch (error: Exception) {
                Log.w(TAG, "Auto microphone listener stopped", error)
            } finally {
                val owned = boundSocket
                if (owned != null) {
                    try { owned.close() } catch (_: Exception) {}
                    // Never close the replacement listener's socket if a quick
                    // disarm/re-arm already installed a new one.
                    if (listenerSocket === owned) listenerSocket = null
                }
                if (listenerThread === Thread.currentThread()) listenerThread = null
            }
        }, "GemaCast-AutoMicUdp")
        thread.isDaemon = true
        listenerThread = thread
        thread.start()
    }

    fun stop() {
        val thread = listenerThread
        listenerThread = null
        val socket = listenerSocket
        listenerSocket = null
        try { socket?.close() } catch (_: Exception) {}
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(250) } catch (_: InterruptedException) {}
        }
    }
}