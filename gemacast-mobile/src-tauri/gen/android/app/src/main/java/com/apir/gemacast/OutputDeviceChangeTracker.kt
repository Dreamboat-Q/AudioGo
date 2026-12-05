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
