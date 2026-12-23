package ir.parentalcontrol.core

import ir.parentalcontrol.core.util.PhotoCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoCryptoTest {

    private val plain = ByteArray(1024) { (it % 251).toByte() }

    @Test
    fun encryptDecryptRoundTripWithSameCredentials() {
        val enc = PhotoCrypto.encrypt(plain, "parent", "secret123", "ABCD2345")
        assertNotNull(enc)
        val dec = PhotoCrypto.decrypt(enc!!, "parent", "secret123", "ABCD2345")
        assertArrayEquals(plain, dec)
    }

    @Test
    fun decryptFailsWithWrongPasswordOrUid() {
        val enc = PhotoCrypto.encrypt(plain, "parent", "secret123", "ABCD2345")!!
        assertNull(PhotoCrypto.decrypt(enc, "parent", "wrongpass", "ABCD2345"))
        assertNull(PhotoCrypto.decrypt(enc, "parent", "secret123", "WXYZ6789"))
    }

    @Test
    fun encryptUsesFreshIvEachTime() {
        val a = PhotoCrypto.encrypt(plain, "parent", "secret123", "ABCD-2345")!!
        val b = PhotoCrypto.encrypt(plain, "parent", "secret123", "ABCD-2345")!!
        assertFalse(a.contentEquals(b))
        // نرمال‌سازی UID با خط تیره یکسان است
        assertArrayEquals(plain, PhotoCrypto.decrypt(b, "parent", "secret123", "ABCD2345"))
    }
}
