package com.apir.gemacast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AutoMicDemandListenerTest {
    @Test
    fun pairedTargetRejectsOtherOrMissingDeviceIds() {
        val target = AutoMicDemandTarget(pcId = "pc-123")
        assertTrue(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "pc-123", 1, 1), target))
        assertFalse(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "pc-999", 1, 1), target))
        assertFalse(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "", 1, 1), target))
    }

    @Test
    fun unpairedTargetAcceptsAnyBeacon() {
        val target = AutoMicDemandTarget(pcId = "")
        assertTrue(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(true, "", 1, 1), target))
        assertTrue(AutoMicDemandListener.acceptsTarget(AutoMicDemandBeacon(false, "any", 2, 9), target))
    }

    @Test
    fun configuredHostPcIdCanRecoverFromStaleTargetOnlyFromThatHost() {
        val target = AutoMicDemandTarget(pcId = "PC_stale", host = "192.168.0.45")
        val freshPc = AutoMicDemandBeacon(true, "PC_fresh", 1, 1)
        assertTrue(AutoMicDemandListener.acceptsTarget(freshPc, target, remoteHost = "192.168.0.45"))
        assertFalse(AutoMicDemandListener.acceptsTarget(freshPc, target, remoteHost = "192.168.0.99"))
        assertFalse(AutoMicDemandListener.acceptsTarget(freshPc, target))
        assertFalse(
            AutoMicDemandListener.acceptsTarget(
                AutoMicDemandBeacon(true, "not-a-pc", 1, 1),
                target,
                remoteHost = "192.168.0.45",
            ),
        )
    }

    @Test
    fun listenerRestartRebindsSocketAndStillDeliversBeacons() {
        val port = DatagramSocket(0).use { it.localPort }
        val received = CountDownLatch(1)
        val listener = AutoMicDemandListener(
            port = port,
            isArmed = { true },
            target = { AutoMicDemandTarget("pc-123") },
            onDemand = { _, _ -> received.countDown() },
        )
        val payload = """{"type":"micDemand","in_use":true,"device_id":"pc-123","epoch":8,"seq":1}"""
            .toByteArray(Charsets.UTF_8)
        try {
            listener.ensureRunning()
            listener.restart("test watchdog")
            val bindDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (!listener.isRunning && System.nanoTime() < bindDeadline) {
                Thread.sleep(10)
            }
            assertTrue("restarted listener must be running", listener.isRunning)
            DatagramSocket().use { sender ->
                val address = InetAddress.getByName("127.0.0.1")
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (!received.await(40, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline) {
                    sender.send(DatagramPacket(payload, payload.size, address, port))
                }
            }
            assertTrue("restarted listener must keep receiving beacons", received.await(1, TimeUnit.SECONDS))
        } finally {
            listener.stop()
        }
    }

    @Test
    fun listenerActuallyBindsAndDeliversDemandBeacon() {
        val port = DatagramSocket(0).use { it.localPort }
        val received = CountDownLatch(1)
        val inUse = AtomicReference<Boolean?>(null)
        val listener = AutoMicDemandListener(
            port = port,
            isArmed = { true },
            target = { AutoMicDemandTarget("pc-123") },
            onDemand = { value, _ ->
                inUse.set(value)
                received.countDown()
            },
        )
        val payload = """{"type":"micDemand","in_use":true,"device_id":"pc-123","epoch":7,"seq":1}"""
            .toByteArray(Charsets.UTF_8)
        try {
            listener.ensureRunning()
            DatagramSocket().use { sender ->
                val address = InetAddress.getByName("127.0.0.1")
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (!received.await(40, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline) {
                    sender.send(DatagramPacket(payload, payload.size, address, port))
                }
            }
            assertTrue("listener must bind the configured port and deliver beacons", received.await(1, TimeUnit.SECONDS))
            assertEquals(true, inUse.get())
        } finally {
            listener.stop()
        }
    }
}