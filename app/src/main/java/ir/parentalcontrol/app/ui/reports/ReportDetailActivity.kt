package ir.parentalcontrol.app.ui.reports

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.KnownPackages
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.model.MAX_TIMELINE_POINTS
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * جزئیات یک سطر از گزارش: با لمس هر سطر در صفحه «گزارش‌ها» باز می‌شود.
 *
 * داده نمایش‌داده‌شده همان چیزی است که واقعاً ثبت شده (زمان باز شدن، مدت، دامنه‌ها،
 * متن پیام‌های چت و جست‌وجوها) + یادداشت شفاف درباره آنچه هرگز ثبت نمی‌شود
 * (رمز عبور، تصاویر، فایل‌ها، آدرس کامل و اطلاعات ورود).
 */
class ReportDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE = "date"
        const val EXTRA_ID = "id"
    }

    private lateinit var container: LinearLayout
    private var dateKey: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_report_detail)
        container = findViewById(R.id.detailContainer)
        findViewById<Button>(R.id.btnDetailBack).setOnClickListener { finish() }
        val date = intent.getStringExtra(EXTRA_DATE)
        val id = intent.getStringExtra(EXTRA_ID)
        if (date.isNullOrEmpty() || id.isNullOrEmpty()) {
            finish()
            return
        }
        dateKey = date

        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) { ReportRepository.get(date) }
            render(report, id)
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtDetailAppName).text = displayAppName()
        ir.parentalcontrol.app.ui.ParentalAuth.GateGuard.enforce(this)
    }

    // ---------- رندر ----------

    private fun render(report: DailyReport, id: String) {
        val parts = id.split('|')
        val dateFa = TimeUtil.formatDateFa(report.date)
        when (parts.firstOrNull()) {
            "screen" -> renderDay(report, dateFa)
            "anon" -> renderAnon(report, dateFa)
            "app" -> if (parts.size >= 3) renderApp(report, parts[2], dateFa)
            "site" -> if (parts.size >= 3) {
                renderSite(report, parts[2], parts.getOrNull(3) == "true", dateFa)
            }
            "alert" -> if (parts.size >= 3) renderAlert(report, id.substringAfter("|${parts[1]}|"), dateFa)
            "note" -> if (parts.size >= 3) renderNote(report, parts[2], dateFa)
            "msg" -> if (parts.size >= 3) {
                renderMessage(report, parts[2], parts.getOrNull(3), dateFa)
            }
            "srch" -> if (parts.size >= 3) {
                renderSearch(report, parts[2], parts.getOrNull(3), dateFa)
            }
        }
        if (container.childCount == 0) {
            paragraph(getString(R.string.detail_not_found))
        }
    }

    /** جمع کل یک روز */
    private fun renderDay(r: DailyReport, dateFa: String) {
        setType(R.string.type_screen)
        title(getString(R.string.detail_day_title, dateFa))
        subtitle(TimeUtil.formatDuration(r.screenTimeMs))

        val s = section(getString(R.string.detail_day_summary))
        row(s, getString(R.string.detail_total_screen), TimeUtil.formatDuration(r.screenTimeMs))
        row(s, getString(R.string.detail_app_count), PersianDigits.of(r.apps.size))
        row(s, getString(R.string.detail_site_count), PersianDigits.of(r.sites.size))
        row(
            s,
            getString(R.string.detail_blocked_count),
            PersianDigits.of(r.blockedAttempts)
        )
        row(s, getString(R.string.detail_alert_count), PersianDigits.of(r.alerts.size))
        if (r.messages.isNotEmpty()) {
            row(s, getString(R.string.detail_message_count), PersianDigits.of(r.messages.size))
        }
        if (r.searches.isNotEmpty()) {
            row(s, getString(R.string.detail_search_count), PersianDigits.of(r.searches.size))
        }
        row(s, getString(R.string.detail_anon_count), PersianDigits.of(r.anonSessions))

        if (r.apps.isNotEmpty()) {
            val a = section(getString(R.string.detail_top_apps))
            r.apps.take(10).forEach {
                row(a, it.label, TimeUtil.formatDuration(it.usageMs))
            }
        }
        if (r.sites.isNotEmpty()) {
            val s2 = section(getString(R.string.detail_day_sites))
            r.sites.take(15).forEach {
                row(
                    s2,
                    it.host,
                    PersianDigits.of(it.visits) + "× " +
                        (if (it.blocked) getString(R.string.detail_blocked_mark) else "")
                )
            }
        }
        privacyNote()
    }

    /** جزئیات یک برنامه (مثلاً ایتا) */
    private fun renderApp(r: DailyReport, pkg: String, dateFa: String) {
        val app = r.appUsage(pkg)
        if (app == null) {
            paragraph(getString(R.string.detail_not_found))
            return
        }
        setType(R.string.type_app)
        title(app.label)
        subtitle("$dateFa — ${app.pkg}")

        val s = section(getString(R.string.detail_usage_stats))
        row(s, getString(R.string.detail_usage), TimeUtil.formatDuration(app.usageMs))
        row(
            s,
            getString(R.string.detail_opens),
            getString(R.string.opens_count, PersianDigits.of(app.opens))
        )
        row(
            s,
            getString(R.string.detail_first_run),
            if (app.firstOpenAt > 0) TimeUtil.formatTime(app.firstOpenAt) else "—"
        )
        row(
            s,
            getString(R.string.detail_last_run),
            if (app.lastOpenAt > 0) TimeUtil.formatTime(app.lastOpenAt) else "—"
        )
        if (r.screenTimeMs > 0 && app.usageMs > 0) {
            val percent = app.usageMs * 100 / r.screenTimeMs
            row(s, getString(R.string.detail_share), "${PersianDigits.of(percent)}٪")
        }

        // زمان‌های دقیق باز شدن
        if (app.openTimes.isNotEmpty()) {
            val t = section(getString(R.string.detail_open_times))
            paragraphIn(
                t,
                app.openTimes.takeLast(MAX_TIMELINE_POINTS)
                    .joinToString("، ") { TimeUtil.formatTime(it) }
            )
        }

        // سایت‌ها فقط برای مرورگرها معنا دارد
        if (KnownPackages.isBrowser(pkg) && r.sites.isNotEmpty()) {
            val b = section(getString(R.string.detail_browser_sites))
            r.sites.take(20).forEach {
                row(
                    b,
                    it.host,
                    TimeUtil.formatRange(it.firstAt, it.lastAt) +
                        (if (it.blocked) " — " + getString(R.string.detail_blocked_mark) else "")
                )
            }
        }

        // هشدارهای مرتبط با همین برنامه
        val related = r.alerts.filter { it.key.endsWith("@$pkg") || it.message.contains(app.label) }
        val al = section(getString(R.string.detail_related_alerts))
        if (related.isEmpty()) {
            paragraphIn(al, getString(R.string.detail_no_related))
        } else {
            related.forEach {
                paragraphIn(
                    al,
                    "• ${TimeUtil.formatTime(it.at)} — ${it.message}",
                    R.color.danger
                )
            }
        }
        privacyNote()
    }

    /** جزئیات یک دامنه بازدیدشده */
    private fun renderSite(r: DailyReport, host: String, blocked: Boolean, dateFa: String) {
        // همان رکوردی نمایش داده می‌شود که کاربر روی آن زده (مسدود یا غیرمسدود)
        val site = r.sites.find { it.host == host && it.blocked == blocked }
            ?: r.sites.find { it.host == host }
        if (site == null) {
            paragraph(getString(R.string.detail_not_found))
            return
        }
        setType(if (site.blocked) R.string.type_blocked else R.string.type_site)
        title(site.host)
        subtitle("$dateFa — ${if (site.blocked) getString(R.string.detail_blocked_hint) else getString(R.string.type_site)}")

        val s = section(getString(R.string.detail_visit_stats))
        row(s, getString(R.string.detail_visits), getString(R.string.opens_count, PersianDigits.of(site.visits)))
        row(s, getString(R.string.detail_first_visit), TimeUtil.formatTime(site.firstAt))
        row(s, getString(R.string.detail_last_visit), TimeUtil.formatTime(site.lastAt))
        row(
            s,
            getString(R.string.detail_blocked_status),
            getString(if (site.blocked) R.string.detail_blocked_yes else R.string.detail_blocked_no)
        )

        if (site.times.isNotEmpty()) {
            val t = section(getString(R.string.detail_visit_times))
            paragraphIn(
                t,
                site.times.takeLast(MAX_TIMELINE_POINTS)
                    .joinToString("، ") { TimeUtil.formatTime(it) }
            )
        }

        // کانال/گروه/لینک‌های بازدیدشده در این دامنه (فقط مسیر، بدون پارامتر)
        if (site.links.isNotEmpty()) {
            val l = section(getString(R.string.detail_site_links))
            site.links.forEach { link ->
                paragraphIn(l, "• ${site.host}$link")
            }
        }

        // عبارت‌های جست‌وجوشده در این دامنه (فقط پارامترهای استاندارد جست‌وجو)
        if (site.queries.isNotEmpty()) {
            val qSection = section(getString(R.string.detail_site_queries))
            site.queries.forEach { q ->
                paragraphIn(qSection, "• «$q»")
            }
        }

        val related = r.alerts.filter { it.key == "BLOCKED_SITE@${r.date}@$host" }
        if (related.isNotEmpty()) {
            val al = section(getString(R.string.detail_related_alerts))
            related.forEach {
                paragraphIn(al, "• ${TimeUtil.formatTime(it.at)} — ${it.message}", R.color.danger)
            }
        }
        if (site.blocked) paragraph(getString(R.string.detail_blocked_legal))
        else paragraph(getString(R.string.detail_site_privacy))
    }

    /** جزئیات یک هشدار */
    private fun renderAlert(r: DailyReport, key: String, dateFa: String) {
        val alert = r.alerts.find { it.key == key } ?: r.alerts.firstOrNull()
        if (alert == null) {
            paragraph(getString(R.string.detail_not_found))
            return
        }
        setType(R.string.type_alert)
        title(getString(R.string.detail_alert_title))
        subtitle("$dateFa — ${TimeUtil.formatTime(alert.at)}")

        val s = section(getString(R.string.detail_alert_info))
        row(s, getString(R.string.detail_alert_time), TimeUtil.formatTime(alert.at))
        row(s, getString(R.string.detail_alert_key), alert.key)
        section(getString(R.string.detail_alert_message))
        paragraph(alert.message)

        if (alert.type == ir.parentalcontrol.core.model.AlertType.ANON_MODE) {
            paragraph(getString(R.string.detail_blocked_legal))
        }
    }

    /** جزئیات یک یادداشت رضایت‌مند */
    private fun renderNote(r: DailyReport, at: String, dateFa: String) {
        val note = r.notes.find { it.at.toString() == at } ?: r.notes.firstOrNull()
        if (note == null) {
            paragraph(getString(R.string.detail_not_found))
            return
        }
        setType(R.string.type_note)
        title(getString(R.string.detail_note_title))
        subtitle("$dateFa — ${TimeUtil.formatTime(note.at)}")

        section(getString(R.string.detail_note_text))
        paragraph(note.text)
        paragraph(getString(R.string.detail_note_privacy))
    }

    /** جزئیات یک متن چت ذخیره‌شده */
    private fun renderMessage(r: DailyReport, at: String, pkg: String?, dateFa: String) {
        val msg = r.messages.find { it.at.toString() == at && (pkg == null || it.pkg == pkg) }
            ?: r.messages.find { it.at.toString() == at }
        if (msg == null) {
            paragraph(getString(R.string.detail_not_found))
            return
        }
        setType(R.string.type_message)
        title(msg.appLabel)
        subtitle("$dateFa — ${TimeUtil.formatTime(msg.at)}")

        val s = section(getString(R.string.detail_message_info))
        row(s, getString(R.string.detail_message_app), msg.appLabel)
        row(s, getString(R.string.detail_message_time), TimeUtil.formatTime(msg.at))
        row(s, getString(R.string.detail_message_pkg), msg.pkg)
        section(getString(R.string.detail_message_text))
        paragraph(msg.text)
        paragraph(getString(R.string.detail_message_privacy))
    }

    /** جزئیات یک عبارت جست‌وجوشده */
    private fun renderSearch(r: DailyReport, at: String, pkg: String?, dateFa: String) {
        val search = r.searches.find { it.at.toString() == at && (pkg == null || it.pkg == pkg) }
            ?: r.searches.find { it.at.toString() == at }
        if (search == null) {
            paragraph(getString(R.string.detail_not_found))
            return
        }
        setType(R.string.type_search)
        title(search.query)
        subtitle("$dateFa — ${TimeUtil.formatTime(search.at)}")

        val s = section(getString(R.string.detail_search_info))
        row(s, getString(R.string.detail_search_app), search.appLabel)
        row(s, getString(R.string.detail_search_time), TimeUtil.formatTime(search.at))
        row(s, getString(R.string.detail_search_pkg), search.pkg)
        section(getString(R.string.detail_search_query))
        paragraph("«${search.query}»")
        paragraph(getString(R.string.detail_search_privacy))
    }

    /** حالت ناشناس */
    private fun renderAnon(r: DailyReport, dateFa: String) {
        setType(R.string.type_anon)
        title(getString(R.string.detail_anon_title))
        subtitle(dateFa)

        val s = section(getString(R.string.detail_anon_info))
        row(s, getString(R.string.detail_anon_count), PersianDigits.of(r.anonSessions))
        paragraph(getString(R.string.detail_anon_explain))
        paragraph(getString(R.string.detail_blocked_legal))
    }

    // ---------- عناصر کمکی ----------

    private fun setType(res: Int) {
        findViewById<TextView>(R.id.txtDetailType).text = getString(res)
    }

    private fun title(text: String) {
        findViewById<TextView>(R.id.txtDetailTitle).text = text
    }

    private fun subtitle(text: String) {
        findViewById<TextView>(R.id.txtDetailSub).text = text
    }

    private fun section(label: String): LinearLayout {
        val head = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.primary))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(16), 0, dp(6))
        }
        container.addView(head)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(body)
        return body
    }

    private fun row(parent: LinearLayout, label: String, value: String) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        line.addView(TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        line.addView(TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            gravity = android.view.Gravity.END
        })
        parent.addView(line)
    }

    private fun paragraph(text: String) {
        container.addView(makeParagraph(text, R.color.muted))
    }

    private fun paragraphIn(parent: LinearLayout, text: String, colorRes: Int = R.color.muted) {
        parent.addView(makeParagraph(text, colorRes))
    }

    private fun makeParagraph(text: String, colorRes: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 13f
            setLineSpacing(3f, 1f)
            setTextColor(ContextCompat.getColor(context, colorRes))
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun privacyNote() {
        val head = TextView(this).apply {
            text = getString(R.string.detail_privacy_head)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(context, R.color.primary))
            setPadding(0, dp(18), 0, dp(2))
        }
        container.addView(head)
        container.addView(makeParagraph(getString(R.string.detail_privacy_body), R.color.muted))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
