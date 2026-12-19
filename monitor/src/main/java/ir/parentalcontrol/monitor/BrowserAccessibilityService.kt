package ir.parentalcontrol.monitor

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import ir.parentalcontrol.core.KnownPackages
import ir.parentalcontrol.core.model.AlertType
import ir.parentalcontrol.core.model.SiteVisit
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.time.TimeUtil
import ir.parentalcontrol.core.util.DomainUtil

/**
 * سرویس دسترسی‌پذیری برای «خواندن آدرس دامنه در مرورگرهای شناخته‌شده».
 *
 * شفافیت و حریم خصوصی:
 *  - «میزبان دامنه» (مثلاً example.com) + «مسیر لینک» (مثلاً نام کانال/گروه) + «عبارت جست‌وجو»
 *    (فقط پارامترهای استاندارد جست‌وجو مثل q/query) ثبت می‌شود؛
 *    نه آدرس کامل، نه پارامترهای حساس (توکن/رمز)، نه متن صفحه،
 *    نه رمز عبور و نه هیچ داده خصوصی دیگر.
 *  - این قابلیت در پیکربندی AccessibilityService فقط به بسته‌های مرورگر محدود شده است.
 *  - تشخیص حالت ناشناس (Incognito) برای «گزارش صادقانه محدودیت ثبت تاریخچه» است،
 *    نه برای دور زدن حریم خصوصی؛ راهکارهای قانونی در «راهنمای حریم خصوصی» ارائه می‌شود.
 */
class BrowserAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "BrowserA11y"
        private const val MIN_GAP_MS = 45_000L          // جلوگیری از ثبت تکراری
        private const val ANON_GAP_MS = 10 * 60_000L    // حداقل ۱۰ دقیقه بین شمارش‌های حالت ناشناس
        private const val MAX_NODES = 80                // محدودیت پیمایش (کم‌مصرف)

        private val ANON_KEYWORDS = listOf(
            "incognito", "private browsing", "private tab", "inprivate",
            "private mode", "ناشناس", "پنهان‌کاری", "مرور خصوصی", "حالت خصوصی"
        )

        fun isEnabled(context: android.content.Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val component =
                "${context.packageName}/${BrowserAccessibilityService::class.java.name}"
            return enabled.split(':').any { it.equals(component, ignoreCase = true) }
        }
    }

    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler

    private var lastHost: String? = null
    private var lastLink: String? = null
    private var lastQuery: String? = null
    private var lastHostAt = 0L
    private var lastAnonAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        bgThread = HandlerThread("pc-browser").apply { start() }
        bgHandler = Handler(bgThread.looper)

        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            notificationTimeout = 400
            // canRetrieveWindowContent از فایل پیکربندی XML می‌آید (محدود به مرورگرها)
        }
        Log.i(TAG, "browser accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (!KnownPackages.isBrowser(pkg)) return

        val now = System.currentTimeMillis()
        val texts = ArrayList<String>(4)
        event.text?.forEach { if (!it.isNullOrBlank()) texts.add(it.toString()) }
        event.contentDescription?.toString()?.let { if (it.isNotBlank()) texts.add(it) }

        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        }

        var foundUrl: String? = null
        var anonSignal = texts.any { containsAnonKeyword(it) }
        if (root != null) {
            val counter = intArrayOf(0)
            foundUrl = walk(root, 0, counter) { node, text ->
                if (!anonSignal && containsAnonKeyword(text)) anonSignal = true
                extractUrl(text)
            }
        }

        // پردازش سنگین در رشته پس‌زمینه
        if (!this::bgHandler.isInitialized) return
        val url = foundUrl
        bgHandler.post {
            try {
                handleVisit(url, anonSignal, now)
            } catch (e: Exception) {
                Log.w(TAG, "visit handling failed", e)
            }
        }
    }

    override fun onInterrupt() {
        // هیچ‌کاری نمی‌کند — فقط متوقف می‌شود
    }

    override fun onDestroy() {
        if (this::bgThread.isInitialized) bgThread.quitSafely()
        super.onDestroy()
    }
    // ---------- پیمایش گره‌ها ----------

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        counter: IntArray,
        onNode: (AccessibilityNodeInfo, String) -> String?
    ): String? {
        if (depth > 6 || counter[0] > MAX_NODES) return null
        counter[0]++

        // اولین آدرس پیدا‌شده نگه داشته می‌شود، اما پیمایش برای یافتن نشانه‌های
        // حالت ناشناس تا انتهای گره‌ها (در محدوده مجاز) ادامه پیدا می‌کند.
        var found: String? = null
        val text = buildString {
            node.text?.let { append(it) }
            if (isNotEmpty()) append(' ')
            node.contentDescription?.let { append(it) }
        }
        if (text.isNotBlank()) {
            onNode(node, text)?.let { if (found == null) found = it }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val fromChild = walk(child, depth + 1, counter, onNode)
            if (found == null && fromChild != null) found = fromChild
        }
        return found
    }

    // ---------- استخراج دامنه و مسیر لینک ----------

    /** استخراج آدرس معتبر (با طرح http/https) از متن نوار مرورگر */
    private fun extractUrl(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return null
        if (trimmed.contains(' ') || trimmed.contains('\n')) {
            // آدرس نوار مرورگر نباید فاصله داشته باشد
            return null
        }
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains("://") -> null
            trimmed.contains('.') && !trimmed.contains(' ') ->
                if (trimmed.matches(Regex("""^[A-Za-z0-9\-._~%]+(?:\.[A-Za-z0-9\-._~%]+)+(:\d+)?(?:[/?#].*)?$""")))
                    "https://$trimmed"
                else null
            else -> null
        }
    }

    /**
     * مسیر لینک بدون پارامترها و بدون fragment (مثلاً `/channelname` برای t.me/channelname).
     *
     * فقط بخش مسیر (که هویت کانال/گروه/لینک را مشخص می‌کند) نگه‌داشته می‌شود؛
     * پارامترها (عبارت جستجو، توکن، شناسه اشتراک) هرگز ذخیره نمی‌شوند.
     */
    private fun extractPath(raw: String): String {
        val afterScheme = raw.substringAfter("://", raw)
        val path = afterScheme.substringAfter('/', "").substringBefore('?').substringBefore('#')
        if (path.isEmpty()) return ""
        val clean = path.trim('/')
        if (clean.isEmpty()) return ""
        return "/" + clean.take(160)
    }

    private fun containsAnonKeyword(text: String): Boolean {
        val t = text.lowercase()
        return ANON_KEYWORDS.any { t.contains(it) }
    }

    // ---------- ثبت ----------

    private fun handleVisit(url: String?, anon: Boolean, now: Long) {
        val dateKey = TimeUtil.todayKey()

        // شمارش نشست حالت ناشناس (با محدودیت نرخ)
        if (anon && now - lastAnonAt > ANON_GAP_MS) {
            lastAnonAt = now
            ReportRepository.mutate(dateKey) { r ->
                r.copy(anonSessions = r.anonSessions + 1, updatedAt = now)
            }
            AlertManager.raise(
                this,
                AlertType.ANON_MODE,
                "ANON_MODE@$dateKey",
                "استفاده از حالت ناشناس در مرورگر شناسایی شد؛ تاریخچه در این حالت ثبت نمی‌شود. " +
                    "راهکارهای قانونی در «راهنمای حریم خصوصی» برنامه آمده است."
            )
        }

        if (url == null) return
        val host = DomainUtil.normalizeHost(url) ?: return
        val link = extractPath(url)
        val query = DomainUtil.extractSearchQuery(url)
        // جلوگیری از ثبت تکراری: همان دامنه، لینک و عبارت جست‌وجو در بازه کوتاه
        if (host == lastHost && link == lastLink && query == lastQuery && now - lastHostAt < MIN_GAP_MS) return
        lastHost = host
        lastLink = link
        lastQuery = query
        lastHostAt = now

        val settings = ir.parentalcontrol.core.store.SettingsStore(this)
        val blocked = DomainUtil.isBlocked(host, settings.blocklist, settings.blockCategoriesEnabled)

        ReportRepository.recordSiteVisit(
            dateKey,
            SiteVisit(
                host = host,
                visits = 1,
                firstAt = now,
                lastAt = now,
                blocked = blocked,
                times = listOf(now),
                links = if (link.isEmpty()) emptyList() else listOf(link),
                queries = if (query == null) emptyList() else listOf(query)
            )
        )

        if (blocked) {
            AlertManager.raise(
                this,
                AlertType.BLOCKED_SITE,
                "BLOCKED_SITE@$dateKey@$host",
                "تلاش برای ورود به سایت مسدود: $host"
            )
        }
    }
}
