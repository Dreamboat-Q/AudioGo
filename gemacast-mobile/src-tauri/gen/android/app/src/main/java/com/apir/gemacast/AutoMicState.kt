package com.apir.gemacast

/**
 * Immutable snapshot of automatic phone -> PC microphone mode.
 *
 * Published for UI reads; all writes go through [AutoMicCoordinator]'s
 * transitions below. Keeping the five flags in one value prevents a reader
 * from observing a half-transition (for example armed=false while demand=true).
 */
data class AutoMicState(
    val enabled: Boolean = false,
    val armed: Boolean = false,
    val pcDemand: Boolean = false,
    val autoStarted: Boolean = false,
    val suppressed: Boolean = false,
) {
    val foregroundWanted: Boolean get() = armed && enabled
}

/** Pure state transitions for [AutoMicCoordinator]; unit-tested without Android. */
internal object AutoMicTransitions {
    fun arm(current: AutoMicState, enabled: Boolean, canArm: Boolean): AutoMicState =
        if (canArm) {
            // A fresh ARM from the UI/service is authoritative. Do not carry a
            // stale manual-stop suppression when no PC demand is active; keep
            // it only while the PC is still asking for the microphone.
            current.copy(
                enabled = enabled,
                armed = true,
                suppressed = current.suppressed && current.pcDemand,
            )
        } else {
            current.copy(enabled = enabled, armed = false, pcDemand = false, autoStarted = false, suppressed = false)
        }

    fun armFromService(current: AutoMicState): AutoMicState =
        current.copy(
            enabled = true,
            armed = true,
            pcDemand = false,
            autoStarted = false,
            suppressed = false,
        )

    fun disarm(current: AutoMicState): AutoMicState =
        current.copy(enabled = false, armed = false, pcDemand = false, autoStarted = false, suppressed = false)

    fun started(current: AutoMicState, started: Boolean): AutoMicState =
        current.copy(autoStarted = started)

    fun onDemand(current: AutoMicState, inUse: Boolean): AutoMicState =
        if (inUse) {
            current.copy(pcDemand = true)
        } else {
            current.copy(pcDemand = false, autoStarted = false, suppressed = false)
        }

    fun manualStop(current: AutoMicState): AutoMicState =
        current.copy(
            autoStarted = false,
            suppressed = current.suppressed || current.pcDemand,
        )

    fun streamingStopped(current: AutoMicState): AutoMicState =
        current.copy(
            autoStarted = false,
            suppressed = current.suppressed || current.pcDemand,
        )

    fun shutdown(current: AutoMicState): AutoMicState =
        current.copy(armed = false, pcDemand = false, autoStarted = false)
}