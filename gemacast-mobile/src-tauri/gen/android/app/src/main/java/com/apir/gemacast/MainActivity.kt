package com.apir.gemacast

import android.app.AlertDialog
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.enableEdgeToEdge
import androidx.annotation.Keep
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : TauriActivity() {
    companion object {
        private const val DEVICE_AUTH_KEY_ALIAS = "gemacast_device_auth_p256_v1"
        private const val P256_COORDINATE_SIZE = 32
        private const val TRUSTED_PC_PREFERENCES = "gemacast_trusted_pcs_v1"
        private const val APP_STATE_PREFERENCES = "gemacast_app_state_v1"
        private const val BATTERY_PROMPT_SUPPRESSED_KEY = "battery_prompt_suppressed"
        private const val DEBUG_PLAYBACK_SERVICE_ACTION = "com.apir.gemacast.DEBUG_PLAYBACK_SERVICE"
        private const val DEBUG_PLAYBACK_ACTION_EXTRA = "audioGoPlaybackAction"
        const val ACTION_TILE_START = "com.apir.gemacast.action.TILE_START"
        const val EXTRA_START_IN_BACKGROUND = "com.apir.gemacast.extra.START_IN_BACKGROUND"
        const val EXTRA_BOOT_RESTORE = "com.apir.gemacast.extra.BOOT_RESTORE"

        /** True while this process still owns a MainActivity instance. */
        @Volatile
        var hasInstance: Boolean = false
            private set

        /**
         * True only while AudioGo's window actually has focus. Background tile/boot
         * launches create the Activity behind the current task and never reach this
         * state, so they cannot accidentally claim a while-in-use FGS type.
         */
        @Volatile
        var isUiVisible: Boolean = false
            private set
    }
    private var gemaCastService: GemaCastService? = null
    private var webViewSystemBars: WebViewSystemBars? = null
    private var serviceBound = false
    @Volatile private var pendingPcId: String? = null
    @Volatile private var pendingPcFingerprint: String? = null
    @Volatile private var microphonePermissionResult: String = "UNKNOWN"
    private val pcIdentityConfirmationState = PcIdentityConfirmationState()
    private var pcIdentityConfirmationDialog: AlertDialog? = null
    private var pcIdentityConfirmationDialogKey: PcIdentityConfirmationKey? = null

    /** Guards the battery-optimization prompt so it shows at most once per launch. */
    private var batteryOptimizationPrompted = false
    private var pendingBootRestoreToBack = false

    private val serviceConnection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val binder = service as GemaCastService.LocalBinder
                    gemaCastService = binder.getService()
                    serviceBound = true
                    if (isUiVisible) {
                        gemaCastService?.promoteMicrophoneFgsType("service_connected")
                        gemaCastService?.reclaimMediaPanel("service_connected")
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    gemaCastService = null
                    serviceBound = false
                }
            }

    private var multicastLock: android.net.wifi.WifiManager.MulticastLock? = null

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        try {
            val wifiManager =
                    applicationContext.getSystemService(Context.WIFI_SERVICE) as
                            android.net.wifi.WifiManager
            multicastLock =
                    wifiManager.createMulticastLock("GemaCast::DiscoveryMulticastLock").also {
                        it.setReferenceCounted(false)
                        it.acquire()
                    }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
            multicastLock = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun isStreamingActive(): Boolean {
        return File(cacheDir, ".streaming_active").exists()
    }

    @Keep
    fun requestMicrophonePermission(): String {
        val recordPermission = Manifest.permission.RECORD_AUDIO
        val recordGranted = ContextCompat.checkSelfPermission(this, recordPermission) ==
            PackageManager.PERMISSION_GRANTED
        val bluetoothConnectMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        if (recordGranted) {
            if (bluetoothConnectMissing) {
                // Required to reconnect the A2DP profile after microphone use.
                // Ask here, but never block microphone use if the user declines.
                requestPermissions(
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                    4103,
                )
            }
            return "GRANTED"
        }
        microphonePermissionResult = "PENDING"
        val permissions = if (bluetoothConnectMissing) {
            arrayOf(recordPermission, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(recordPermission)
        }
        requestPermissions(permissions, 4102)
        return "PENDING"
    }

    @Keep
    fun getMicrophonePermissionState(): String {
        return if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) "GRANTED" else microphonePermissionResult
    }

    @Keep
    fun startMicrophoneCapture(payload: String): String {
        if (getMicrophonePermissionState() != "GRANTED") {
            return "ERROR:尚未授予麦克风权限"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // First A2DP-profile reconnect needs this permission; ask once when
            // the microphone is first used, without blocking capture if denied.
            requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                4103,
            )
        }
        return try {
            val request = JSONObject(payload)
            val host = request.getString("host").trim()
            val port = request.optInt("port", 17878)
            require(host.isNotBlank() && port in 1..65535) { "Invalid PC address or port" }
            val intent = Intent(this, GemaCastService::class.java).apply {
                action = "START_MICROPHONE"
                putExtra("MIC_HOST", host)
                putExtra("MIC_PORT", port)
                // 1.4.8: microphone processing/routing is fully automatic (adaptive per route).
            }
            startForegroundService(intent)
            "STARTED"
        } catch (error: Exception) {
            "ERROR:${error.message ?: "Could not start microphone capture"}"
        }
    }

    @Keep
    fun stopMicrophoneCapture(): String {
        return try {
            val intent = Intent(this, GemaCastService::class.java).apply {
                action = "STOP_MICROPHONE"
            }
            startService(intent)
            "STOPPING"
        } catch (error: Exception) {
            "ERROR:${error.message ?: "Could not stop microphone capture"}"
        }
    }

    /**
     * Save the current PC endpoint and keep the automatic microphone listener
     * armed. 1.4.8 has no on/off checkbox or processing knobs, so this always arms
     * with the automatic adaptive profile whenever a host is known.
     */
    @Keep
    fun configureAutoMicrophone(payload: String): String {
        return try {
            val settings = MicrophoneAutoStore.saveFromJson(this, JSONObject(payload))
            if (!settings.enabled) {
                val intent = Intent(this, GemaCastService::class.java).apply {
                    action = "DISARM_AUTO_MIC"
                }
                startService(intent)
                return "DISARMED"
            }
            if (getMicrophonePermissionState() != "GRANTED") return "NO_PERMISSION"
            if (settings.host.isBlank()) return "NO_HOST"
            val intent = Intent(this, GemaCastService::class.java).apply {
                action = "ARM_AUTO_MIC"
            }
            startForegroundService(intent)
            "ARMED"
        } catch (error: Exception) {
            "ERROR:${error.message ?: "Could not configure automatic microphone"}"
        }
    }

    @Keep
    fun getMicrophoneCaptureState(): String {
        val autoSettings = MicrophoneAutoStore.load(this)
        return JSONObject().apply {
            put("permission", getMicrophonePermissionState())
            put("active", GemaCastService.microphoneActive)
            put("yielded", GemaCastService.microphoneYielded)
            put("yieldReason", GemaCastService.microphoneYieldReason)
            put("autoResume", GemaCastService.microphoneAutoResume)
            put("peakDb", GemaCastService.microphonePeakDb.toDouble())
            put("rmsDb", GemaCastService.microphoneRmsDb.toDouble())
            put("error", GemaCastService.microphoneError)
            put("noiseSuppression", GemaCastService.microphoneNoiseSuppression)
            put("agc", GemaCastService.microphoneAgc)
            put("aec", GemaCastService.microphoneAec)
            put("inputDeviceName", GemaCastService.microphoneInputDevice)
            put("inputBluetooth", GemaCastService.microphoneInputBluetooth)
            put("preferBluetoothMic", GemaCastService.microphonePreferBluetoothMic)
            put("autoEnabled", autoSettings.enabled)
            put("autoArmed", GemaCastService.microphoneAutoArmed)
            put("autoDemand", GemaCastService.microphonePcDemand)
            put("autoStarted", GemaCastService.microphoneAutoStarted)
            put("autoSuppressed", GemaCastService.microphoneAutoSuppressed)
        }.toString()
    }

    @Keep
    fun getTransportType(): String {
        return try {
            val connectivityManager =
                    getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val activeNetwork = connectivityManager.activeNetwork
            val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
            // Network handles change on an active-network switch even when DHCP
            // reuses the same IP and the Wi-Fi interface/MAC remain unchanged.
            val networkHandle = activeNetwork?.networkHandle ?: 0L

            val activeTransports = mutableSetOf<String>()
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    // Include WiFi frequency for band detection (2.4GHz vs 5GHz)
                    // WifiInfo.getFrequency() available since API 21, Tauri requires API 24+
                    try {
                        val wifiManager =
                                applicationContext.getSystemService(Context.WIFI_SERVICE) as
                                        android.net.wifi.WifiManager
                        val wifiInfo = wifiManager.connectionInfo
                        val freq = wifiInfo?.frequency ?: 0
                        if (freq > 0) {
                            activeTransports.add("WIFI:$freq")
                        } else {
                            activeTransports.add("WIFI")
                        }
                    } catch (e: Exception) {
                        activeTransports.add("WIFI")
                    }
                }
            }

            val networkType =
                    if (activeTransports.isEmpty()) "NONE" else activeTransports.joinToString(",")

            // A phone-hosted Wi-Fi hotspot is a supported wireless LAN path.
            val hotspotState = try {
                val ifaces =
                        java.net.NetworkInterface.getNetworkInterfaces()
                                ?.toList()
                                ?.filter { it.isUp && !it.isLoopback }
                                ?.map { iface ->
                                    WifiHotspotClassifier.Iface(
                                            iface.name ?: "",
                                            iface.inetAddresses
                                                    .toList()
                                                    .filterIsInstance<java.net.Inet4Address>()
                                                    .mapNotNull { it.hostAddress },
                                    )
                                }
                                ?: emptyList()
                WifiHotspotClassifier.classify(ifaces)
            } catch (e: Exception) {
                WifiHotspotClassifier.State.NONE
            }

            val hotspotStatus =
                    if (hotspotState == WifiHotspotClassifier.State.HOTSPOT) "|HOTSPOT" else ""

            "${networkType}||${hotspotStatus}|NET:${networkHandle}"
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }

    private fun getOrCreateDeviceAuthKeyPair(): java.security.KeyPair {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existingPrivateKey = keyStore.getKey(DEVICE_AUTH_KEY_ALIAS, null)
        val existingCertificate = keyStore.getCertificate(DEVICE_AUTH_KEY_ALIAS)
        if (existingPrivateKey != null && existingCertificate != null) {
            return java.security.KeyPair(
                    existingCertificate.publicKey,
                    existingPrivateKey as java.security.PrivateKey
            )
        }

        val generator =
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        val spec =
                KeyGenParameterSpec.Builder(
                                DEVICE_AUTH_KEY_ALIAS,
                                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
                        )
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setUserAuthenticationRequired(false)
                        .build()
        generator.initialize(spec)
        return generator.generateKeyPair()
    }

    private fun fixedUnsigned(value: BigInteger): ByteArray {
        val encoded = value.toByteArray()
        val unsigned =
                if (encoded.size == P256_COORDINATE_SIZE + 1 && encoded[0].toInt() == 0) {
                    encoded.copyOfRange(1, encoded.size)
                } else {
                    encoded
                }
        require(unsigned.size <= P256_COORDINATE_SIZE) { "P-256 coordinate is too large" }
        return ByteArray(P256_COORDINATE_SIZE - unsigned.size) + unsigned
    }

    @Keep
    fun getDeviceAuthPublicKey(): String {
        return try {
            val publicKey = getOrCreateDeviceAuthKeyPair().public as ECPublicKey
            val sec1 =
                    byteArrayOf(0x04) +
                            fixedUnsigned(publicKey.w.affineX) +
                            fixedUnsigned(publicKey.w.affineY)
            Base64.encodeToString(sec1, Base64.NO_WRAP)
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun signDeviceAuthTranscript(transcriptBase64: String): String {
        return try {
            val transcript = Base64.decode(transcriptBase64, Base64.DEFAULT)
            val signature =
                    Signature.getInstance("SHA256withECDSA").apply {
                        initSign(getOrCreateDeviceAuthKeyPair().private)
                        update(transcript)
                    }
            Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun getTrustedPcFingerprint(pcId: String): String {
        return try {
            getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE).getString(pcId, "")
                    ?: ""
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun getTrustedPcIds(): String {
        return try {
            val ids = JSONArray()
            getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
                    .all
                    .keys
                    .asSequence()
                    .sorted()
                    .forEach(ids::put)
            ids.toString()
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    private fun pcIdentityConfirmationKey(request: JSONObject): PcIdentityConfirmationKey {
        val pcId = request.getString("pcId")
        val fingerprint = request.getString("fingerprint").lowercase()
        val pairingCode = request.getString("pairingCode")
        require(fingerprint.matches(Regex("[0-9a-f]{64}"))) { "电脑证书指纹无效" }
        require(pairingCode.matches(Regex("[0-9]{6}"))) { "Invalid pairing code" }
        return PcIdentityConfirmationKey(pcId, fingerprint, pairingCode)
    }

    @Keep
    fun confirmPcIdentity(payload: String): String {
        return try {
            val request = JSONObject(payload)
            val key = pcIdentityConfirmationKey(request)
            val pcName = request.getString("pcName")
            val requiresApproval = request.optBoolean("requiresApproval", true)

            val stored =
                    getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
                            .getString(key.pcId, null)
            if (stored != null && !stored.equals(key.fingerprint, ignoreCase = true)) {
                return "错误：电脑证书已变更。请先删除该电脑的配对信息，再重新配对。"
            }
            if (stored != null && !requiresApproval) {
                return "TRUSTED"
            }

            when (pcIdentityConfirmationState.begin(key, SystemClock.elapsedRealtime())) {
                PcIdentityConfirmationState.BeginResult.APPROVED -> "APPROVED"
                PcIdentityConfirmationState.BeginResult.REJECTED -> "REJECTED"
                PcIdentityConfirmationState.BeginResult.PENDING -> "PENDING"
                PcIdentityConfirmationState.BeginResult.BUSY ->
                        "错误：已有一个电脑配对确认正在等待处理。"
                PcIdentityConfirmationState.BeginResult.STARTED -> {
                    runOnUiThread {
                        pcIdentityConfirmationDialog?.dismiss()
                        val shortFingerprint = key.fingerprint.take(16).chunked(4).joinToString(" ")
                        val dialog =
                                AlertDialog.Builder(this)
                                        .setTitle("验证 AudioGo 电脑")
                                        .setMessage(
                                                "是否连接到 $pcName？\n\n" +
                                                        "配对码：${key.pairingCode}\n\n" +
                                                        "点击“继续”后，请确认电脑端显示的配对码与此处一致。\n\n" +
                                                        "电脑证书：$shortFingerprint"
                                        )
                                        .setPositiveButton("继续") { _, _ ->
                                            if (pcIdentityConfirmationState.complete(
                                                            key,
                                                            approved = true,
                                                            nowMillis =
                                                                    SystemClock.elapsedRealtime(),
                                                    )
                                            ) {
                                                pendingPcId = key.pcId
                                                pendingPcFingerprint = key.fingerprint
                                            }
                                        }
                                        .setNegativeButton("取消") { _, _ ->
                                            pcIdentityConfirmationState.complete(
                                                    key,
                                                    approved = false,
                                                    nowMillis = SystemClock.elapsedRealtime(),
                                            )
                                        }
                                        .create()
                        dialog.setOnCancelListener {
                            pcIdentityConfirmationState.complete(
                                    key,
                                    approved = false,
                                    nowMillis = SystemClock.elapsedRealtime(),
                            )
                        }
                        dialog.setOnDismissListener {
                            if (pcIdentityConfirmationDialogKey == key) {
                                pcIdentityConfirmationDialog = null
                                pcIdentityConfirmationDialogKey = null
                            }
                        }
                        pcIdentityConfirmationDialog = dialog
                        pcIdentityConfirmationDialogKey = key
                        dialog.show()
                    }
                    "PENDING"
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun pollPcIdentityConfirmation(payload: String): String {
        return try {
            val key = pcIdentityConfirmationKey(JSONObject(payload))
            pcIdentityConfirmationState.poll(key, SystemClock.elapsedRealtime()).name
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun cancelPcIdentityConfirmation(payload: String): String {
        return try {
            val key = pcIdentityConfirmationKey(JSONObject(payload))
            pcIdentityConfirmationState.cancel(key)
            runOnUiThread {
                if (pcIdentityConfirmationDialogKey == key) {
                    pcIdentityConfirmationDialog?.dismiss()
                    pcIdentityConfirmationDialog = null
                    pcIdentityConfirmationDialogKey = null
                }
            }
            "OK"
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun rememberPcIdentity(payload: String): String {
        return try {
            val request = JSONObject(payload)
            val pcId = request.getString("pcId")
            val fingerprint = request.getString("fingerprint").lowercase()
            require(fingerprint.matches(Regex("[0-9a-f]{64}"))) {
                "电脑证书指纹无效"
            }
            val existing =
                    getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
                            .getString(pcId, null)
            if (existing != null && !existing.equals(fingerprint, ignoreCase = true)) {
                return "错误：拒绝替换已保存的电脑证书指纹。"
            }
            if (existing == null && (pendingPcId != pcId || pendingPcFingerprint != fingerprint)) {
                return "错误：手机用户尚未确认电脑证书。"
            }
            val saved =
                    getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
                            .edit()
                            .putString(pcId, fingerprint)
                            .commit()
            if (!saved) {
                return "错误：Android 无法保存电脑证书指纹。"
            }
            pendingPcId = null
            pendingPcFingerprint = null
            "OK"
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    @Keep
    fun forgetPcIdentity(pcId: String): String {
        return try {
            require(pcId.isNotBlank()) { "PC ID cannot be empty" }
            val preferences = getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
            if (!preferences.edit().remove(pcId).commit()) {
                return "错误：Android 无法删除电脑证书指纹。"
            }
            if (pendingPcId == pcId) {
                pendingPcId = null
                pendingPcFingerprint = null
            }
            pcIdentityConfirmationState.cancelAll()
            runOnUiThread {
                if (pcIdentityConfirmationDialogKey?.pcId == pcId) {
                    pcIdentityConfirmationDialog?.dismiss()
                    pcIdentityConfirmationDialog = null
                    pcIdentityConfirmationDialogKey = null
                }
            }
            "OK"
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    /**
     * Private test entry point used only by debuggable builds. The Android emulator
     * test launches the exported Activity (not the non-exported playback Service)
     * and lets the app start its own Service under its own UID. R8 removes this
     * branch from the signed release build because BuildConfig.DEBUG is false.
     */
    private fun handleDebugPlaybackServiceIntent(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent?.action != DEBUG_PLAYBACK_SERVICE_ACTION) return
        val action = intent.getStringExtra(DEBUG_PLAYBACK_ACTION_EXTRA) ?: return
        if (action !in setOf("SYNC_PLAYING", "SYNC_PAUSED", "SYNC_STOPPED")) return
        syncServiceState(action, isExclusive = false)
    }

    @Keep
    fun syncServiceState(action: String, isExclusive: Boolean) {
        try {
            val intent =
                    Intent(this, GemaCastService::class.java).apply {
                        this.action = action
                        putExtra("EXCLUSIVE_MODE", isExclusive)
                    }
            startService(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Reports whether native playback is active, independently of the WebView state.
     * Rust uses this during Tauri ExitRequested so closing the Activity cannot tear
     * down a live foreground playback service.
     */
    @Keep
    fun isPlaybackServiceRunning(): String {
        val running = GemaCastService.isRunning || GemaCastService.microphoneActive ||
            GemaCastService.microphoneAutoArmed
        android.util.Log.i("AudioGoLockTest", "SERVICE event=exit-request-query running=$running")
        return running.toString()
    }

    /**
     * Install an APK from the given file path using the system package installer.
     *
     * Called from Rust via JNI. This method MUST live in Kotlin (not in JNI Rust code) because
     * `with_webview`/`jni_handle().exec()` runs on a native thread whose class loader is the boot
     * class loader. The boot class loader cannot see application-level classes like
     * `androidx.core.content.FileProvider`, causing `NoClassDefFoundError`. By keeping all
     * FileProvider/Intent logic in Kotlin, the app's own class loader is used and the class is
     * found normally.
     */
    @Keep
    fun installApk(path: String): String? {
        return try {
            val file = File(path)
            if (!file.exists()) {
                return "APK file does not exist at path: $path"
            }
            val authority = "${packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(applicationContext, authority, file)

            val intent =
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(contentUri, "application/vnd.android.package-archive")
                        addFlags(
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_ACTIVITY_NEW_TASK
                        )
                    }
            startActivity(intent)
            null // Success
        } catch (e: Exception) {
            e.printStackTrace()
            "Exception in installApk: ${e.message}"
        }
    }

    /**
     * Finish this activity and drop its task record, then let the caller kill the process.
     *
     * Called from Rust while handling `ExitRequested`. Without it the process exits with the task
     * record still in place, and because the activity is `launchMode="singleTask"` a relaunch can
     * be routed into that stale record instead of starting cold. Removing the task also fires
     * `GemaCastService.onTaskRemoved`, which is where the service's own teardown lives.
     *
     * Deliberately does not kill the process — Rust owns that, so there is exactly one place that
     * ends the app.
     */
    @Keep
    fun finishAndRemoveAppTask(): String {
        return try {
            val finished = java.util.concurrent.CountDownLatch(1)
            runOnUiThread {
                try {
                    finishAndRemoveTask()
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    finished.countDown()
                }
            }
            // Bounded on purpose: the caller kills the process straight after this
            // returns, so a busy main thread must not be able to stall the exit.
            finished.await(1, java.util.concurrent.TimeUnit.SECONDS)
            "OK"
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    /**
     * Android 13+ requires a runtime grant before the media notification exists.
     *
     * The notification is not cosmetic here: it carries the MediaSession panel, so
     * without it the lock screen, the play controls and the glasses' double-tap
     * wake all disappear. Asked once, on first launch, and never blocking — a
     * denial is respected, and the app still runs as a foreground service.
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        try {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED) return
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun promptBatteryOptimization() {
        if (batteryOptimizationPrompted) return
        batteryOptimizationPrompted = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            val powerManager = getSystemService(POWER_SERVICE) as PowerManager
            if (powerManager.isIgnoringBatteryOptimizations(packageName)) return

            val appState = getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE)
            if (appState.getBoolean(BATTERY_PROMPT_SUPPRESSED_KEY, false)) return

            // This is an optional first-run prompt. Mark it as shown before displaying it
            // so choosing "Not Now" never becomes a recurring interruption.
            appState.edit().putBoolean(BATTERY_PROMPT_SUPPRESSED_KEY, true).apply()

            AlertDialog.Builder(this)
                    .setTitle("后台播放设置")
                    .setMessage(
                            "Android 的电池管理可能限制应用在后台播放。你可以前往系统设置，将 AudioGo 设为不受电池优化限制。选择“暂不设置”不会影响当前播放，也不会再次显示此提示。"
                    )
                    .setPositiveButton("打开设置") { _, _ ->
                        try {
                            val intent =
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                            .apply { data = Uri.parse("package:$packageName") }
                            startActivity(intent)
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    .setNegativeButton("暂不设置", null)
                    .show()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 4102) {
            microphonePermissionResult =
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                    "GRANTED"
                } else {
                    "DENIED"
                }
        } else if (requestCode == 4103) {
            android.util.Log.i(
                "GemaCastMic",
                "BLUETOOTH_CONNECT permission request result=" +
                    (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Create the on-device log directory before Rust's tracing subscriber
        // handles its first event. An app cannot mkdir its own top-level
        // /storage/emulated/0/Android/data/<pkg> directory -- only this
        // framework call creates it -- and the rolling log file
        // (Rust logging.rs -> files/logs/audiogo.log) writes inside it.
        try {
            getExternalFilesDir(null)?.let { File(it, "logs").mkdirs() }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        enableEdgeToEdge()
        AudioGoTileService.cancelPendingProcessKill()
        hasInstance = true
        super.onCreate(savedInstanceState)
        webViewSystemBars = WebViewSystemBars(findViewById(android.R.id.content)).also { it.install() }

        val startInBackground =
            intent?.getBooleanExtra(EXTRA_START_IN_BACKGROUND, false) == true
        pendingBootRestoreToBack =
            intent?.getBooleanExtra(EXTRA_BOOT_RESTORE, false) == true
        handleDebugPlaybackServiceIntent(intent)
        android.util.Log.i(
            "AudioGoTile",
            "MainActivity onCreate tileStart=${intent?.action == ACTION_TILE_START} " +
                "background=$startInBackground flags=${intent?.flags}"
        )
        if (intent?.action == ACTION_TILE_START) {
            replayTileStartViaIpc()
        }
        if (!startInBackground &&
            (!BuildConfig.DEBUG || intent?.action != DEBUG_PLAYBACK_SERVICE_ACTION)
        ) {
            promptBatteryOptimization()
            requestNotificationPermission()
        }
    }

    /**
     * Cold tile start: the Activity itself is launched behind the shade so the
     * WebView/Rust can boot, but the ACTION_TILE_START intent is not a service
     * command. Replay it through the same local UDP IPC port once Rust is up;
     * retry briefly because the JS listener registers after the port file exists.
     */
    private fun replayTileStartViaIpc() {
        Thread({
            var sent = 0
            for (attempt in 0 until 20) {
                if (!hasInstance || GemaCastService.isRunning) break
                val portFile = File(cacheDir, ".ipc_port")
                val port = if (portFile.exists()) portFile.readText().trim().toIntOrNull() else null
                if (port != null && port in 1..65535) {
                    try {
                        java.net.DatagramSocket().use { socket ->
                            val data = "TILE_START".toByteArray()
                            socket.send(
                                java.net.DatagramPacket(
                                    data,
                                    data.size,
                                    java.net.InetAddress.getByName("127.0.0.1"),
                                    port
                                )
                            )
                            sent++
                            android.util.Log.i(
                                "AudioGoTile",
                                "cold tile start: replayed TILE_START over IPC port=$port attempt=$attempt"
                            )
                        }
                    } catch (_: Exception) {
                    }
                }
                try {
                    Thread.sleep(500)
                } catch (_: InterruptedException) {
                    break
                }
            }
            android.util.Log.i("AudioGoTile", "cold tile IPC replay finished sent=$sent")
        }, "AudioGoTileReplay").apply {
            isDaemon = true
            start()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            webViewSystemBars?.refresh()
            isUiVisible = true
            gemaCastService?.promoteMicrophoneFgsType("window_focus")
            gemaCastService?.reclaimMediaPanel("window_focus")
        } else {
            isUiVisible = false
        }
    }

    override fun onStart() {
        super.onStart()
        Intent(this, GemaCastService::class.java).also { intent ->
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }
    }

    override fun onPause() {
        isUiVisible = false
        releaseMulticastLock()
        if (BuildConfig.DEBUG) {
            android.util.Log.i(
                "AudioGoLockTest",
                "ACTIVITY phase=onPause held=${multicastLock?.isHeld == true} serviceHeld=${gemaCastService?.debugIsMulticastLockHeld() == true} bound=$serviceBound"
            )
        }
        super.onPause() // MUST be called to prevent SuperNotCalledException
    }

    override fun onStop() {
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
            gemaCastService = null
        }
        super.onStop() // MUST be called to prevent SuperNotCalledException
    }

    override fun onResume() {
        super.onResume()
        scheduleMoveToBackForBootRestore()
        webViewSystemBars?.refresh()
        acquireMulticastLock()
        if (BuildConfig.DEBUG) {
            android.util.Log.i(
                "AudioGoLockTest",
                "ACTIVITY phase=onResume held=${multicastLock?.isHeld == true}"
            )
        }
    }

    private fun scheduleMoveToBackForBootRestore() {
        if (!pendingBootRestoreToBack) return
        pendingBootRestoreToBack = false
        window.decorView.post {
            android.util.Log.i("AudioGoBoot", "moving task to back after boot restore")
            moveTaskToBack(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AudioGoTileService.cancelPendingProcessKill()
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_BOOT_RESTORE, false)) {
            pendingBootRestoreToBack = true
            scheduleMoveToBackForBootRestore()
        }
        android.util.Log.i(
            "AudioGoTile",
            "MainActivity onNewIntent tileStart=${intent.action == ACTION_TILE_START} " +
                "background=${intent.getBooleanExtra(EXTRA_START_IN_BACKGROUND, false)}"
        )
        if (intent.action == ACTION_TILE_START) {
            replayTileStartViaIpc()
        }
        handleDebugPlaybackServiceIntent(intent)
    }

    override fun onDestroy() {
        hasInstance = false
        isUiVisible = false
        android.util.Log.i("AudioGoTile", "MainActivity onDestroy")
        releaseMulticastLock()
        pcIdentityConfirmationState.cancelAll()
        pcIdentityConfirmationDialog?.dismiss()
        pcIdentityConfirmationDialog = null
        pcIdentityConfirmationDialogKey = null
        super.onDestroy()
    }
}
