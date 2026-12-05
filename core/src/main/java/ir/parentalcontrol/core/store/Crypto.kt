package ir.parentalcontrol.core.store

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * رمزنگاری AES-256-GCM با کلید سخت‌افزاری Android Keystore.
 *
 * - کلید هرگز از Keystore خارج نمی‌شود (امنیت سخت‌افزاری).
 * - ساختار فایل: ۱۲ بایت IV + متن رمزشده.
 * - برای هر بار نوشتن، IV تصادفی جدید تولید می‌شود.
 */
object AesCipher {

    private const val ALIAS = "pc_reports_aes_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain)
        return iv + encrypted
    }

    fun decrypt(data: ByteArray): ByteArray {
        require(data.size > IV_SIZE) { "داده رمزشده نامعتبر است" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(TAG_BITS, data, 0, IV_SIZE)
        )
        return cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false) // پایش باید بدون قفل بودن دستگاه کار کند
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}

/** ذخیره‌ساز امن تنظیمات (SharedPreferences با رشته‌های رمزگذاری‌شده) */
class SecurePrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("pc_secure", Context.MODE_PRIVATE)

    fun putString(key: String, value: String) {
        prefs.edit().putString(key, AesCipher.encrypt(value.toByteArray(Charsets.UTF_8))?.let {
            android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)
        }).apply()
    }

    fun getString(key: String, default: String? = null): String? {
        val encoded = prefs.getString(key, null) ?: return default
        return try {
            val bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
            String(AesCipher.decrypt(bytes), Charsets.UTF_8)
        } catch (e: Exception) {
            default
        }
    }

    fun putInt(key: String, value: Int) = prefs.edit().putInt(key, value).apply()
    fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    fun putBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)

    fun putLong(key: String, value: Long) = prefs.edit().putLong(key, value).apply()
    fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    fun putStringSet(key: String, value: Set<String>) {
        // رمزگذاری هر مقدار برای جلوگیری از خواندن مستقیم
        prefs.edit().putStringSet(key, value.map { item ->
            android.util.Base64.encodeToString(
                AesCipher.encrypt(item.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP
            )
        }.toSet()).apply()
    }

    fun getStringSet(key: String, default: Set<String> = emptySet()): Set<String> {
        val encoded = prefs.getStringSet(key, null) ?: return default
        return encoded.mapNotNull { item ->
            try {
                String(
                    AesCipher.decrypt(android.util.Base64.decode(item, android.util.Base64.NO_WRAP)),
                    Charsets.UTF_8
                )
            } catch (e: Exception) {
                null
            }
        }.toSet()
    }
}
