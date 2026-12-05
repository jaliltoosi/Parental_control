package ir.parentalcontrol.core.util

/**
 * ابزار پردازش دامنه‌ها و تشخیص سایت‌های نامناسب.
 *
 * نکته: این فهرست «دسته‌بندی» است نه فهرست تقلبی؛ مرجع شفاف و قابل ویرایش والدین
 * در تنظیمات نگهداری می‌شود و والد می‌تواند آن را تغییر دهد.
 */
object DomainUtil {

    /** کلیدهای دسته‌بندی (فقط برای هشدار و ثبت «تلاش»، نه برای رهگیری کاربر) */
    val defaultCategoryKeywords: Set<String> = setOf(
        "porn", "xxx", "adult", "sex", "dating", "gambling",
        "casino", "bet", "drugs", "nude", "escort"
    )

    /** استخراج میزبان تمیز از متن آدرس نوار مرورگر */
    fun normalizeHost(raw: String): String? {
        var s = raw.trim().lowercase()
        if (s.isEmpty()) return null
        // حذف طرح‌های غیرمرورگری
        val lower = s
        if (lower.startsWith("about:") || lower.startsWith("chrome://") ||
            lower.startsWith("chrome-extension:") || lower.startsWith("file:") ||
            lower.startsWith("data:") || lower.startsWith("intent:") ||
            lower.startsWith("javascript:") || lower.startsWith("view-source:")
        ) return null

        s = s.substringAfter("://", s)
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        // هرگز چیزی که ممکن است ایمیل یا اطلاعات ورود باشد ذخیره نمی‌شود
        if (s.contains('@')) return null
        if (s.contains(':')) s = s.substringBefore(':') // پورت
        s = s.removePrefix("www.")
        if (s.isEmpty() || !s.contains('.')) return null
        // اعتبارسنجی ساده: حروف/ارقام و خط تیره و نقطه
        if (!s.all { it.isLetterOrDigit() || it == '-' || it == '.' }) return null
        if (s.startsWith(".") || s.endsWith(".") || s.contains("..")) return null
        return s
    }

    /** بررسی عضویت در فهرست مسدود والدین (مطابقت با پسوند دامنه) */
    fun matchesList(host: String, list: Set<String>): Boolean =
        list.any { entry ->
            val e = entry.trim().lowercase().removePrefix("www.")
            e.isNotEmpty() && (host == e || host.endsWith(".$e"))
        }

    /** بررسی دسته‌بندی نامناسب با کلیدواژه‌های پیش‌فرض یا فهرست والد */
    fun isBlocked(host: String, userBlocks: Set<String>, useCategories: Boolean = true): Boolean {
        if (matchesList(host, userBlocks)) return true
        if (!useCategories) return false
        // تطبیق کلیدواژه‌ای روی اجزای دامنه (مثلاً casino.example.com یا xx-porn-site.com)
        val lower = host.lowercase()
        return defaultCategoryKeywords.any { keyword ->
            lower.split('.', '-', '_').any { part -> part.contains(keyword) } ||
                lower.contains(keyword)
        }
    }

    /** نمایش کوتاه دامنه برای لیست‌ها */
    fun shortLabel(host: String): String =
        host.removePrefix("www.").let { if (it.length > 34) it.take(31) + "…" else it }
}
