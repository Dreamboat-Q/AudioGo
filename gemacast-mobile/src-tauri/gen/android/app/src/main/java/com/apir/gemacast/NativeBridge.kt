package com.apir.gemacast

import android.content.Context
import android.util.Log
import androidx.annotation.Keep

/**
 * Lets Rust reach Android platform reads (device key, trusted PC fingerprint,
 * network transport, service state sync) when the Activity/WebView has been
 * destroyed and only the foreground service is alive.
 *
 * Registration must happen from the service/activity with an application
 * Context; Rust keeps a global JVM reference to this singleton and calls
 * [invoke] from its own worker threads (which cannot resolve app classes via
 * FindClass because they use the boot class loader).
 */
object NativeBridge {
    private const val TAG = "AudioGoNativeBridge"

    @Volatile private var appContext: Context? = null
    @Volatile private var vmRegistered = false

    // Instance native method so Rust receives the NativeBridge object (not the
    // Class) and can call invoke() through that cached global reference.
    private external fun registerVm()

    fun register(context: Context) {
        appContext = context.applicationContext
        if (vmRegistered) return
        synchronized(this) {
            if (vmRegistered) return
            try {
                System.loadLibrary("gemacast_mobile_lib")
                registerVm()
                vmRegistered = true
                Log.i(TAG, "background platform bridge registered")
            } catch (t: Throwable) {
                Log.w(TAG, "background platform bridge registration failed: ${t.message}")
            }
        }
    }

    @Keep
    fun invoke(method: String, argument: String): String {
        val context = appContext ?: return "ERROR:Android application context is not registered"
        return try {
            when (method) {
                "getTransportType" -> PlatformBridge.getTransportType(context)
                "getDeviceAuthPublicKey" -> PlatformBridge.getDeviceAuthPublicKey()
                "signDeviceAuthTranscript" -> PlatformBridge.signDeviceAuthTranscript(argument)
                "getTrustedPcFingerprint" -> PlatformBridge.getTrustedPcFingerprint(context, argument)
                "getTrustedPcIds" -> PlatformBridge.getTrustedPcIds(context)
                "forgetPcIdentity" -> PlatformBridge.forgetPcIdentity(context, argument)
                "saveMicrophoneToken" -> PlatformBridge.saveMicrophoneToken(context, argument)
                "syncServiceState" -> {
                    val separator = argument.indexOf('|')
                    val action = if (separator >= 0) argument.substring(0, separator) else argument
                    val exclusive =
                            separator >= 0 && argument.substring(separator + 1) == "true"
                    PlatformBridge.syncServiceState(context, action, exclusive)
                    "OK"
                }
                // First-time pairing needs an Activity dialog; background
                // reconnects of an already-trusted PC never call these.
                "confirmPcIdentity", "rememberPcIdentity" ->
                        "ERROR:打开 AudioGo App 完成电脑身份确认"
                else -> "ERROR:unsupported background platform call: $method"
            }
        } catch (t: Throwable) {
            "ERROR:${t.message ?: t.javaClass.simpleName}"
        }
    }
}