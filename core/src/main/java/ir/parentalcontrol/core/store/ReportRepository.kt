package ir.parentalcontrol.core.store

import android.content.Context
import ir.parentalcontrol.core.model.MAX_CHAT_MESSAGES_PER_DAY
import ir.parentalcontrol.core.model.MAX_CHAT_TEXT_LEN
import ir.parentalcontrol.core.model.MAX_SEARCHES_PER_DAY
import ir.parentalcontrol.core.model.MAX_TIMELINE_POINTS
import ir.parentalcontrol.core.model.ChatMessageEntry
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.model.SearchEntry
import ir.parentalcontrol.core.model.SiteVisit
import ir.parentalcontrol.core.util.ChatTextFilter
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * مخزن گزارش‌ها: یک فایل رمزگذاری‌شده برای هر روز، مرتب‌شده بر اساس تاریخ.
 *
 * - مسیر: filesDir/reports/r_yyyyMMdd.enc
 * - رمزنگاری: AES-256-GCM با کلید سخت‌افزاری ([AesCipher])
 * - همه عملیات با قفل همروند (سرویس پایش و رابط کاربری همزمان می‌نویسند)
 */
object ReportRepository {

    private const val DIR = "reports"
    private const val PREFIX = "r_"
    private const val SUFFIX = ".enc"

