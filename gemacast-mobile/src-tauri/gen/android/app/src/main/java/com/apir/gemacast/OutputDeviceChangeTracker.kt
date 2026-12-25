package com.apir.gemacast

internal data class OutputDeviceDescriptor(
    val id: Int,
    val type: Int,
    val address: String,
)

internal class OutputDeviceChangeTracker {
    private var previous: List<OutputDeviceDescriptor>? = null

    /**
     * Returns true only after an initialized output-device snapshot actually changes.
     * Sorting makes callback order irrelevant; callers pass output devices only.
     */
    fun update(devices: Collection<OutputDeviceDescriptor>): Boolean {
        val next = devices
            .distinct()
            .sortedWith(compareBy<OutputDeviceDescriptor>({ it.id }, { it.type }, { it.address }))
        val changed = previous?.let { it != next } ?: false
        previous = next
        return changed
    }
}

// AudioDeviceInfo.TYPE_BLUETOOTH_SCO / TYPE_BLUETOOTH_A2DP. Kept as plain ints so this
// routing rule stays unit-testable on the JVM without Android framework stubs.
private const val OUTPUT_TYPE_BLUETOOTH_SCO = 7
private const val OUTPUT_TYPE_BLUETOOTH_A2DP = 8

/**
 * Drops Bluetooth HFP/SCO sinks that are not the media route.
 *
 * The glasses' HFP profile can flap every 2-3 seconds while A2DP stays connected and
 * active. Android lists that SCO sink alongside A2DP, so treating it as a real output
 * change made AudioGo rebuild the whole Oboe session over and over (audible as cut-outs
 * and repeated words). In normal mode with A2DP present, SCO is only a call/mic
 * endpoint; A2DP removal/addition and all other sinks still trigger a rebuild.
 */
internal fun filterTrackedOutputDevices(
    devices: Collection<OutputDeviceDescriptor>,
    modeNormal: Boolean,
    hasA2dp: Boolean,
): List<OutputDeviceDescriptor> {
    if (!modeNormal || !hasA2dp) return devices.toList()
    return devices.filterNot { it.type == OUTPUT_TYPE_BLUETOOTH_SCO }
}

internal fun isA2dpOutputType(type: Int): Boolean = type == OUTPUT_TYPE_BLUETOOTH_A2DP
