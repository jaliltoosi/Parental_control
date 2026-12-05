package ir.parentalcontrol.core.store

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * تنظیمات والدین + قفل رمز عبور.
 *
 * - رمز عبور به‌صورت PBKDF2-HMAC-SHA256 با نمک تصادفی و ۱۲۰ هزار تکرار ذخیره می‌شود
 *   (هرگز رمز خام ذخیره نمی‌شود؛ حمله آفلاین روی آن عملاً غیرممکن است).
 * - فهرست برنامه‌ها/دامنه‌ها رمزگذاری‌شده در SecurePrefs نگهداری می‌شوند.
 */
class SettingsStore(context: Context) {

    private val prefs = SecurePrefs(context)

    var screenDailyLimitMin: Int
        get() = prefs.getInt(K_SCREEN_LIMIT, DEFAULT_SCREEN_LIMIT_MIN)
        set(v) = prefs.putInt(K_SCREEN_LIMIT, v.coerceIn(10, 24 * 60))

    var socialDailyLimitMin: Int
        get() = prefs.getInt(K_SOCIAL_LIMIT, DEFAULT_SOCIAL_LIMIT_MIN)
        set(v) = prefs.putInt(K_SOCIAL_LIMIT, v.coerceIn(5, 24 * 60))

    var onboardingDone: Boolean
        get() = prefs.getBoolean(K_ONBOARDING, false)
        set(v) = prefs.putBoolean(K_ONBOARDING, v)

    var monitoringEnabled: Boolean
        get() = prefs.getBoolean(K_MONITORING, true)
        set(v) = prefs.putBoolean(K_MONITORING, v)

    var biometricEnabled: Boolean
        get() = prefs.getBoolean(K_BIOMETRIC, true)
        set(v) = prefs.putBoolean(K_BIOMETRIC, v)

    var blockCategoriesEnabled: Boolean
        get() = prefs.getBoolean(K_BLOCK_CATEGORIES, true)
        set(v) = prefs.putBoolean(K_BLOCK_CATEGORIES, v)

    /** بسته‌های برنامه‌های اجتماعی زیر پایش */
    val socialPackages: Set<String>
        get() = prefs.getStringSet(K_SOCIAL_PACKAGES) ?: defaultSocialPackages

    fun setSocialPackages(packages: Set<String>) =
        prefs.putStringSet(K_SOCIAL_PACKAGES, packages)

    /** دامنه‌های مسدودشده توسط والدین */
    val blocklist: Set<String>
        get() = prefs.getStringSet(K_BLOCKLIST) ?: emptySet()

    fun setBlocklist(items: Set<String>) = prefs.putStringSet(K_BLOCKLIST, items)

    // ---------- رمز عبور والدین ----------

    fun hasPin(): Boolean = prefs.getString(K_PIN_HASH) != null

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashPin(pin, salt)
        prefs.putString(K_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
        prefs.putString(K_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
    }

    fun verifyPin(pin: String): Boolean {
        val saltB64 = prefs.getString(K_PIN_SALT) ?: return false
        val hashB64 = prefs.getString(K_PIN_HASH) ?: return false
        return try {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expected = Base64.decode(hashB64, Base64.NO_WRAP)
            val actual = hashPin(pin, salt)
            expected.contentEquals(actual)
        } catch (e: Exception) {
            false
        }
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
    }

    fun clearAllReportsHint(): String = "همه گزارش‌ها حذف می‌شوند؛ این عمل برگشت‌پذیر نیست."

    companion object {
        const val DEFAULT_SCREEN_LIMIT_MIN = 240
        const val DEFAULT_SOCIAL_LIMIT_MIN = 120
        private const val ITERATIONS = 120_000

        private const val K_SCREEN_LIMIT = "screen_limit_min"
        private const val K_SOCIAL_LIMIT = "social_limit_min"
        private const val K_ONBOARDING = "onboarding_done"
        private const val K_MONITORING = "monitoring_enabled"
        private const val K_BIOMETRIC = "biometric_enabled"
        private const val K_BLOCK_CATEGORIES = "block_categories"
        private const val K_SOCIAL_PACKAGES = "social_packages"
        private const val K_BLOCKLIST = "blocklist"
        private const val K_PIN_HASH = "pin_hash"
        private const val K_PIN_SALT = "pin_salt"

        /** بسته‌های پیش‌فرض شبکه‌های اجتماعی پرکاربرد ایرانی و جهانی */
        val defaultSocialPackages: Set<String> = setOf(
            "ir.eitaa.messenger",          // ایتا
            "com.mahdiyar.bale",           // بله
            "com.shad.child",              // شاد
            "org.telegram.messenger",      // تلگرام
            "org.telegram.messenger.web",
            "com.whatsapp",                // واتساپ
            "com.whatsapp.w4b"
        )
    }
}
