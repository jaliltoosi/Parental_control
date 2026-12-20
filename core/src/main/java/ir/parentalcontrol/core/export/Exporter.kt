package ir.parentalcontrol.core.export

import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * خروجی گزارش به CSV (UTF-8 با BOM برای نمایش درست فارسی در Excel).
 * فایل خروجی در cacheDir ذخیره و از طریق FileProvider به‌اشتراک گذاشته می‌شود.
 */
object Exporter {

    fun buildCsv(reports: List<DailyReport>): String {
        val sb = StringBuilder()
        sb.append('﻿') // BOM
        sb.append("تاریخ,ساعت,نوع,جزئیات,مدت(دقیقه),تعداد\n")

        for (r in reports.sortedByDescending { it.date }) {
            val dateFa = TimeUtil.formatDateFa(r.date)

            if (r.screenTimeMs > 0) {
                sb.append(csvRow(dateFa, "—", "جمع استفاده صفحه", "—",
                    (r.screenTimeMs / 60_000).toString(), ""))
            }

            r.apps.forEach { a ->
                sb.append(
                    csvRow(
                        dateFa,
                        TimeUtil.formatTime(a.lastOpenAt),
                        "برنامه",
                        a.label,
                        (a.usageMs / 60_000).toString(),
                        a.opens.toString()
                    )
                )
            }

            r.sites.forEach { s ->
                val detail = buildString {
                    append(s.host)
                    if (s.links.isNotEmpty()) append(' ').append(s.links.joinToString(" "))
                    if (s.queries.isNotEmpty()) {
                        append(" | جست‌وجو: ").append(s.queries.joinToString(" | "))
                    }
                }
                sb.append(
                    csvRow(
                        dateFa,
                        TimeUtil.formatTime(s.lastAt),
                        if (s.blocked) "سایت نامناسب (هشدار)" else "سایت بازدیدشده",
                        detail,
                        "",
                        s.visits.toString()
                    )
                )
            }

            r.alerts.forEach { al ->
                sb.append(csvRow(dateFa, TimeUtil.formatTime(al.at), "هشدار", al.message, "", ""))
            }

            r.notes.forEach { n ->
                sb.append(csvRow(dateFa, TimeUtil.formatTime(n.at), "یادداشت رضایت‌مند", n.text, "", ""))
            }

            r.messages.forEach { m ->
                sb.append(
                    csvRow(
                        dateFa,
                        TimeUtil.formatTime(m.at),
                        "متن چت (${m.appLabel})",
                        m.text,
                        "",
                        ""
                    )
                )
            }

            r.searches.forEach { s ->
                sb.append(
                    csvRow(
                        dateFa,
                        TimeUtil.formatTime(s.at),
                        "جست‌وجو (${s.appLabel})",
                        s.query,
                        "",
                        ""
                    )
                )
            }

            if (r.anonSessions > 0) {
                sb.append(
                    csvRow(dateFa, "—", "حالت ناشناس", "محدودیت ثبت تاریخچه شناسایی شد", "",
                        r.anonSessions.toString())
                )
            }
        }
        return sb.toString()
    }

    private fun csvRow(date: String, time: String, type: String, detail: String, minutes: String, count: String): String {
        fun esc(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
        return listOf(date, time, type, detail, minutes, count).joinToString(",") { esc(it) } + "\n"
    }

    /** نوشتن فایل خروجی در کش برنامه */
    fun writeCsvFile(dir: File, reports: List<DailyReport>): File {
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val file = File(dir, "report_$stamp.csv")
        file.writeText(buildCsv(reports), Charsets.UTF_8)
        return file
    }

    /** خلاصه متنی کوتاه برای نمایش در داشبورد */
    fun shortSummary(report: DailyReport): String = buildString {
        append("📊 ${PersianDigits.of(TimeUtil.formatDateFullFa(report.date))}\n")
        append("⏱ مصرف صفحه: ${TimeUtil.formatDuration(report.screenTimeMs)}\n")
        append("🌐 بازدیدها: ${PersianDigits.of(report.sites.sumOf { it.visits })} بار")
        if (report.blockedAttempts > 0) append(" (${PersianDigits.of(report.blockedAttempts)} هشدار سایت نامناسب)")
        append('\n')
        append("🔔 هشدارها: ${PersianDigits.of(report.alerts.size)}")
        if (report.messages.isNotEmpty()) {
            append("\n💬 پیام‌های چت ذخیره‌شده: ${PersianDigits.of(report.messages.size)}")
        }
        if (report.searches.isNotEmpty()) {
            append("\n🔎 جست‌وجوها: ${PersianDigits.of(report.searches.size)}")
        }
        if (report.anonSessions > 0) {
            append("\n🕶 حالت ناشناس: ${PersianDigits.of(report.anonSessions)} نشست")
        }
    }
}
