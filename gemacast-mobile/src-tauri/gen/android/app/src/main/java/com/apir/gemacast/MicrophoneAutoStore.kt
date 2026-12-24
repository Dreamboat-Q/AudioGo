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
        val host = payload.optString("host", "").trim()
        val port = payload.optInt("port", 17878).takeIf { it in 1..65535 } ?: 17878
        val enabled = payload.optBoolean("enabled", true) && host.isNotBlank()
        val settings = MicrophoneAutoSettings(
            enabled = enabled,
            pcId = payload.optString("pcId", "").trim(),
            host = host,
            port = port,
            config = FIXED_CONFIG,
        )
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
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
}