package ir.parentalcontrol.core.store

import android.content.Context
import android.util.Base64
import ir.parentalcontrol.core.util.ShareUid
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

    /** نقش این گوشی: والدین (فقط مشاهده/مدیریت فرزندان) یا فرزند (پایش می‌شود) */
    var deviceRole: String
        get() {
            val r = prefs.getString(K_ROLE) ?: ""
            return if (r == ROLE_PARENT || r == ROLE_CHILD) r else ""
        }
        set(v) {
            prefs.putString(
                K_ROLE,
                when (v) {
                    ROLE_PARENT -> ROLE_PARENT
                    ROLE_CHILD -> ROLE_CHILD
                    else -> ""
                }
            )
        }

    val hasRole: Boolean
        get() = deviceRole == ROLE_PARENT || deviceRole == ROLE_CHILD

    val isParentRole: Boolean
        get() = deviceRole == ROLE_PARENT

    val isChildRole: Boolean
        get() = deviceRole == ROLE_CHILD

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

    /**
     * نام دلخواه نمایش‌داده‌شده برنامه (برای پنهان‌سازی نام اصلی).
     * خالی یعنی نام پیش‌فرض. در نوار ابزار، اعلان‌ها و همه جاهای داخل برنامه به‌کار می‌رود.
     */
    var appName: String
        get() = prefs.getString(K_APP_NAME) ?: ""
        set(v) = prefs.putString(K_APP_NAME, v.trim().take(MAX_APP_NAME_LEN))

    /** شاخص نام/نمایش آیکون در صفحه اصلی — فهرست در [ir.parentalcontrol.app.util.LauncherName] (۵ = مخفی) */
    var launcherNameIndex: Int
        get() = prefs.getInt(K_LAUNCHER_NAME, 0)
        set(v) = prefs.putInt(K_LAUNCHER_NAME, v.coerceIn(0, LAUNCHER_HIDDEN_INDEX))

    /** حالت مخفی کامل: آیکون، اعلان دائمی، کارت برنامه‌های اخیر و کاشی تنظیمات سریع پنهان‌اند */
    val isHiddenMode: Boolean
        get() = launcherNameIndex == LAUNCHER_HIDDEN_INDEX

    /** آخرین اندیس آیکون غیرمخفی (۰ تا ۴) برای بازگردانی پس از خاموش کردن «اجرای مخفی» */
    var launcherVisibleIndex: Int
        get() = prefs.getInt(K_LAUNCHER_VISIBLE, 0).coerceIn(0, 4)
        set(v) = prefs.putInt(K_LAUNCHER_VISIBLE, v.coerceIn(0, 4))

    /** نام نمایشی برنامه: عبارت دلخواه والد، یا نام پیش‌فرض [defaultName] */
    fun displayNameOrDefault(defaultName: String): String {
        val custom = appName
        return if (custom.isEmpty()) defaultName else custom
    }

    /**
     * حساب والدینی که مجاز به مشاهده زنده صفحه این گوشی است.
     * نام کاربری ذخیره می‌شود و رمز فقط به‌صورت هش PBKDF2 با نمک تصادفی نگهداری می‌شود.
     */
    var parentUsername: String
        get() = prefs.getString(K_PARENT_USERNAME) ?: ""
        set(v) = prefs.putString(K_PARENT_USERNAME, v.trim().take(MAX_PARENT_USER_LEN))

    /** تعیین/تغییر حساب والدین (نام کاربری + رمز عبور) */
    fun setParentAccount(username: String, password: String) {
        val clean = username.trim().take(MAX_PARENT_USER_LEN)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashSecret(password, salt)
        prefs.putString(K_PARENT_USERNAME, clean)
        prefs.putString(K_PARENT_PASS_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
        prefs.putString(K_PARENT_PASS_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
    }

    fun hasParentAccount(): Boolean =
        parentUsername.isNotEmpty() && !prefs.getString(K_PARENT_PASS_HASH).isNullOrEmpty()

    /** بررسی نام کاربری و رمز عبور والدین (برای احراز هویت نمایش زنده صفحه) */
    fun verifyParentAccount(username: String, password: String): Boolean {
        val savedUser = parentUsername
        if (savedUser.isEmpty() || username.trim() != savedUser) return false
        val saltB64 = prefs.getString(K_PARENT_PASS_SALT) ?: return false
        val hashB64 = prefs.getString(K_PARENT_PASS_HASH) ?: return false
        return try {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expected = Base64.decode(hashB64, Base64.NO_WRAP)
            val actual = hashSecret(password, salt)
            java.security.MessageDigest.isEqual(expected, actual)
        } catch (e: Exception) {
            false
        }
    }

    // ---------- کنترل‌های نمایش‌داده‌شده در صفحهٔ تنظیمات ----------

    /** آیا والدین تاکنون فهرست کنترل‌های تنظیمات را سفارشی کرده‌اند؟ */
    val hasSavedControls: Boolean
        get() = prefs.getBoolean(K_CONTROLS_SAVED, false)

    /** یک‌بار مهاجرت افزودن کنترل‌های جدید (مثل گزارش عملکرد فرزند) به فهرست ذخیره‌شده */
    var controlsMigratedV2: Boolean
        get() = prefs.getBoolean(K_CONTROLS_MIGRATED_V2, false)
        set(v) = prefs.putBoolean(K_CONTROLS_MIGRATED_V2, v)

    /** آیا کاربر روی گوشی فرزند اشتراک زندهٔ صفحه را روشن کرده تا پس از به‌روزرسانی خودکار ادامه یابد؟ */
    var screenShareActive: Boolean
        get() = prefs.getBoolean(K_SCREEN_SHARE_ACTIVE, false)
        set(v) = prefs.putBoolean(K_SCREEN_SHARE_ACTIVE, v)

    /** شناسهٔ کنترل‌هایی که باید در صفحهٔ تنظیمات نمایش داده شوند */
    var enabledControls: Set<String>
        get() = prefs.getStringSet(K_CONTROLS)
        set(v) {
            prefs.putStringSet(K_CONTROLS, v)
            prefs.putBoolean(K_CONTROLS_SAVED, true)
        }

    /** شناسه اتصال (UID) یکتای این گوشی؛ یک بار تولید و ماندگار می‌شود */
    val shareUid: String
        get() {
            val existing = prefs.getString(K_SHARE_UID) ?: ""
            if (ShareUid.isValid(existing)) return existing
            val created = ShareUid.generate()
            prefs.putString(K_SHARE_UID, created)
            return created
        }

    /**
     * فاصلهٔ اسکرین‌شات خودکار در حین فعال بودن «اشتراک زندهٔ صفحه» روی گوشی فرزند
     * (دقیقه؛ ۰ = خاموش). اسکرین‌شات‌ها موقتاً رمزگذاری‌شده روی گوشی فرزند می‌مانند و
     * هنگام اتصال گوشی والد به گالری خصوصی والدین منتقل می‌شوند.
     */
    var autoScreenshotIntervalMin: Int
        get() = prefs.getInt(K_AUTO_SCREENSHOT_MIN, DEFAULT_AUTO_SHOT_MIN).coerceIn(0, 24 * 60)
        set(v) = prefs.putInt(K_AUTO_SCREENSHOT_MIN, v.coerceIn(0, 24 * 60))

    /**
     * مقدار پیش‌فرض «اسکرین‌شات خودکار هر ۵ دقیقه» را یک‌بار اعمال می‌کند
     * (هم برای نصب تازه و هم برای نصب‌های قبلی که مقدار قدیمی ۱ دقیقه/خاموش داشتند).
     * پس از آن اگر والدین مقدار را تغییر دهند دیگر بازنویسی نمی‌شود.
     */
    fun ensureDefaultAutoShot() {
        if (!prefs.getBoolean(K_AUTO_SHOT_DEFAULT_V2_DONE, false)) {
            prefs.putInt(K_AUTO_SCREENSHOT_MIN, DEFAULT_AUTO_SHOT_MIN)
            prefs.putBoolean(K_AUTO_SHOT_DEFAULT_V2_DONE, true)
        }
    }

    /** آخرین شناسه اتصال (UID) و نام کاربری واردشده در صفحه «مشاهده صفحه فرزند» */
    var viewerUid: String
        get() = prefs.getString(K_VIEWER_UID) ?: ""
        set(v) = prefs.putString(K_VIEWER_UID, ShareUid.normalize(v).take(16))

    var viewerUsername: String
        get() = prefs.getString(K_VIEWER_USERNAME) ?: ""
        set(v) = prefs.putString(K_VIEWER_USERNAME, v.trim().take(MAX_PARENT_USER_LEN))

    // ---------- پروفایل فرزندان برای نمایش زنده صفحه ----------

    /**
     * فهرست فرزندان ذخیره‌شده برای مشاهده زنده صفحه.
     * نام، UID، نام کاربری و رمز عبور هر فرزند به‌صورت یک رشتهٔ رمزگذاری‌شده
     * (AES-256-GCM در SecurePrefs) نگهداری می‌شود تا والدین بدون تایپ دوباره
     * بتوانند صفحه گوشی هر فرزند را ببینند.
     */
    fun childProfiles(): List<ChildProfile> {
        val raw = prefs.getString(K_CHILDREN) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = line.split(':')
            if (parts.size != 5) return@mapNotNull null
            try {
                ChildProfile(
                    id = decodeField(parts[0]),
                    name = decodeField(parts[1]),
                    uid = decodeField(parts[2]),
                    username = decodeField(parts[3]),
                    password = decodeField(parts[4])
                )
            } catch (e: Exception) {
                null
            }
        }
    }

    /** افزودن فرزند جدید یا به‌روزرسانی فرزند موجود (بر اساس id) */
    fun upsertChildProfile(profile: ChildProfile) {
        val clean = profile.copy(
            name = profile.name.trim().take(MAX_CHILD_NAME_LEN),
            uid = ShareUid.normalize(profile.uid),
            username = profile.username.trim().take(MAX_PARENT_USER_LEN),
            password = profile.password
        )
        val list = childProfiles().toMutableList()
        val index = list.indexOfFirst { it.id == clean.id }
        if (index >= 0) list[index] = clean else list.add(clean)
        writeChildProfiles(list)
    }

    /** حذف فرزند ذخیره‌شده (و تنظیمات اختصاصی او روی گوشی والدین) */
    fun deleteChildProfile(id: String) {
        writeChildProfiles(childProfiles().filterNot { it.id == id })
        deleteChildConfig(id)
    }

    // ---------- تنظیمات اختصاصی هر فرزند (روی گوشی والدین) ----------

    /** تنظیمات فعلی همین گوشی به‌صورت [ChildConfig] (برای ارسال از گوشی فرزند به والدین) */
    fun currentConfig(): ChildConfig = ChildConfig(
        screenLimitMin = screenDailyLimitMin,
        socialLimitMin = socialDailyLimitMin,
        blockCategories = blockCategoriesEnabled,
        monitoringEnabled = monitoringEnabled,
        socialPackages = socialPackages,
        blocklist = blocklist
    )

    /** اعمال یک [ChildConfig] روی تنظیمات همین گوشی (روی گوشی فرزند) */
    fun applyConfig(config: ChildConfig) {
        screenDailyLimitMin = config.screenLimitMin
        socialDailyLimitMin = config.socialLimitMin
        blockCategoriesEnabled = config.blockCategories
        monitoringEnabled = config.monitoringEnabled
        setSocialPackages(config.socialPackages)
        setBlocklist(config.blocklist)
    }

    fun hasChildConfig(childId: String): Boolean = readChildConfigs().containsKey(childId)

    /** تنظیمات ذخیره‌شدهٔ یک فرزند؛ اگر ذخیره نشده باشد، تنظیمات پیش‌فرض/همین گوشی برمی‌گردد */
    fun childConfig(childId: String): ChildConfig {
        readChildConfigs()[childId]?.let { return it }
        return ChildConfig(
            screenLimitMin = screenDailyLimitMin,
            socialLimitMin = socialDailyLimitMin,
            blockCategories = blockCategoriesEnabled,
            monitoringEnabled = monitoringEnabled,
            socialPackages = defaultSocialPackages,
            blocklist = emptySet()
        )
    }

    fun saveChildConfig(childId: String, config: ChildConfig) {
        val clean = config.copy(
            screenLimitMin = config.screenLimitMin.coerceIn(10, 24 * 60),
            socialLimitMin = config.socialLimitMin.coerceIn(5, 24 * 60),
            socialPackages = config.socialPackages.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            blocklist = config.blocklist.map { it.trim().lowercase().removePrefix("www.") }
                .filter { it.isNotEmpty() }.toSet()
        )
        val map = readChildConfigs().toMutableMap()
        map[childId] = clean
        writeChildConfigs(map)
    }

    fun deleteChildConfig(childId: String) {
        val map = readChildConfigs()
        if (!map.containsKey(childId)) return
        writeChildConfigs(map - childId)
    }

    private fun readChildConfigs(): Map<String, ChildConfig> {
        val raw = prefs.getString(K_CHILD_CONFIGS) ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return raw.split('\n').mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val p = line.split('|')
            if (p.size != 7) return@mapNotNull null
            try {
                decodeField(p[0]) to ChildConfig(
                    screenLimitMin = p[1].toIntOrNull() ?: 240,
                    socialLimitMin = p[2].toIntOrNull() ?: 120,
                    blockCategories = p[3] == "1",
                    monitoringEnabled = p[4] == "1",
                    socialPackages = decodeSet(p[5]),
                    blocklist = decodeSet(p[6])
                )
            } catch (e: Exception) {
                null
            }
        }.toMap()
    }

    private fun writeChildConfigs(map: Map<String, ChildConfig>) {
        val raw = map.entries.joinToString("\n") { (id, c) ->
            listOf(
                encodeField(id),
                c.screenLimitMin.toString(),
                c.socialLimitMin.toString(),
                if (c.blockCategories) "1" else "0",
                if (c.monitoringEnabled) "1" else "0",
                encodeSet(c.socialPackages),
                encodeSet(c.blocklist)
            ).joinToString("|")
        }
        prefs.putString(K_CHILD_CONFIGS, raw)
    }

    private fun encodeSet(set: Set<String>): String =
        set.joinToString(",") { encodeField(it) }

    private fun decodeSet(value: String): Set<String> {
        if (value.isBlank()) return emptySet()
        return value.split(',').mapNotNull { item ->
            if (item.isBlank()) null else try {
                decodeField(item)
            } catch (e: Exception) {
                null
            }
        }.toSet()
    }

    private fun writeChildProfiles(list: List<ChildProfile>) {
        val raw = list.joinToString("\n") { p ->
            listOf(p.id, p.name, p.uid, p.username, p.password)
                .joinToString(":") { encodeField(it) }
        }
        prefs.putString(K_CHILDREN, raw)
    }

    private fun encodeField(value: String): String =
        java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decodeField(value: String): String =
        String(java.util.Base64.getUrlDecoder().decode(value), Charsets.UTF_8)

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

    /** آیا کاربر باید در اولین ورود، رمز پیش‌فرض را به رمز دلخواه تغییر دهد؟ */
    var pinResetRequired: Boolean
        get() = prefs.getBoolean(K_PIN_RESET_REQUIRED, false)
        set(v) = prefs.putBoolean(K_PIN_RESET_REQUIRED, v)

    /**
     * رمز پیش‌فرض «123» را یک‌بار اعمال می‌کند و کاربر را ملزم می‌کند در اولین
     * ورود رمز را عوض کند. برای نصب تازه و همچنین یک‌بار پس از به‌روزرسانی
     * نسخه‌های قبلی (که رمز آن‌ها ممکن است فراموش شده باشد) اجرا می‌شود.
     */
    fun ensureDefaultPin() {
        if (!prefs.getBoolean(K_PIN_DEFAULT_V2_DONE, false)) {
            setPin(DEFAULT_PIN)
            pinResetRequired = true
            clearPinFailures()
            prefs.putBoolean(K_PIN_DEFAULT_V2_DONE, true)
        } else if (!hasPin()) {
            setPin(DEFAULT_PIN)
            pinResetRequired = true
            clearPinFailures()
        }
    }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashSecret(pin, salt)
        prefs.putString(K_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
        prefs.putString(K_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
        pinResetRequired = false
    }

    fun verifyPin(pin: String): Boolean {
        val saltB64 = prefs.getString(K_PIN_SALT) ?: return false
        val hashB64 = prefs.getString(K_PIN_HASH) ?: return false
        return try {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expected = Base64.decode(hashB64, Base64.NO_WRAP)
            val actual = hashSecret(pin, salt)
            java.security.MessageDigest.isEqual(expected, actual)
        } catch (e: Exception) {
            false
        }
    }

    /** مدت باقی‌مانده قفل ورود پس از تلاش‌های ناموفق (میلی‌ثانیه؛ ۰ = بدون قفل) */
    fun pinLockRemainingMs(): Long {
        val remaining = prefs.getLong(K_PIN_LOCK_UNTIL, 0L) - System.currentTimeMillis()
        return if (remaining > 0) remaining else 0L
    }

    /**
     * ثبت یک تلاش ناموفق رمز. پس از [MAX_PIN_ATTEMPTS] تلاش، ورود برای مدت
     * تصاعدی (۱، ۲، ۴، ۸ و حداکثر ۱۶ دقیقه) قفل می‌شود.
     * @return مدت قفل جدید (۰ = هنوز به سقف نرسیده)
     */
    fun registerPinFailure(): Long {
        val count = prefs.getInt(K_PIN_FAIL_COUNT, 0) + 1
        prefs.putInt(K_PIN_FAIL_COUNT, count)
        if (count < MAX_PIN_ATTEMPTS) return 0L
        val exponent = (count - MAX_PIN_ATTEMPTS).coerceAtMost(MAX_PIN_LOCK_DOUBLINGS)
        val lockMs = PIN_LOCK_BASE_MS shl exponent
        prefs.putLong(K_PIN_LOCK_UNTIL, System.currentTimeMillis() + lockMs)
        return lockMs
    }

    /** پس از ورود موفق، شمارنده تلاش‌های ناموفق و قفل پاک می‌شود */
    fun clearPinFailures() {
        prefs.putInt(K_PIN_FAIL_COUNT, 0)
        prefs.putLong(K_PIN_LOCK_UNTIL, 0L)
    }

    private fun hashSecret(secret: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
    }

    fun clearAllReportsHint(): String = "همه گزارش‌ها حذف می‌شوند؛ این عمل برگشت‌پذیر نیست."

    companion object {
        const val DEFAULT_SCREEN_LIMIT_MIN = 240
        const val DEFAULT_SOCIAL_LIMIT_MIN = 120
        private const val ITERATIONS = 120_000

        /** حداکثر طول نام دلخواه برنامه */
        private const val MAX_APP_NAME_LEN = 40

        private const val K_SCREEN_LIMIT = "screen_limit_min"
        private const val K_SOCIAL_LIMIT = "social_limit_min"
        private const val K_ONBOARDING = "onboarding_done"
        private const val K_ROLE = "device_role"

        /** نقش‌های گوشی: والدین (بدون پایش) و فرزند (تحت پایش) */
        const val ROLE_PARENT = "parent"
        const val ROLE_CHILD = "child"
        private const val K_MONITORING = "monitoring_enabled"
        private const val K_BIOMETRIC = "biometric_enabled"
        private const val K_BLOCK_CATEGORIES = "block_categories"
        private const val K_SOCIAL_PACKAGES = "social_packages"
        private const val K_BLOCKLIST = "blocklist"
        private const val K_PIN_HASH = "pin_hash"
        private const val K_PIN_SALT = "pin_salt"
        private const val K_PIN_FAIL_COUNT = "pin_fail_count"
        private const val K_PIN_LOCK_UNTIL = "pin_lock_until"
        private const val K_PIN_RESET_REQUIRED = "pin_reset_required"
        private const val K_PIN_DEFAULT_V2_DONE = "pin_default_v2_done"

        /** رمز پیش‌فرض والدین؛ در اولین ورود باید توسط کاربر تغییر کند */
        const val DEFAULT_PIN = "123"
        /** فاصلهٔ پیش‌فرض اسکرین‌شات خودکار در حین اشتراک زنده (دقیقه) */
        const val DEFAULT_AUTO_SHOT_MIN = 5

        /** سقف تلاش آزاد پیش از قفل موقت */
        private const val MAX_PIN_ATTEMPTS = 5
        private const val PIN_LOCK_BASE_MS = 60_000L
        private const val MAX_PIN_LOCK_DOUBLINGS = 4
        private const val K_APP_NAME = "app_display_name"
        private const val K_LAUNCHER_NAME = "launcher_name_index"
        private const val K_LAUNCHER_VISIBLE = "launcher_visible_index"
        private const val K_PARENT_USERNAME = "parent_username"
        private const val K_PARENT_PASS_SALT = "parent_pass_salt"
        private const val K_PARENT_PASS_HASH = "parent_pass_hash"
        private const val K_SHARE_UID = "share_uid"
        private const val K_VIEWER_UID = "viewer_uid"
        private const val K_VIEWER_USERNAME = "viewer_username"
        private const val K_CHILDREN = "child_profiles"
        private const val K_AUTO_SCREENSHOT_MIN = "auto_screenshot_interval_min"
        private const val K_AUTO_SHOT_DEFAULT_V2_DONE = "auto_shot_default_v2_done"
        private const val K_CHILD_CONFIGS = "child_configs"
        private const val K_CONTROLS = "settings_controls"
        private const val K_CONTROLS_SAVED = "settings_controls_saved"
        private const val K_CONTROLS_MIGRATED_V2 = "settings_controls_migrated_v2"
        private const val K_SCREEN_SHARE_ACTIVE = "screen_share_active"

        /** اندیس حالت مخفی کامل: بدون آیکون، اعلان دائمی، کارت برنامه‌های اخیر و کاشی تنظیمات سریع */
        const val LAUNCHER_HIDDEN_INDEX = 5

        /** حداکثر طول نام کاربری والدین (برای نمایش زنده صفحه) */
        const val MAX_PARENT_USER_LEN = 32

        /** حداکثر طول نام فرزند در فهرست فرزندان ذخیره‌شده */
        const val MAX_CHILD_NAME_LEN = 40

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
