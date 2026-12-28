package com.apir.gemacast

/**
 * Drops duplicate or reordered PC `micDemand` beacons.
 *
 * A beacon that was duplicated (older desktop builds sent both unicast and a
 * broadcast fallback) or delayed by Wi-Fi power-save can arrive after the first
 * `in_use=false` packet. Without a sequence window the phone briefly starts a
 * second capture at the exact moment the previous Bluetooth capture is cleaning
 * up; that phantom capture cancels the A2DP recovery and can leave the glasses
 * silent. A new epoch (PC restart) resets the window. 4.2 also stops the PC
 * from broadcasting once a phone is known, so this is a second line of defence.
 */
internal class AutoMicBeaconFilter {
    private var epoch: Long = 0L
    private var seq: Long = 0L

    fun accept(packetEpoch: Long, packetSeq: Long): Boolean {
        // Compatibility with an older desktop build that sends no sequence.
        if (packetEpoch <= 0L || packetSeq <= 0L) return true
        if (packetEpoch != epoch) {
            epoch = packetEpoch
            seq = packetSeq
            return true
        }
        if (packetSeq <= seq) return false
        seq = packetSeq
        return true
    }
}