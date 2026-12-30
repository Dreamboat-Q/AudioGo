package com.apir.gemacast

/**
 * Pure readiness decisions for returning AudioGo playback from Bluetooth HFP/SCO
 * (microphone route) to A2DP (media route) after automatic microphone capture.
 *
 * On HyperOS `MODE_NORMAL` + "A2DP appears in getDevices()" is not enough:
 * the deprecated SCO flag can remain set after the microphone stops. Rebuilding
 * Oboe/AAudio or opening the sample gate while SCO is still active binds the
 * media stream to the narrowband call route, which users hear as "voice clear
 * but background music chopped / noise-suppressed". Keep these predicates
 * pure so JVM tests pin every gate used by the service.
 */
object A2dpRoutePolicy {
    fun shouldRebuild(
        a2dpListed: Boolean,
        sawAbsent: Boolean,
        modeNormal: Boolean,
        scoOn: Boolean,
        micBusy: Boolean,
    ): Boolean = a2dpListed && sawAbsent && modeNormal && !scoOn && !micBusy

    fun shouldOpenGate(
        profileConnected: Boolean,
        a2dpListed: Boolean,
        modeNormal: Boolean,
        scoOn: Boolean,
        micBusy: Boolean,
    ): Boolean = profileConnected && a2dpListed && modeNormal && !scoOn && !micBusy

    fun verifyOk(
        profileConnected: Boolean,
        a2dpListed: Boolean,
        modeNormal: Boolean,
        scoOn: Boolean,
    ): Boolean = profileConnected && a2dpListed && modeNormal && !scoOn

    fun legacyVerifyOk(
        a2dpListed: Boolean,
        modeNormal: Boolean,
        scoOn: Boolean,
    ): Boolean = a2dpListed && modeNormal && !scoOn

    fun isStaleSco(modeNormal: Boolean, scoOn: Boolean, micBusy: Boolean): Boolean =
        modeNormal && scoOn && !micBusy

    fun canRebuildPlayback(modeNormal: Boolean, a2dpListed: Boolean, scoOn: Boolean): Boolean =
        modeNormal && a2dpListed && !scoOn
}
