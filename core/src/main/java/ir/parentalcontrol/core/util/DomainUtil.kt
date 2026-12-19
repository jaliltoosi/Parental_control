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
        // تطبیق کلیدواژه‌ای فقط روی «اجزای کامل» دامنه (مثلاً casino.example.com یا xx-porn-site.com)
        // تا دامنه‌های سالم مثل better.com یا sussex.com اشتباهاً مسدود نشوند.
        val lower = host.lowercase()
        val parts = lower.split('.', '-', '_')
        return defaultCategoryKeywords.any { keyword -> parts.any { it == keyword } }
    }

    /** نمایش کوتاه دامنه برای لیست‌ها */
    fun shortLabel(host: String): String =
        host.removePrefix("www.").let { if (it.length > 34) it.take(31) + "…" else it }

    // ---------- استخراج عبارت جست‌وجو از آدرس ----------

    private val searchKeys = listOf(
        "q", "query", "search", "search_query", "searchtext", "text", "term",
        "keyword", "keywords", "k", "wd"
    )

    private val searchHosts = listOf(
        "bing.com", "yahoo.com", "duckduckgo.com", "yandex.com", "yandex.ru", "ya.ru",
        "search.brave.com", "brave.com", "ecosia.org", "startpage.com", "ask.com",
        "baidu.com", "qwant.com", "aparat.com", "digikala.com", "torob.com"
    )

    /**
     * استخراج «عبارت جست‌وجو» از آدرس صفحه (فقط پارامترهای استاندارد جست‌وجو).
     *
     * برای جلوگیری از ثبت اطلاعات حساس، فقط روی موتورهای جست‌وجوی شناخته‌شده یا
     * مسیرهایی که شامل `search` هستند انجام می‌شود و فقط پارامترهایی مثل
     * `q` / `query` / `search` / `text` خوانده می‌شوند. توکن، رمز و سایر پارامترها هرگز ثبت نمی‌شوند.
     */
    fun extractSearchQuery(raw: String): String? {
        val withoutFragment = raw.trim().substringBefore('#')
        val qIndex = withoutFragment.indexOf('?')
        if (qIndex < 0) return null
        val host = normalizeHost(withoutFragment) ?: return null

        val afterScheme = withoutFragment.substringAfter("://", withoutFragment)
        val path = afterScheme.substringBefore('?').substringAfter('/', "").lowercase()
        val isKnownSearchHost = host.startsWith("google.") ||
            host.contains(".google.") ||
            searchHosts.any { host == it || host.endsWith(".$it") }
        val isSearchPath = path.contains("search") || path.contains("جستجو") || path.contains("جست‌وجو")
        if (!isKnownSearchHost && !isSearchPath) return null

        val keys = if (host.contains("yahoo.")) searchKeys + "p" else searchKeys
        val params = withoutFragment.substring(qIndex + 1).split('&')
        for (key in keys) {
            for (param in params) {
                val name = param.substringBefore('=').lowercase()
                if (name != key) continue
                val value = param.substringAfter('=', "")
                if (value.isEmpty()) continue
                val decoded = try {
                    java.net.URLDecoder.decode(value, "UTF-8")
                } catch (e: Exception) {
                    value
                }
                val clean = decoded.replace(Regex("\\s+"), " ").trim().take(120)
                if (clean.isNotEmpty()) return clean
            }
        }
        return null
    }
}
