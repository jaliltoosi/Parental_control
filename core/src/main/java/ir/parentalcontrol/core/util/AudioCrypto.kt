package ir.parentalcontrol.core.util

import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * رمزنگاری جریان زندهٔ صدای محیط (PCM) بین گوشی فرزند و گوشی والدین.
 * کلید AES-256 یک‌بار از «نام کاربری و رمز عبور والدین» + UID گوشی فرزند ساخته
 * می‌شود و هر بستهٔ صوتی با IV تازه و AES-GCM رمزگذاری می‌شود.
 * صدا هیچ‌جا ذخیره نمی‌شود و فقط در حافظهٔ لحظه‌ای پخش می‌گردد.
 */
object AudioCrypto {

    const val CHUNK_SIZE = 2048
    const val SAMPLE_RATE = 16000
    const val IV_SIZE = 12
    const val TAG_SIZE = 16
    const val ENCRYPTED_CHUNK_SIZE = IV_SIZE + CHUNK_SIZE + TAG_SIZE

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val ITERATIONS = 20_000
    private const val KEY_BITS = 256

    fun deriveKey(username: String, password: String, uid: String): SecretKeySpec {
        val spec = PBEKeySpec(
            "$username:$password".toCharArray(),
            "pc-audio:${ShareUid.normalize(uid)}".toByteArray(Charsets.UTF_8),
            ITERATIONS,
            KEY_BITS
        )
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encryptChunk(key: SecretKeySpec, plain: ByteArray): ByteArray? {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.iv + cipher.doFinal(plain)
        } catch (e: Exception) {
            null
        }
    }

    fun decryptChunk(key: SecretKeySpec, data: ByteArray): ByteArray? {
        if (data.size <= IV_SIZE + TAG_SIZE) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BITS, data, 0, IV_SIZE)
            )
            cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
        } catch (e: Exception) {
            null
        }
    }
}
