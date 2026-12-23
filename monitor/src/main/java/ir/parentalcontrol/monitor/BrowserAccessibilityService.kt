package ir.parentalcontrol.monitor

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import ir.parentalcontrol.core.KnownPackages
import ir.parentalcontrol.core.model.AlertType
import ir.parentalcontrol.core.model.ChatMessageEntry
import ir.parentalcontrol.core.model.SearchEntry
import ir.parentalcontrol.core.model.SiteVisit
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.TimeUtil
import ir.parentalcontrol.core.util.ChatTextFilter
import ir.parentalcontrol.core.util.DomainUtil
import ir.parentalcontrol.core.util.ShareRequest
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress

/**
 * سرویس دسترسی‌پذیری برای:
 *  ۱) خواندن دامنه/مسیر لینک/عبارت جست‌وجوی مرورگرهای شناخته‌شده؛
 *  ۲) ذخیرهٔ متن پیام‌های چت نمایش‌داده‌شده در صفحهٔ پیام‌رسان‌ها (ایرانی و جهانی،
 *     به‌همراه هر برنامهٔ دارای دستهٔ سیستمی «پیام‌رسان»)؛
 *  ۳) ذخیرهٔ متن واردشده در کادر جست‌وجوی پیام‌رسان‌ها/شبکه‌های اجتماعی.
 *
 * همهٔ داده‌ها فقط روی همین دستگاه و به‌صورت رمزگذاری‌شده (AES-256) در گزارش روزانه
 * نگهداری می‌شوند و هیچ داده‌ای به سرور ارسال نمی‌شود. رمزهای عبور، تصاویر و فایل‌ها
 * ذخیره نمی‌شوند. این سرویس در صفحهٔ آشناسازی به‌صورت شفاف معرفی و فقط با فعال‌سازی
 * خود والدین روشن می‌شود.
 */
class BrowserAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "BrowserA11y"
        private val DIALER_PACKAGES = setOf(
            "com.samsung.android.dialer",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.android.contacts",
            "com.samsung.android.app.contacts"
        )
        private const val MIN_GAP_MS = 45_000L          // جلوگیری از ثبت تکراری بازدید مرورگر
        private const val ANON_GAP_MS = 10 * 60_000L    // حداقل ۱۰ دقیقه بین شمارش‌های حالت ناشناس
        private const val BROWSER_MAX_NODES = 300       // محدودیت پیمایش هر پنجره مرورگر (BFS)
        private const val BROWSER_MAX_DEPTH = 14
        private const val BROWSER_SCAN_INTERVAL_MS = 300L
        private const val MAX_CHAT_NODES = 350          // محدودیت پیمایش صفحهٔ پیام‌رسان
        private const val MAX_CHAT_DEPTH = 25
        private const val MESSAGE_REPEAT_WINDOW_MS = 15 * 60_000L
        private const val SEARCH_REPEAT_WINDOW_MS = 30 * 60_000L
        private const val SEARCH_DEBOUNCE_MS = 600L
        private const val CHAT_TOP_RATIO = 0.11
        private const val CHAT_BOTTOM_RATIO = 0.90
        private const val CHAT_INPUT_MIN_Y_RATIO = 0.55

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

    private data class Candidate(val text: String, val centerY: Int)

    private data class MessengerScan(
        val hasMessageInput: Boolean,
        val searchFieldPresent: Boolean,
        val searchText: String?,
        val candidates: List<Candidate>
    )

    private data class BrowserScan(val url: String?, val anon: Boolean)

    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler
    private val mainHandler = Handler(Looper.getMainLooper())

    // وضعیت مرورگر
    private var lastHost: String? = null
    private var lastLink: String? = null
    private var lastQuery: String? = null
    private var lastHostAt = 0L
    private var lastAnonAt = 0L

    // وضعیت پیام‌رسان‌ها (فقط روی رشته اصلی استفاده می‌شود)
    private val recentMessages = HashMap<String, Long>()
    private val recentSearches = HashMap<String, Long>()
    private val pendingSearchRev = HashMap<String, Int>()
    private val pendingSearchQuery = HashMap<String, String>()
    private val labelCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val messengerCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    @Volatile
    private var categoryMessengers: Set<String>? = null
    private val lastScanAt = HashMap<String, Long>()
    private val pendingScanRev = HashMap<String, Int>()
    private var lastBrowserScanAt = 0L
    private var browserScanScheduled = false
    private val pendingBrowserTexts = ArrayList<String>()
    private var lastVolUpAt = 0L
    private var volUpCount = 0
    private var requestSocket: DatagramSocket? = null
    private var requestThread: Thread? = null
    @Volatile
    private var lastShareRequestAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityScreenCapture.attach(this)
        startShareRequestListener()
        bgThread = HandlerThread("pc-accessibility").apply { start() }
        bgHandler = Handler(bgThread.looper)

        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            notificationTimeout = 250
            // فهرست بسته‌ها در پیکربندی XML محدود نشده تا پیام‌رسان‌های نصب‌شده
            // (از جمله برنامه‌های دارای دسته سیستمی پیام‌رسان) هم پوشش داده شوند؛
            // فیلتر دقیق در onAccessibilityEvent انجام می‌شود. صریحاً پاک می‌شود تا
            // پیکربندی قدیمیِ کش‌شده (محدود به مرورگرها) پس از به‌روزرسانی هم از بین برود.
            packageNames = null
        }
        Log.i(TAG, "accessibility service connected")
        // اگر اشتراک زنده قبلاً روشن بوده، پس از اتصال مجدد سرویس (بوت/به‌روزرسانی) خودکار ادامه یابد
        try {
            if (SettingsStore(this).screenShareActive) {
                val resume = Intent(ShareRequest.ACTION_RESUME_SHARE).setPackage(packageName)
                sendBroadcast(resume)
            }
        } catch (e: Exception) {
            // نادیده
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // روی گوشی والدین هیچ پایشی نباید انجام شود
        if (SettingsStore(this).isParentRole) return
        val ev = event ?: return
        val pkg = ev.packageName?.toString() ?: return
        if (pkg in DIALER_PACKAGES) {
            handleDialerCode(ev)
            return
        }
        if (KnownPackages.isBrowser(pkg)) {
            handleBrowserEvent(ev, pkg)
            return
        }
        if (!isMessengerPackage(pkg)) return
        handleMessengerEvent(ev, pkg)
    }

    /**
     * تشخیص کد مخفی `*#*#1363#*#*` در شماره‌گیرهایی که Broadcast استاندارد
     * SECRET_CODE را به برنامه‌ها نمی‌رسانند (مثل شماره‌گیر سامسونگ).
     */
    private fun handleDialerCode(ev: AccessibilityEvent) {
        try {
            val candidates = ArrayList<CharSequence>()
            ev.text?.let { candidates.addAll(it) }
            ev.contentDescription?.let { candidates.add(it) }
            try {
                ev.source?.text?.let { candidates.add(it) }
            } catch (e: Exception) {
                // نادیده
            }
            fun isCode(raw: CharSequence?): Boolean {
                if (raw == null) return false
                val normalized = ir.parentalcontrol.core.time.PersianDigits
                    .toAscii(raw.toString())
                    .replace(Regex("\\s+"), "")
                return normalized.contains("*#*#1363#*#*")
            }
            var hit = candidates.any { isCode(it) }
            if (!hit) {
                // برخی شماره‌گیرها متن کامل را در رویداد تغییر متن قرار نمی‌دهند؛
                // پنجرهٔ فعال شماره‌گیر بررسی می‌شود.
                try {
                    val root = rootInActiveWindow
                    if (root != null) {
                        val queue = ArrayDeque<AccessibilityNodeInfo>()
                        queue.add(root)
                        var visited = 0
                        while (queue.isNotEmpty() && visited < 80 && !hit) {
                            val node = queue.removeFirst()
                            visited++
                            if (isCode(node.text) || isCode(node.contentDescription)) {
                                hit = true
                                break
                            }
                            for (i in 0 until node.childCount) {
                                node.getChild(i)?.let { queue.add(it) }
                            }
                        }
                    }
                } catch (e: Exception) {
                    // نادیده
                }
            }
            if (hit) openAppRevealingIcon()
        } catch (e: Exception) {
            // نادیده
        }
    }

    /**
     * میان‌بر جایگزین برای گوشی‌هایی که کد مخفی شماره‌گیر را به برنامه‌ها نمی‌رسانند
     * (مثل برخی مدل‌های سامسونگ): سه بار سریع فشار دادن دکمهٔ افزایش صدا، حالت مخفی
     * را خاموش می‌کند و برنامه را باز می‌کند. دکمهٔ صدا همچنان به‌صورت عادی کار می‌کند.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        try {
            if (event.action == KeyEvent.ACTION_DOWN &&
                event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
            ) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastVolUpAt <= 1200L) volUpCount++ else volUpCount = 1
                lastVolUpAt = now
                Log.i(TAG, "volume up key detected, count=$volUpCount")
                if (volUpCount >= 3) {
                    volUpCount = 0
                    openAppRevealingIcon()
                }
            }
        } catch (e: Exception) {
            // هرگز نباید روی کلیدهای صدا اثر بگذارد
        }
        return false
    }

    private fun openAppRevealingIcon() {
        Log.i(TAG, "revealing icon from hidden mode")
        // ابتدا مستقیماً حالت مخفی و aliasها را در PackageManager برمی‌گردانیم تا
        // آیکون حتی اگر شروع فعالیت از پس‌زمینه محدود باشد، ظاهر شود.
        try {
            val settings = SettingsStore(this)
            val restore = if (settings.isHiddenMode) {
                settings.launcherVisibleIndex.coerceIn(0, 4)
            } else {
                settings.launcherNameIndex.coerceIn(0, 4)
            }
            settings.launcherNameIndex = restore
            val aliases = listOf(
                "ir.parentalcontrol.app.AliasDefault",
                "ir.parentalcontrol.app.AliasWeather",
                "ir.parentalcontrol.app.AliasCalc",
                "ir.parentalcontrol.app.AliasNotes",
                "ir.parentalcontrol.app.AliasCalendar"
            )
            val pm = packageManager
            val chosen = aliases[restore]
            aliases.forEach { name ->
                pm.setComponentEnabledSetting(
                    android.content.ComponentName(packageName, name),
                    if (name == chosen) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
            }
            pm.setComponentEnabledSetting(
                android.content.ComponentName(packageName, "ir.parentalcontrol.app.OpenAppTileService"),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                android.content.pm.PackageManager.DONT_KILL_APP
            )
        } catch (e: Exception) {
            Log.w(TAG, "direct reveal failed", e)
        }
        try {
            val intent = Intent().setClassName(
                packageName,
                "ir.parentalcontrol.app.MainActivity"
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra("reveal_icon", true)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "start MainActivity from accessibility failed", e)
        }
    }

    override fun onInterrupt() {
        // هیچ‌کاری نمی‌کند — فقط متوقف می‌شود
    }

    override fun onDestroy() {
        AccessibilityScreenCapture.detach(this)
        try {
            requestSocket?.close()
        } catch (e: Exception) {
            // نادیده
        }
        requestSocket = null
        requestThread = null
        mainHandler.removeCallbacksAndMessages(null)
        if (this::bgThread.isInitialized) bgThread.quitSafely()
        super.onDestroy()
    }

    /**
     * گوش دادن به «درخواست فعال‌سازی مشاهدهٔ صفحه» والدین روی UDP 8091 در نسخهٔ فرزند.
     * بدون نمایش هیچ اعلانی، با تطبیق UID و نام کاربری والدین، Broadcast داخلی برای
     * شروع خودکار اشتراک زنده (بدون MediaProjection، با اسکرین‌شات دسترسی‌پذیری) می‌فرستد.
     */
    private fun startShareRequestListener() {
        if (requestThread != null) return
        try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(ShareRequest.UDP_PORT))
            }
            requestSocket = sock
            requestThread = Thread({
                val buf = ByteArray(ShareRequest.MAX_PACKET)
                while (!sock.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val parsed = ShareRequest.parse(text) ?: continue
                        val settings = SettingsStore(this)
                        if (parsed.first != settings.shareUid) continue
                        if (!settings.hasParentAccount() || parsed.second != settings.parentUsername) continue
                        val now = System.currentTimeMillis()
                        if (now - lastShareRequestAt < 15_000L) continue
                        lastShareRequestAt = now
                        val resume = Intent(ShareRequest.ACTION_RESUME_SHARE).setPackage(packageName)
                        sendBroadcast(resume)
                    } catch (e: Exception) {
                        if (sock.isClosed) break
                    }
                }
            }, "pc-a11y-share-req").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "share request listener failed", e)
        }
    }

    // ---------- مرورگر ----------

    private fun handleBrowserEvent(event: AccessibilityEvent, pkg: String) {
        val now = System.currentTimeMillis()
        event.text?.forEach { if (!it.isNullOrBlank()) pendingBrowserTexts.add(it.toString()) }
        event.contentDescription?.toString()?.let {
            if (it.isNotBlank()) pendingBrowserTexts.add(it)
        }

        // محدودیت نرخ: رویدادهای پرتکرار content-changed باعث اسکن مکرر صفحه نشوند
        val elapsed = now - lastBrowserScanAt
        if (elapsed in 0 until BROWSER_SCAN_INTERVAL_MS) {
            if (!browserScanScheduled) {
                browserScanScheduled = true
                mainHandler.postDelayed({
                    browserScanScheduled = false
                    scanBrowserNow(pkg)
                }, BROWSER_SCAN_INTERVAL_MS - elapsed)
            }
            return
        }
        scanBrowserNow(pkg)
    }

    private fun scanBrowserNow(pkg: String) {
        lastBrowserScanAt = System.currentTimeMillis()
        val texts = ArrayList(pendingBrowserTexts)
        pendingBrowserTexts.clear()

        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        }
        val scan = scanBrowser(pkg, root, texts)

        // پردازش سنگین در رشته پس‌زمینه
        if (!this::bgHandler.isInitialized) return
        val url = scan.url
        val anon = scan.anon
        bgHandler.post {
            try {
                handleVisit(pkg, url, anon, lastBrowserScanAt)
            } catch (e: Exception) {
                Log.w(TAG, "visit handling failed", e)
            }
        }
    }

    /**
     * پیمایش سطح‌به‌سطح (BFS) درخت دسترسی‌پذیری مرورگر تا نوار نشانی (که معمولاً
     * نزدیک ریشه است) پیش از صدها گره محتوای صفحه وب پیدا شود. متن و توضیح هر گره
     * جداگانه بررسی می‌شود تا وجود توضیح اضافه باعث از دست رفتن نشانی نشود.
     */
    private fun scanBrowser(
        pkg: String,
        root: AccessibilityNodeInfo?,
        eventTexts: List<String>
    ): BrowserScan {
        var anon = eventTexts.any { containsAnonKeyword(it) }
        var addressUrl: String? = null
        var fallbackUrl: String? = null
        var eventUrl: String? = null
        for (t in eventTexts) {
            if (eventUrl == null) extractUrl(t)?.let { eventUrl = it }
        }

        fun inspect(node: AccessibilityNodeInfo) {
            val rawText = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            if (!anon && (containsAnonKeyword(rawText) || containsAnonKeyword(desc))) anon = true
            val u = extractUrl(rawText) ?: extractUrl(desc)
            if (u != null) {
                val id = node.viewIdResourceName?.lowercase().orEmpty()
                val addressLike = id.contains("url") || id.contains("omnibox") ||
                    id.contains("address") || id.contains("location")
                if (addressLike) {
                    if (addressUrl == null) addressUrl = u
                } else if (fallbackUrl == null) {
                    fallbackUrl = u
                }
            }
        }

        fun bfs(start: AccessibilityNodeInfo): Int {
            var visited = 0
            val queue = java.util.ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
            queue.add(start to 0)
            while (queue.isNotEmpty() && visited < BROWSER_MAX_NODES) {
                val (node, depth) = queue.poll()
                visited++
                inspect(node)
                if (depth >= BROWSER_MAX_DEPTH) continue
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to depth + 1)
                }
            }
            return visited
        }

        try {
            if (root != null && root.packageName?.toString() == pkg) bfs(root)
            if (addressUrl == null && fallbackUrl == null && eventUrl == null) {
                // پنجره‌های دیگر همین برنامه (مثلاً نوار نشانی در پنجره جدا)
                val ws = try {
                    windows
                } catch (e: Exception) {
                    null
                }
                var scanned = 0
                ws?.forEach { w ->
                    if (scanned >= 3) return@forEach
                    val r = try {
                        w.root
                    } catch (e: Exception) {
                        null
                    }
                    if (r != null && r.packageName?.toString() == pkg) {
                        scanned++
                        bfs(r)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "browser scan failed", e)
        }
        return BrowserScan(addressUrl ?: fallbackUrl ?: eventUrl, anon)
    }

    private fun extractUrl(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return null
        if (trimmed.contains(' ') || trimmed.contains('\n')) return null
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

    private fun handleVisit(pkg: String, url: String?, anon: Boolean, now: Long) {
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

        // ثبت یکپارچه متن جست‌وجوی مرورگر در بخش «جست‌وجو» گزارش‌ها
        if (query != null) {
            try {
                ReportRepository.recordSearches(
                    dateKey,
                    listOf(SearchEntry(now, pkg, appLabel(pkg), query))
                )
                Log.d(TAG, "browser search saved pkg=$pkg")
            } catch (e: Exception) {
                Log.w(TAG, "browser search save failed", e)
            }
        }

        if (blocked) {
            AlertManager.raise(
                this,
                AlertType.BLOCKED_SITE,
                "BLOCKED_SITE@$dateKey@$host",
                "بازدید از سایت نامناسب (فهرست هشدار): $host"
            )
        }
    }

    // ---------- پیام‌رسان‌ها: ذخیره متن چت و جست‌وجو ----------

    private fun isMessengerPackage(pkg: String): Boolean {
        if (KnownPackages.isMessenger(pkg)) return true
        messengerCache[pkg]?.let { return it }
        val result = pkg in categoryMessengerPackages()
        messengerCache[pkg] = result
        return result
    }

    /** بسته‌های دارای دسته سیستمی «پیام‌رسان» + پیام‌رسان پیش‌فرض پیامک */
    private fun categoryMessengerPackages(): Set<String> {
        categoryMessengers?.let { return it }
        val set = HashSet<String>()
        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            packageManager.queryIntentActivities(intent, 0).forEach { ri ->
                ri.activityInfo?.packageName?.let { set.add(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "messenger category query failed", e)
        }
        try {
            android.provider.Telephony.Sms.getDefaultSmsPackage(this)?.let { set.add(it) }
        } catch (e: Exception) {
            // نادیده گرفتن در صورت در دسترس نبودن سرویس پیامک
        }
        categoryMessengers = set
        return set
    }

    private fun appLabel(pkg: String): String = labelCache.getOrPut(pkg) {
        try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString().takeIf { it.isNotBlank() } ?: pkg
        } catch (e: Exception) {
            KnownPackages.socialLabel(pkg) ?: pkg
        }
    }

    private fun handleMessengerEvent(event: AccessibilityEvent, pkg: String) {
        val now = System.currentTimeMillis()
        // محدودیت نرخ: رویدادهای پشت‌سرهم تغییر متن باعث پیمایش مکرر صفحه نشوند؛
        // آخرین رویداد با کمی تأخیر دوباره بررسی می‌شود تا متن نهایی از دست نرود.
        val elapsed = now - (lastScanAt[pkg] ?: 0L)
        if (elapsed < 180L) {
            val rev = (pendingScanRev[pkg] ?: 0) + 1
            pendingScanRev[pkg] = rev
            mainHandler.postDelayed({
                if (pendingScanRev[pkg] == rev) processMessengerScan(pkg)
            }, 180L - elapsed)
            return
        }
        processMessengerScan(pkg)
    }

    private fun processMessengerScan(pkg: String) {
        pendingScanRev[pkg] = (pendingScanRev[pkg] ?: 0) + 1
        lastScanAt[pkg] = System.currentTimeMillis()
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return
        val rootPkg = try {
            root.packageName?.toString()
        } catch (e: Exception) {
            null
        }
        if (rootPkg != null && rootPkg != pkg) return

        val now = System.currentTimeMillis()
        val height = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val scan = scanMessenger(root, height) ?: return

        // جست‌وجو: بعد از توقف کوتاه تایپ ذخیره می‌شود؛ با پاک‌شدن کادر یا خروج از
        // صفحه جست‌وجو، عبارتِ در انتظار فوراً ذخیره می‌شود تا هیچ جست‌وجویی از دست نرود.
        if (scan.searchFieldPresent) {
            val clean = ChatTextFilter.clean(scan.searchText.orEmpty())
            if (clean.isNotEmpty() && ChatTextFilter.isSearchQuery(clean)) {
                scheduleSearchCommit(pkg, clean)
            } else if (clean.isEmpty()) {
                flushPendingSearch(pkg)
            }
        } else {
            flushPendingSearch(pkg)
        }

        // پیام چت فقط وقتی در صفحهٔ گفت‌گو هستیم (کادر ورود پیام غیرجست‌وجو دیده می‌شود)
        if (scan.hasMessageInput) {
            val cutoff = now - MESSAGE_REPEAT_WINDOW_MS
            recentMessages.entries.removeAll { it.value < cutoff }
            val added = ArrayList<ChatMessageEntry>()
            for (cand in scan.candidates) {
                if (!ChatTextFilter.isMessageText(cand.text)) continue
                val clean = ChatTextFilter.clean(cand.text)
                if (clean.isEmpty()) continue
                val norm = ChatTextFilter.normalize(clean)
                if (norm.isEmpty()) continue
                val key = pkg + "\u0000" + norm
                val last = recentMessages[key]
                if (last != null && now - last < MESSAGE_REPEAT_WINDOW_MS) {
                    recentMessages[key] = now
                } else {
                    recentMessages[key] = now
                    added.add(ChatMessageEntry(now, pkg, appLabel(pkg), clean))
                }
            }
            if (added.isNotEmpty() && this::bgHandler.isInitialized) {
                val dateKey = TimeUtil.todayKey()
                val snapshot = added.toList()
                bgHandler.post {
                    try {
                        ReportRepository.recordChatMessages(dateKey, snapshot)
                        Log.d(TAG, "chat saved pkg=$pkg count=${snapshot.size}")
                    } catch (e: Exception) {
                        Log.w(TAG, "chat save failed", e)
                    }
                }
            }
        }
    }

    private fun scanMessenger(root: AccessibilityNodeInfo, screenHeight: Int): MessengerScan? {
        var hasMessageInput = false
        var searchFieldPresent = false
        var searchText: String? = null
        val texts = LinkedHashMap<String, Int>()
        val rect = Rect()
        var visited = 0
        val topBand = (screenHeight * CHAT_TOP_RATIO).toInt()
        val bottomBand = (screenHeight * CHAT_BOTTOM_RATIO).toInt()

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_CHAT_DEPTH || visited >= MAX_CHAT_NODES) return
            visited++

            val cls = node.className?.toString().orEmpty()
            val editable = node.isEditable ||
                cls.contains("EditText", ignoreCase = true) ||
                cls.contains("AutoCompleteTextView", ignoreCase = true)
            val rawText = node.text?.toString().orEmpty()
            val text = ChatTextFilter.clean(rawText)

            if (editable) {
                // فقط کادرهای واقعاً روی صفحه (کادرهای مخفی/صفحه‌های کنارِ ViewPager نادیده گرفته شوند)
                var cy = -1
                if (node.isVisibleToUser) {
                    node.getBoundsInScreen(rect)
                    if (rect.width() > 0 && rect.height() > 0) cy = rect.centerY()
                }
                if (cy >= 0) {
                    val id = node.viewIdResourceName
                    val desc = node.contentDescription?.toString()
                    val hint = node.hintText?.toString()
                    if (ChatTextFilter.isSearchField(id, desc, hint)) {
                        searchFieldPresent = true
                        if (text.isNotBlank()) searchText = text
                    } else if (!node.isPassword && cy > (screenHeight * CHAT_INPUT_MIN_Y_RATIO).toInt()) {
                        // کادر ورود پیام در نیمه پایین صفحه گفت‌وگو قرار دارد
                        hasMessageInput = true
                    }
                }
            } else if (!node.isPassword && text.isNotEmpty() && node.isVisibleToUser) {
                node.getBoundsInScreen(rect)
                if (rect.width() > 0 && rect.height() > 0) {
                    val cy = rect.centerY()
                    // ناحیه میانی صفحه: بدون نوار عنوان بالا و نوار ورودی/ناوبری پایین
                    if (cy in topBand..bottomBand && text !in texts) {
                        texts[text] = cy
                    }
                }
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                visit(child, depth + 1)
            }
        }

        try {
            visit(root, 0)
        } catch (e: Exception) {
            Log.w(TAG, "messenger scan failed", e)
            return null
        }
        return MessengerScan(
            hasMessageInput = hasMessageInput,
            searchFieldPresent = searchFieldPresent,
            searchText = searchText,
            candidates = texts.map { Candidate(it.key, it.value) }
        )
    }

    private fun scheduleSearchCommit(pkg: String, query: String) {
        val rev = (pendingSearchRev[pkg] ?: 0) + 1
        pendingSearchRev[pkg] = rev
        pendingSearchQuery[pkg] = query
        mainHandler.postDelayed({
            if (pendingSearchRev[pkg] != rev) return@postDelayed
            pendingSearchQuery.remove(pkg)
            commitSearch(pkg, query)
        }, SEARCH_DEBOUNCE_MS)
    }

    /** ذخیره فوری عبارت جست‌وجوی در انتظار (پاک شدن کادر، خروج از صفحه یا ارسال جست‌وجو) */
    private fun flushPendingSearch(pkg: String) {
        val query = pendingSearchQuery.remove(pkg) ?: return
        pendingSearchRev[pkg] = (pendingSearchRev[pkg] ?: 0) + 1
        commitSearch(pkg, query)
    }

    private fun commitSearch(pkg: String, query: String) {
        val now = System.currentTimeMillis()
        val norm = ChatTextFilter.normalize(query)
        if (norm.isEmpty()) return
        val key = pkg + "\u0000" + norm
        val last = recentSearches[key]
        if (last != null && now - last < SEARCH_REPEAT_WINDOW_MS) {
            recentSearches[key] = now
            return
        }
        recentSearches[key] = now
        recentSearches.entries.removeAll { it.value < now - SEARCH_REPEAT_WINDOW_MS }
        if (!this::bgHandler.isInitialized) return
        val label = appLabel(pkg)
        val dateKey = TimeUtil.todayKey()
        bgHandler.post {
            try {
                ReportRepository.recordSearches(
                    dateKey,
                    listOf(SearchEntry(now, pkg, label, query))
                )
                // محتوای جست‌وجو در لاگ نوشته نمی‌شود؛ فقط ساختار برای عیب‌یابی
                Log.d(TAG, "search saved pkg=$pkg chars=${query.length}")
            } catch (e: Exception) {
                Log.w(TAG, "search save failed", e)
            }
        }
    }
}
