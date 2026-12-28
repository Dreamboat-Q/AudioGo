package com.apir.gemacast

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Platform reads and native-service calls shared by the WebView Activity path and
 * the headless background bridge. Keeping one implementation avoids the two paths
 * drifting apart when the WebView is destroyed but the foreground service is alive.
 */
internal object PlatformBridge {
    private const val DEVICE_AUTH_KEY_ALIAS = "gemacast_device_auth_p256_v1"
    private const val P256_COORDINATE_SIZE = 32
    private const val TRUSTED_PC_PREFERENCES = "gemacast_trusted_pcs_v1"

    fun getTransportType(context: Context): String {
        return try {
            val app = context.applicationContext
            val connectivityManager =
                    app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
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
                                app.getSystemService(Context.WIFI_SERVICE) as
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

    fun getTrustedPcFingerprint(context: Context, pcId: String): String {
        return try {
            context.applicationContext
                    .getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
                    .getString(pcId, "")
                    ?: ""
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    fun getTrustedPcIds(context: Context): String {
        return try {
            val ids = JSONArray()
            context.applicationContext
                    .getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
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

    fun forgetPcIdentity(context: Context, pcId: String): String {
        return try {
            require(pcId.isNotBlank()) { "PC ID cannot be empty" }
            val preferences =
                    context.applicationContext
                            .getSharedPreferences(TRUSTED_PC_PREFERENCES, Context.MODE_PRIVATE)
            if (!preferences.edit().remove(pcId).commit()) {
                return "错误：Android 无法删除电脑证书指纹。"
            }
            "OK"
        } catch (e: Exception) {
            e.printStackTrace()
            "ERROR: ${e.message}"
        }
    }

    fun saveMicrophoneToken(context: Context, payload: String): String {
        val request = JSONObject(payload)
        val token = request.optString("token", "").trim()
        require(MicrophoneAutoStore.saveSessionToken(context, token)) {
            "Invalid microphone session token"
        }
        return "OK"
    }

    fun syncServiceState(context: Context, action: String, isExclusive: Boolean) {
        val intent =
                Intent(context.applicationContext, GemaCastService::class.java).apply {
                    this.action = action
                    putExtra("EXCLUSIVE_MODE", isExclusive)
                }
        context.applicationContext.startService(intent)
    }
}