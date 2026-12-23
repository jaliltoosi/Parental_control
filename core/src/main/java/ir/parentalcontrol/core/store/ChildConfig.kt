package ir.parentalcontrol.core.store

/**
 * تنظیمات قابل‌ارسال برای هر فرزند (ذخیره‌شده رمزگذاری‌شده روی گوشی والدین و
 * قابل اعمال روی گوشی فرزند از طریق اتصال P2P):
 *  - سقف‌های هشدار زمان صفحه و شبکه‌های اجتماعی
 *  - دسته‌بندی خودکار سایت‌های نامناسب و فعال بودن سرویس پایش
 *  - فهرست شبکه‌های اجتماعی تحت پایش و فهرست سایت‌های نامناسب (برای هشدار)
 */
data class ChildConfig(
    val screenLimitMin: Int = 240,
    val socialLimitMin: Int = 120,
    val blockCategories: Boolean = true,
    val monitoringEnabled: Boolean = true,
    val socialPackages: Set<String> = emptySet(),
    val blocklist: Set<String> = emptySet()
)
