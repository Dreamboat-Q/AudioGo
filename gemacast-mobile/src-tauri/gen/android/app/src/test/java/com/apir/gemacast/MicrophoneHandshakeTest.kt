package com.apir.gemacast

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MicrophoneHandshakeTest {
    private val token = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    @Test
    fun buildsMagicTokenAndNewlinePreamble() {
        val frame = MicrophoneHandshake.build(token)
        assertNotNull(frame)
        val expected = "AGOMIC1\n$token\n".toByteArray(Charsets.US_ASCII)
        assertArrayEquals(expected, frame)
    }

    @Test
    fun rejectsMissingOrMalformedTokens() {
        assertNull(MicrophoneHandshake.build(""))
        assertNull(MicrophoneHandshake.build(token.dropLast(1)))
        assertNull(MicrophoneHandshake.build(token.uppercase()))
        assertNull(MicrophoneHandshake.build("g".repeat(64)))
    }

    @Test
    fun acknowledgementIsExactAscii() {
        assertArrayEquals("AGOOK1\n".toByteArray(Charsets.US_ASCII), MicrophoneHandshake.ACK)
    }
}