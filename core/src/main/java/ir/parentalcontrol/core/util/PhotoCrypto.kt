package ir.parentalcontrol.core.util

import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * رمزنگاری انتقال عکس/اسکرین‌شات بین گوشی فرزند و گوشی والد روی شبکهٔ محلی.
 *
 * کلید AES-256 از «نام کاربری و رمز عبور والدین» و «UID گوشی فرزند» با
 * PBKDF2-HMAC-SHA256 ساخته می‌شود؛ بنابراین فقط گوشی والدی که همان حساب والدین
 * و UID را دارد می‌تواند عکس را رمزگشایی کند. خروجی: ۱۲ بایت IV + متن رمزشده.
 */
object PhotoCrypto {

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    private const val ITERATIONS = 20_000
    private const val KEY_BITS = 256
    private const val KEY_CACHE_MAX = 8

    private data class KeyId(val user: String, val pass: String, val uid: String)

    // کش کوچک کلید مشتق‌شده در حافظهٔ همین فرآیند (PBKDF2 هر فریم/فایل تکرار نشود)
    private val keyCache = object : LinkedHashMap<KeyId, SecretKeySpec>(KEY_CACHE_MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<KeyId, SecretKeySpec>?): Boolean =
            size > KEY_CACHE_MAX
    }
    private val keyCacheLock = Any()

    fun clearCache() {
        synchronized(keyCacheLock) { keyCache.clear() }
    }

    fun encrypt(plain: ByteArray, username: String, password: String, uid: String): ByteArray? {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key(username, password, uid))
            cipher.iv + cipher.doFinal(plain)
        } catch (e: Exception) {
            null
        }
    }

    fun decrypt(data: ByteArray, username: String, password: String, uid: String): ByteArray? {
        if (data.size <= IV_SIZE) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(username, password, uid),
                GCMParameterSpec(TAG_BITS, data, 0, IV_SIZE)
            )
            cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
        } catch (e: Exception) {
            null
        }
    }

    private fun key(username: String, password: String, uid: String): SecretKeySpec {
        val normalizedUid = ShareUid.normalize(uid)
        val id = KeyId(username, password, normalizedUid)
        synchronized(keyCacheLock) {
            keyCache[id]?.let { return it }
        }
        val spec = PBEKeySpec(
            "$username:$password".toCharArray(),
            "pc-photo:$normalizedUid".toByteArray(Charsets.UTF_8),
            ITERATIONS,
            KEY_BITS
        )
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        val derived = SecretKeySpec(raw, "AES")
        synchronized(keyCacheLock) { keyCache[id] = derived }
        return derived
    }
}
