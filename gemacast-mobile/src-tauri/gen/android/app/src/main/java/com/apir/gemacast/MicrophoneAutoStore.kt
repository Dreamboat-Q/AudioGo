package com.apir.gemacast

import android.content.Context
import org.json.JSONObject

internal data class MicrophoneAutoSettings(
    val enabled: Boolean,
    val pcId: String,
    val host: String,
    val port: Int,
    val config: MicrophoneConfig,
)

/**
 * Durable endpoint for automatic phone -> PC microphone mode.
 *
 * 1.4.8: microphone routing and base flags are fully automatic, while
 * MicrophoneAdaptive learns gain/EQ/gate per route. There are no user-facing
 * knobs left. Only the PC endpoint is persisted. Legacy
 * gain/effect/prefer-Bluetooth keys from 1.4.5/1.4.6 are intentionally ignored
 * so an old "use built-in mic" value can never leak back in.
 */
internal object MicrophoneAutoStore {
    private const val PREFS = "audiogo_mic_prefs"
    private const val KEY_PC_ID = "pc_id"
    private const val KEY_HOST = "host"
    private const val KEY_PORT = "port"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SESSION_TOKEN = "session_token"

    val FIXED_CONFIG = MicrophoneConfig(
        gainDb = 0f,
        limiter = true,
        noiseSuppression = true,
        agc = true,
        aec = false,
        inputSource = "MIC",
        autoYield = true,
        autoResume = true,
        preferBluetoothMic = true,
    )

    fun load(context: Context): MicrophoneAutoSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val host = prefs.getString(KEY_HOST, "").orEmpty()
        return MicrophoneAutoSettings(
            // Default on for older installs; the settings switch can turn it off.
            // A blank host still stays false so a sticky restart cannot loop.
            enabled = host.isNotBlank() && prefs.getBoolean(KEY_ENABLED, true),
            pcId = prefs.getString(KEY_PC_ID, "").orEmpty(),
            host = host,
            port = prefs.getInt(KEY_PORT, 17878).takeIf { it in 1..65535 } ?: 17878,
            config = FIXED_CONFIG,
        )
    }

    /** Parse the JSON payload sent by MainActivity.configureAutoMicrophone. */
    fun saveFromJson(context: Context, payload: JSONObject): MicrophoneAutoSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val payloadHost = payload.optString("host", "").trim()
        val payloadPcId = payload.optString("pcId", "").trim()
        val payloadPort = payload.optInt("port", 17878).takeIf { it in 1..65535 } ?: 17878
        // The settings UI can mount before discovery resolves a PC (or while the
        // PC is off) and therefore sends host="". Keep the last known endpoint
        // in that case instead of wiping auto-standby configuration and disarming
        // it on every WebView restart. An explicit disable still disarms below.
        val host = if (payloadHost.isBlank()) {
            prefs.getString(KEY_HOST, "").orEmpty().trim()
        } else {
            payloadHost
        }
        val pcId = if (payloadHost.isBlank()) {
            prefs.getString(KEY_PC_ID, "").orEmpty().trim()
        } else {
            payloadPcId
        }
        val port = if (payloadHost.isBlank()) {
            prefs.getInt(KEY_PORT, 17878).takeIf { it in 1..65535 } ?: 17878
        } else {
            payloadPort
        }
        val settings = MicrophoneAutoSettings(
            enabled = payload.optBoolean("enabled", true) && host.isNotBlank(),
            pcId = pcId,
            host = host,
            port = port,
            config = FIXED_CONFIG,
        )
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_PC_ID, settings.pcId)
            .putString(KEY_HOST, settings.host)
            .putInt(KEY_PORT, settings.port)
            .apply()
        return settings
    }

    fun updateEndpoint(context: Context, host: String, port: Int) {
        if (host.isBlank() || port !in 1..65535) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_HOST, "") == host && prefs.getInt(KEY_PORT, 17878) == port) return
        prefs.edit().putString(KEY_HOST, host).putInt(KEY_PORT, port).apply()
    }

    /**
     * Persist the live control-session token supplied by Rust after a
     * certificate-pinned PC connection. It authenticates the microphone TCP
     * handshake and is overwritten whenever the PC rotates the session.
     */
    fun saveSessionToken(context: Context, token: String): Boolean {
        if (MicrophoneHandshake.build(token) == null) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.edit().putString(KEY_SESSION_TOKEN, token).commit()
    }

    fun sessionToken(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SESSION_TOKEN, "").orEmpty().trim()
    }
}