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
 * Durable settings for automatic phone -> PC microphone mode.
 *
 * Stored in SharedPreferences (not only the WebView/localStorage) so the
 * foreground service can restore its armed state after a sticky restart and
 * open a capture with the same gain/effect/routing choices the user configured.
 */
internal object MicrophoneAutoStore {
    private const val PREFS = "audiogo_mic_prefs"
    private const val KEY_ENABLED = "auto_enabled"
    private const val KEY_PC_ID = "pc_id"
    private const val KEY_HOST = "host"
    private const val KEY_PORT = "port"
    private const val KEY_GAIN_DB = "gain_db"
    private const val KEY_LIMITER = "limiter"
    private const val KEY_NOISE_SUPPRESSION = "noise_suppression"
    private const val KEY_AGC = "agc"
    private const val KEY_AEC = "aec"
    private const val KEY_INPUT_SOURCE = "input_source"
    private const val KEY_AUTO_YIELD = "auto_yield"
    private const val KEY_AUTO_RESUME = "auto_resume"
    private const val KEY_PREFER_BLUETOOTH = "prefer_bluetooth"
    private const val KEY_PREFER_BUILTIN_146 = "prefer_builtin_146"

    fun load(context: Context): MicrophoneAutoSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // 1.4.6: default to the phone's built-in microphone. It keeps A2DP
        // high-quality playback running alongside the microphone and starts
        // immediately without the ~1.3 s Bluetooth SCO handshake. Users can
        // still explicitly opt back into the glasses microphone in settings.
        val preferBluetooth = prefs.getBoolean(KEY_PREFER_BUILTIN_146, false) &&
            prefs.getBoolean(KEY_PREFER_BLUETOOTH, false)
        return MicrophoneAutoSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            pcId = prefs.getString(KEY_PC_ID, "").orEmpty(),
            host = prefs.getString(KEY_HOST, "").orEmpty(),
            port = prefs.getInt(KEY_PORT, 17878).takeIf { it in 1..65535 } ?: 17878,
            config = MicrophoneConfig(
                gainDb = prefs.getFloat(KEY_GAIN_DB, 0f),
                limiter = prefs.getBoolean(KEY_LIMITER, true),
                noiseSuppression = prefs.getBoolean(KEY_NOISE_SUPPRESSION, true),
                agc = prefs.getBoolean(KEY_AGC, true),
                aec = prefs.getBoolean(KEY_AEC, false),
                inputSource = prefs.getString(KEY_INPUT_SOURCE, "MIC") ?: "MIC",
                autoYield = prefs.getBoolean(KEY_AUTO_YIELD, true),
                autoResume = prefs.getBoolean(KEY_AUTO_RESUME, true),
                preferBluetoothMic = preferBluetooth,
            ),
        )
    }

    /** Parse the JSON payload sent by MainActivity.configureAutoMicrophone. */
    fun saveFromJson(context: Context, payload: JSONObject): MicrophoneAutoSettings {
        val host = payload.optString("host", "").trim()
        val port = payload.optInt("port", 17878).takeIf { it in 1..65535 } ?: 17878
        val enabled = payload.optBoolean("enabled", false)
        val gainDb = payload.optDouble("gainDb", 0.0).toFloat().coerceIn(-20f, 20f)
        val settings = MicrophoneAutoSettings(
            enabled = enabled,
            pcId = payload.optString("pcId", "").trim(),
            host = host,
            port = port,
            config = MicrophoneConfig(
                gainDb = gainDb,
                limiter = payload.optBoolean("limiter", true),
                noiseSuppression = payload.optBoolean("noiseSuppression", true),
                agc = payload.optBoolean("agc", true),
                aec = payload.optBoolean("aec", false),
                inputSource = payload.optString("inputSource", "MIC"),
                autoYield = payload.optBoolean("autoYield", true),
                autoResume = payload.optBoolean("autoResume", true),
                preferBluetoothMic = payload.optBoolean("preferBluetoothMic", false),
            ),
        )
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_PC_ID, settings.pcId)
            .putString(KEY_HOST, settings.host)
            .putInt(KEY_PORT, settings.port)
            .putFloat(KEY_GAIN_DB, settings.config.gainDb)
            .putBoolean(KEY_LIMITER, settings.config.limiter)
            .putBoolean(KEY_NOISE_SUPPRESSION, settings.config.noiseSuppression)
            .putBoolean(KEY_AGC, settings.config.agc)
            .putBoolean(KEY_AEC, settings.config.aec)
            .putString(KEY_INPUT_SOURCE, settings.config.inputSource)
            .putBoolean(KEY_AUTO_YIELD, settings.config.autoYield)
            .putBoolean(KEY_AUTO_RESUME, settings.config.autoResume)
            .putBoolean(KEY_PREFER_BLUETOOTH, settings.config.preferBluetoothMic)
            .putBoolean(KEY_PREFER_BUILTIN_146, true)
            .apply()
        return settings
    }

    fun updateEndpoint(context: Context, host: String, port: Int) {
        if (host.isBlank() || port !in 1..65535) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_HOST, "") == host && prefs.getInt(KEY_PORT, 17878) == port) return
        prefs.edit().putString(KEY_HOST, host).putInt(KEY_PORT, port).apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}