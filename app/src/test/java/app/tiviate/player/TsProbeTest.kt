package app.tiviate.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TV-05c: a radio stream must not keep the player waiting for the rewind buffer. */
class TsProbeTest {
    private fun ts(offset: Int) = ByteArray(offset + 188 * 4) { i -> if (i >= offset && (i - offset) % 188 == 0) 0x47 else 0x11 }

    @Test fun transportStreamIsRecognised() {
        assertTrue(LiveBuffer.looksLikeTs(ts(0)))
        assertTrue(LiveBuffer.looksLikeTs(ts(57))) // joined mid-packet
    }

    @Test fun mp3AndShortDataAreNot() {
        // An MP3 stream: ID3, then frames that start with 0xFF 0xFB.
        val mp3 = ByteArray(188 * 4) { i -> if (i % 417 == 3) 0xFF.toByte() else ((i * 7) % 61).toByte() }
        mp3[0] = 'I'.code.toByte(); mp3[1] = 'D'.code.toByte(); mp3[2] = '3'.code.toByte()
        assertFalse(LiveBuffer.looksLikeTs(ByteArray(188 * 4) { 0x20 }))
        assertFalse(LiveBuffer.looksLikeTs(ByteArray(100) { 0x47 }))
        assertFalse(LiveBuffer.looksLikeTs(mp3))
    }
}
