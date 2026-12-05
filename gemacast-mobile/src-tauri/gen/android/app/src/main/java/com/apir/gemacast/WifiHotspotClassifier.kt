package com.apir.gemacast

/**
 * Detects a phone-hosted Wi-Fi hotspot when Android reports the upstream
 * (often cellular) network as the active network. This keeps hotspot discovery
 * available without treating non-Wi-Fi interfaces as hotspot sources.
 */
object WifiHotspotClassifier {
    data class Iface(val name: String, val ipv4: List<String>)

    enum class State { HOTSPOT, NONE }

    private const val HOTSPOT_SUBNET = "192.168.43."

    private val p2pTetherInterface = Regex("^p2p(?:\\d+|-p2p\\d+-.*)$")

    private fun isSoftApName(name: String): Boolean {
        val n = name.lowercase()
        return n.startsWith("ap") || n.contains("softap") || n.contains("swlan")
    }

    // Some Android vendor configs expose Wi-Fi tethering through the tetherable
    // P2P interface patterns (p2p0 or p2p-p2pN-*). Do not classify an ordinary
    // P2P client as a phone hotspot: the local interface must own a .1 gateway.
    private fun isP2pTetherHost(iface: Iface): Boolean {
        if (!p2pTetherInterface.matches(iface.name.lowercase())) return false
        return iface.ipv4.any { address ->
            val octets = address.split(".")
            octets.size == 4 &&
                octets.all { it.toIntOrNull()?.let { value -> value in 0..255 } == true } &&
                octets[3] == "1"
        }
    }

    fun classify(interfaces: List<Iface>): State {
        for (iface in interfaces) {
            if (iface.ipv4.isEmpty()) continue
            if (
                iface.ipv4.any { it.startsWith(HOTSPOT_SUBNET) } ||
                    isSoftApName(iface.name) ||
                    isP2pTetherHost(iface)
            ) {
                return State.HOTSPOT
            }
        }
        return State.NONE
    }
}
