package ir.parentalcontrol.core

import ir.parentalcontrol.core.util.AudioCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AudioCryptoTest {

    @Test
    fun audioChunkEncryptDecryptRoundTrip() {
        val key = AudioCrypto.deriveKey("tablet", "secret123", "CZMQ-H38J")
        val pcm = ByteArray(AudioCrypto.CHUNK_SIZE) { (it % 251).toByte() }
        val enc = AudioCrypto.encryptChunk(key, pcm)
        assertNotNull(enc)
        assertArrayEquals(pcm, AudioCrypto.decryptChunk(key, enc!!))
    }

    @Test
    fun audioChunkFailsWithWrongCredentials() {
        val key = AudioCrypto.deriveKey("tablet", "secret123", "CZMQH38J")
        val pcm = ByteArray(AudioCrypto.CHUNK_SIZE) { 7 }
        val enc = AudioCrypto.encryptChunk(key, pcm)!!
        val wrongKey = AudioCrypto.deriveKey("tablet", "wrongpass", "CZMQH38J")
        assertNull(AudioCrypto.decryptChunk(wrongKey, enc))
        assertFalse(enc.contentEquals(pcm))
    }
}
