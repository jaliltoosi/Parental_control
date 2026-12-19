package ir.parentalcontrol.monitor

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import ir.parentalcontrol.core.model.MAX_TIMELINE_POINTS
import ir.parentalcontrol.core.model.AppUsage

/**
 * جمع‌آوری آمار استفاده از برنامه‌ها با UsageStatsManager (قابلیت استاندارد اندروید).
 *
 * - مدت استفاده، زمان اجرا (اولین/آخرین باز شدن) و تعداد دفعات باز شدن
 * - بدون هیچ دسترسی به محتوای پیام‌ها یا داده خصوصی
 */
object UsageCollector {

    data class Snapshot(
        val screenTimeMs: Long,
        val apps: List<AppUsage>
    )

    fun collect(context: Context, fromMs: Long, toMs: Long): Snapshot {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return Snapshot(0, emptyList())

        // تعداد دفعات باز شدن + اولین/آخرین زمان اجرا + زمان‌های دقیق باز شدن
        val opens = HashMap<String, Int>()
        val firsts = HashMap<String, Long>()
        val lasts = HashMap<String, Long>()
        val times = HashMap<String, ArrayList<Long>>()
        try {
            val events = usm.queryEvents(fromMs, toMs)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND) continue
                val pkg = event.packageName?.toString() ?: continue
                if (pkg == context.packageName) continue
                val ts = event.timeStamp
                opens[pkg] = (opens[pkg] ?: 0) + 1
                firsts[pkg] = minOf(firsts[pkg] ?: ts, ts)
                lasts[pkg] = maxOf(lasts[pkg] ?: ts, ts)
                val list = times.getOrPut(pkg) { ArrayList() }
                // همیشه جدیدترین زمان‌های باز شدن نگه‌داشته می‌شود (نه اولین‌ها)
                if (list.size >= MAX_TIMELINE_POINTS) list.removeAt(0)
                list.add(ts)
            }
        } catch (e: SecurityException) {
            // دسترسی آمار استفاده داده نشده؛ آمار خالی برمی‌گردد
            return Snapshot(0, emptyList())
        }

        // مدت استفاده هر برنامه
        val usages = HashMap<String, Long>()
        var screenTime = 0L
        try {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, fromMs, toMs)?.forEach { stats ->
                if (stats.packageName == context.packageName) return@forEach
                val total = stats.totalTimeInForeground
                if (total > 0) {
                    usages[stats.packageName] = total
                    screenTime += total
                }
            }
        } catch (e: SecurityException) {
            return Snapshot(0, emptyList())
        }

        val pm = context.packageManager
        val labelCache = HashMap<String, String>()
        val pkgs = (usages.keys + opens.keys)
        val apps = pkgs.mapNotNull { pkg ->
            val ms = usages[pkg] ?: 0L
            val count = opens[pkg] ?: 0
            if (ms <= 0L && count == 0) return@mapNotNull null
            AppUsage(
                pkg = pkg,
                label = labelOf(pm, pkg, labelCache),
                usageMs = ms,
                opens = count,
                firstOpenAt = firsts[pkg] ?: 0L,
                lastOpenAt = lasts[pkg] ?: 0L,
                openTimes = times[pkg]?.sorted() ?: emptyList()
            )
        }.sortedWith(
            compareByDescending<AppUsage> { it.usageMs }.thenByDescending { it.opens }
        ).take(60)

        return Snapshot(screenTime, apps)
    }

    private fun labelOf(pm: PackageManager, pkg: String, cache: MutableMap<String, String>): String {
        cache[pkg]?.let { return it }
        val label = try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg.substringAfterLast('.')
        }
        cache[pkg] = label
        return label
    }
}
