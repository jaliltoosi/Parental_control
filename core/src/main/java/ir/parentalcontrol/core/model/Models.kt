package ir.parentalcontrol.core.model

/**
 * مدل‌های داده گزارش‌ها (دسته‌بندی‌شده).
 *
 * داده‌ها فقط روی همین دستگاه و به‌صورت رمزگذاری‌شده ذخیره می‌شوند. متن پیام‌های چت
 * و متن جست‌وجوها (با اطلاع والدین و از طریق سرویس دسترسی‌پذیری) ثبت می‌شود؛
 * رمزهای عبور، اطلاعات بانکی، تصاویر و فایل‌ها هرگز ذخیره نمی‌شوند.
 */

/** حداکثر زمان‌های دقیق نگه‌داشته‌شده برای هر برنامه/دامنه در یک روز (کم‌حجم‌سازی) */
const val MAX_TIMELINE_POINTS = 40

/** حداکثر تعداد پیام‌های چت و جست‌وجوهای نگهداری‌شده در هر روز */
const val MAX_CHAT_MESSAGES_PER_DAY = 2000
const val MAX_SEARCHES_PER_DAY = 500

/** حداکثر طول متن ذخیره‌شده برای هر پیام چت یا جست‌وجو */
const val MAX_CHAT_TEXT_LEN = 2000

/** مصرف یک برنامه در یک روز */
data class AppUsage(
    val pkg: String,
    val label: String,
    val usageMs: Long,
    val opens: Int,
    val firstOpenAt: Long,
    val lastOpenAt: Long,
    /** زمان‌های دقیق باز شدن برنامه (حداکثر [MAX_TIMELINE_POINTS] مورد اخیر) */
    val openTimes: List<Long> = emptyList()
)

/** بازدید از یک دامنه در مرورگر (میزبان دامنه + مسیر لینک بدون پارامترها؛ بدون آدرس کامل) */
data class SiteVisit(
    val host: String,
    val visits: Int,
    val firstAt: Long,
    val lastAt: Long,
    /** تلاش برای ورود به سایت دسته‌بندی‌شده در فهرست مسدود */
    val blocked: Boolean = false,
    /** زمان‌های دقیق بازدید (حداکثر [MAX_TIMELINE_POINTS] مورد اخیر) */
    val times: List<Long> = emptyList(),
    /**
     * مسیر لینک‌های بازدیدشده در این دامنه (مثلاً نام کانال/گروه مانند `/channelname`).
     * فقط مسیر ثبت می‌شود؛ سایر پارامترها (توکن، شناسه اشتراک و …) و fragment هرگز ذخیره نمی‌شوند.
     * حداکثر [MAX_TIMELINE_POINTS] مورد اخیر نگه‌داشته می‌شود.
     */
    val links: List<String> = emptyList(),
    /**
     * عبارت‌های جست‌وجوشده در این دامنه (مثلاً `q=` در موتورهای جست‌وجو یا صفحه‌های جست‌وجوی سایت‌ها).
     * فقط پارامترهای استاندارد جست‌وجو استخراج می‌شوند (نه توکن، رمز یا سایر پارامترها).
     * حداکثر [MAX_TIMELINE_POINTS] مورد اخیر نگه‌داشته می‌شود.
     */
    val queries: List<String> = emptyList()
)

/** انواع هشدار — هرکدام کلید جداگانه برای جلوگیری از اعلان تکراری دارند */
object AlertType {
    const val SCREEN_LIMIT = "SCREEN_LIMIT"       // عبور از محدودیت زمان کل صفحه
    const val APP_LIMIT = "APP_LIMIT"             // عبور از محدودیت یک برنامه
    const val BLOCKED_SITE = "BLOCKED_SITE"       // تلاش برای ورود به سایت نامناسب
    const val ANON_MODE = "ANON_MODE"             // محدودیت ثبت تاریخچه در حالت ناشناس
    const val SERVICE_OFF = "SERVICE_OFF"         // غیرفعال شدن سرویس پایش یا دسترسی‌ها
    const val SUSPICIOUS = "SUSPICIOUS"           // فعالیت مشکوک
}

/** یک رکورد هشدار در یک روز */
data class AlertEntry(
    val at: Long,
    val type: String,
    val message: String,
    /** کلید یکتا برای هر دوره (مثلاً SCREEN_LIMIT@1405-12-04) تا تکرار نشود */
    val key: String
)

/** یادداشت رضایت‌مند (مثلاً نام کانال/گروهی که فرزند آگاهانه با خانواده به اشتراک گذاشته) */
data class NoteEntry(
    val at: Long,
    val text: String
)

/** یک متن چت ذخیره‌شده از صفحه پیام‌رسان (خوانده‌شده توسط سرویس دسترسی‌پذیری) */
data class ChatMessageEntry(
    val at: Long,
    val pkg: String,
    val appLabel: String,
    val text: String
)

/** یک متن جست‌وجوشده در پیام‌رسان‌ها/برنامه‌ها (از کادر جست‌وجوی صفحه) */
data class SearchEntry(
    val at: Long,
    val pkg: String,
    val appLabel: String,
    val query: String
)

/** گزارش یک روز — در یک فایل رمزگذاری‌شده جداگانه ذخیره می‌شود */
data class DailyReport(
    /** کلید مرتب‌شدنی: yyyy-MM-dd */
    val date: String,
    val updatedAt: Long,
    val screenTimeMs: Long = 0,
    val apps: List<AppUsage> = emptyList(),
    val sites: List<SiteVisit> = emptyList(),
    val alerts: List<AlertEntry> = emptyList(),
    val notes: List<NoteEntry> = emptyList(),
    /** متن پیام‌های چت ذخیره‌شده (محلی و رمزگذاری‌شده) */
    val messages: List<ChatMessageEntry> = emptyList(),
    /** متن جست‌وجوهای ثبت‌شده */
    val searches: List<SearchEntry> = emptyList(),
    /** تعداد نشست‌های شناسایی‌شده در حالت ناشناس */
    val anonSessions: Int = 0
) {
    fun appUsage(pkg: String): AppUsage? = apps.find { it.pkg == pkg }

    fun hasAlert(key: String): Boolean = alerts.any { it.key == key }

    /** تعداد تلاش‌های ثبت‌شده برای ورود به سایت‌های مسدود */
    val blockedAttempts: Int get() = sites.count { it.blocked }
}