    private val lock = ReentrantLock()
    @Volatile
    private var appContext: Context? = null
    private var reportsDir: File? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
        reportsDir = File(context.applicationContext.filesDir, DIR).apply { mkdirs() }
    }

    private fun dir(): File {
        reportsDir?.let { return it }
        val ctx = appContext ?: throw IllegalStateException(
            "ReportRepository.attach(context) باید قبل از استفاده فراخوانی شود"
        )
        return File(ctx.filesDir, DIR).apply { mkdirs() }
    }

    /** نام فایل از کلید روز */
    fun fileFor(dateKey: String): File {
        val compact = dateKey.replace("-", "")
        return File(dir(), "$PREFIX$compact$SUFFIX")
    }

    fun get(dateKey: String): DailyReport = lock.withLock {
        val file = fileFor(dateKey)
        if (!file.exists()) return@withLock emptyReport(dateKey)
        try {
            val json = String(AesCipher.decrypt(file.readBytes()), Charsets.UTF_8)
            ReportCodec.fromJson(json)
        } catch (e: Exception) {
            // فایل خراب/ناسازگار: گزارش خالی برمی‌گردانیم تا رابط کاربری از کار نیفتد
            emptyReport(dateKey)
        }
    }

    fun put(report: DailyReport) = lock.withLock {
        writeLocked(sort(report))
    }

    /** تغییر اتمی گزارش یک روز */
    fun mutate(dateKey: String, transform: (DailyReport) -> DailyReport): DailyReport =
        lock.withLock {
            val current = getLocked(dateKey)
            val next = sort(transform(current))
            writeLocked(next)
            next
        }

    /** لیست کلیدهای موجود در بازه (مرتب صعودی) */
    fun listDates(from: String, to: String): List<String> = lock.withLock {
        dir().listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?.mapNotNull { file ->
                val compact = file.name.removePrefix(PREFIX).removeSuffix(SUFFIX)
                if (compact.length != 8) return@mapNotNull null
                val key = "${compact.substring(0, 4)}-${compact.substring(4, 6)}-${compact.substring(6, 8)}"
                if (key in from..to) key else null
            }
            ?.sorted()
            ?: emptyList()
    }

    fun loadRange(from: String, to: String): List<DailyReport> =
        listDates(from, to).map { get(it) }.sortedByDescending { it.date }

    fun delete(dateKey: String): Boolean = lock.withLock {
        fileFor(dateKey).delete()
    }

    fun deleteAll(): Int = lock.withLock {
        dir().listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?.count { it.delete() } ?: 0
    }

    fun totalSizeBytes(): Long = lock.withLock {
        dir().listFiles { f -> f.name.startsWith(PREFIX) }?.sumOf { it.length() } ?: 0L
    }

    /** ثبت بازدید جدید (توسط سرویس دسترسی‌پذیری مرورگر) */
    fun recordSiteVisit(dateKey: String, visit: SiteVisit): DailyReport =
        mutate(dateKey) { report ->
            val existing = report.sites.find { it.host == visit.host && it.blocked == visit.blocked }
            val sites = if (existing == null) {
                report.sites + visit
            } else {
                report.sites.map {
                    if (it.host == visit.host && it.blocked == visit.blocked) {
                        it.copy(
                            visits = it.visits + 1,
                            firstAt = minOf(it.firstAt, visit.firstAt),
                            lastAt = maxOf(it.lastAt, visit.lastAt),
                            times = (it.times + visit.times)
                                .distinct()
                                .sorted()
                                .takeLast(MAX_TIMELINE_POINTS),
                            links = (it.links + visit.links)
                                .distinct()
                                .takeLast(MAX_TIMELINE_POINTS),
                            queries = (it.queries + visit.queries)
                                .distinct()
                                .takeLast(MAX_TIMELINE_POINTS)
                        )
                    } else it
                }
            }
            report.copy(sites = sites, updatedAt = System.currentTimeMillis())
        }

    /**
     * ثبت متن پیام‌های چت خوانده‌شده از صفحه پیام‌رسان‌ها.
     * پیام‌های تکراری (همان برنامه و همان متن در بازه ۱۰ دقیقه) دوباره ذخیره نمی‌شوند.
     */
    fun recordChatMessages(
        dateKey: String,
        incoming: List<ChatMessageEntry>
    ): DailyReport = mutate(dateKey) { report ->
        val now = System.currentTimeMillis()
        val added = ArrayList<ChatMessageEntry>()
        for (raw in incoming) {
            val text = ChatTextFilter.clean(raw.text).take(MAX_CHAT_TEXT_LEN)
            if (text.isEmpty()) continue
            val norm = ChatTextFilter.normalize(text)
            val duplicate = report.messages.any { old ->
                old.pkg == raw.pkg &&
                    Math.abs(old.at - raw.at) < MESSAGE_DEDUPE_MS &&
                    ChatTextFilter.normalize(old.text) == norm
            } || added.any { newEntry ->
                newEntry.pkg == raw.pkg &&
                    Math.abs(newEntry.at - raw.at) < MESSAGE_DEDUPE_MS &&
                    ChatTextFilter.normalize(newEntry.text) == norm
            }
            if (!duplicate) {
                added.add(
                    ChatMessageEntry(
                        at = raw.at,
                        pkg = raw.pkg,
                        appLabel = raw.appLabel,
                        text = text
                    )
                )
            }
        }
        if (added.isEmpty()) return@mutate report
        val messages = (report.messages + added)
            .sortedBy { it.at }
            .takeLast(MAX_CHAT_MESSAGES_PER_DAY)
        report.copy(messages = messages, updatedAt = now)
    }

    /**
     * ثبت متن جست‌وجوهای واردشده در کادر جست‌وجوی برنامه‌ها/پیام‌رسان‌ها.
     * جست‌وجوی یکسان در همان برنامه در بازه ۳۰ دقیقه فقط یک بار ذخیره می‌شود.
     */
    fun recordSearches(
        dateKey: String,
        incoming: List<SearchEntry>
    ): DailyReport = mutate(dateKey) { report ->
        val now = System.currentTimeMillis()
        val added = ArrayList<SearchEntry>()
        for (raw in incoming) {
            val query = ChatTextFilter.clean(raw.query).take(MAX_CHAT_TEXT_LEN)
            if (query.isEmpty()) continue
            val norm = ChatTextFilter.normalize(query)
            val duplicate = report.searches.any { old ->
                old.pkg == raw.pkg &&
                    Math.abs(old.at - raw.at) < SEARCH_DEDUPE_MS &&
                    ChatTextFilter.normalize(old.query) == norm
            } || added.any { newEntry ->
                newEntry.pkg == raw.pkg &&
                    Math.abs(newEntry.at - raw.at) < SEARCH_DEDUPE_MS &&
                    ChatTextFilter.normalize(newEntry.query) == norm
            }
            if (!duplicate) {
                added.add(
                    SearchEntry(
                        at = raw.at,
                        pkg = raw.pkg,
                        appLabel = raw.appLabel,
                        query = query
                    )
                )
            }
        }
        if (added.isEmpty()) return@mutate report
        val searches = (report.searches + added)
            .sortedBy { it.at }
            .takeLast(MAX_SEARCHES_PER_DAY)
        report.copy(searches = searches, updatedAt = now)
    }

    private const val MESSAGE_DEDUPE_MS = 10 * 60_000L
    private const val SEARCH_DEDUPE_MS = 30 * 60_000L

    // ---------- داخل قفل ----------

    private fun getLocked(dateKey: String): DailyReport {
        val file = fileFor(dateKey)
        if (!file.exists()) return emptyReport(dateKey)
        return try {
            ReportCodec.fromJson(String(AesCipher.decrypt(file.readBytes()), Charsets.UTF_8))
        } catch (e: Exception) {
            emptyReport(dateKey)
        }
    }

    private fun writeLocked(report: DailyReport) {
        val file = fileFor(report.date)
        val bytes = ReportCodec.toJson(report).toByteArray(Charsets.UTF_8)
        val encrypted = AesCipher.encrypt(bytes)
        // نوشتن اتمی: ابتدا در فایل موقت، سپس جایگزینی فایل اصلی تا قطع ناگهانی
        // برق/کشته‌شدن برنامه باعث خراب شدن گزارش روز نشود.
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(encrypted)
        if (!tmp.renameTo(file)) {
            file.writeBytes(encrypted)
            tmp.delete()
        }
    }

    private fun emptyReport(dateKey: String) =
        DailyReport(date = dateKey, updatedAt = 0L)

    /** مرتب‌سازی داخلی بر اساس تاریخ و ساعت (الزام بخش ۷) */
    private fun sort(r: DailyReport): DailyReport = r.copy(
        apps = r.apps.sortedWith(compareByDescending<ir.parentalcontrol.core.model.AppUsage> { it.usageMs }.thenBy { it.label }),
        sites = r.sites.sortedByDescending { it.lastAt },
        alerts = r.alerts.sortedByDescending { it.at },
        notes = r.notes.sortedByDescending { it.at },
        messages = r.messages.sortedByDescending { it.at },
        searches = r.searches.sortedByDescending { it.at }
    )
}
