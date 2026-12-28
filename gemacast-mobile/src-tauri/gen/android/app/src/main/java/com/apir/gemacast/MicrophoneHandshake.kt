package com.apir.gemacast

/**
 * Phone -> PC microphone authentication preamble (AudioGo 4.0).
 *
 * Format: `AGOMIC1\n` + 64 lowercase hex chars of the live control-session
 * token + `\n`. The PC answers `AGOOK1\n` before accepting any PCM frame.
 * Tokens rotate on every PC restart / reconnect and are obtained over the
 * existing certificate-pinned HTTPS control channel.
 */
internal object MicrophoneHandshake {
    const val TOKEN_HEX_LENGTH = 64
    private const val MAGIC = "AGOMIC1\n"
    val ACK: ByteArray = "AGOOK1\n".toByteArray(Charsets.US_ASCII)

    fun build(token: String): ByteArray? {
        if (token.length != TOKEN_HEX_LENGTH) return null
        if (!token.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return "$MAGIC$token\n".toByteArray(Charsets.US_ASCII)
    }
}