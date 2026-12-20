package ir.parentalcontrol.app.ui.dashboard

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.SectionHelp
import ir.parentalcontrol.app.ui.widgets.BarChartView
import ir.parentalcontrol.core.export.Exporter
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** داشبورد: مصرف امروز، نمودار هفتگی، برنامه‌ها، شبکه‌های اجتماعی، مرورگر و خلاصه */
class DashboardFragment : Fragment(R.layout.fragment_dashboard) {

    private data class Data(
        val today: DailyReport,
        val week: List<DailyReport>, // از قدیمی‌ترین به جدیدترین
        val social: Set<String>,
        val screenLimitMin: Int
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        SectionHelp.bind(
            view,
            "dashboard",
            R.string.help_dashboard_title,
            R.string.help_dashboard_body
        )
        load()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        if (view == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) { collect() }
            render(data)
        }
    }

    private fun collect(): Data {
        val settings = SettingsStore(requireContext())
        val today = TimeUtil.todayKey()
        val week = (6 downTo 0).map { ReportRepository.get(TimeUtil.shiftDays(today, -it)) }
        return Data(
            today = ReportRepository.get(today),
            week = week,
            social = settings.socialPackages,
            screenLimitMin = settings.screenDailyLimitMin
        )
    }

    private fun render(data: Data) {
        val v = view ?: return

        v.findViewById<TextView>(R.id.txtDate).text =
            TimeUtil.formatDateFullFa(data.today.date)

        // مصرف امروز
        v.findViewById<TextView>(R.id.txtScreenTime).text =
            TimeUtil.formatDuration(data.today.screenTimeMs)
        val limitMs = data.screenLimitMin * 60_000L
        val progress = if (limitMs > 0) {
            ((data.today.screenTimeMs.toFloat() / limitMs) * 100).toInt().coerceIn(0, 100)
        } else 0
        v.findViewById<ProgressBar>(R.id.progressScreen).progress = progress
        v.findViewById<TextView>(R.id.txtScreenLimit).text =
            getString(R.string.of_limit, PersianDigits.of(data.screenLimitMin))

        // نمودار هفتگی
        val chart = v.findViewById<BarChartView>(R.id.chartWeek)
        chart.limitMs = limitMs
        chart.bars = data.week.reversed().map {
            BarChartView.Bar(
                label = TimeUtil.weekdayFa(it.date).take(1),
                value = it.screenTimeMs
            )
        }

        // پرمصرف‌ترین برنامه‌ها
        val apps = v.findViewById<LinearLayout>(R.id.containerApps)
        apps.removeAllViews()
        val topApps = data.today.apps.take(5)
        val maxUsage = topApps.maxOfOrNull { it.usageMs } ?: 1L
        topApps.forEach { app ->
            addRow(
                apps, app.label,
                TimeUtil.formatDuration(app.usageMs),
                getString(R.string.last_run, TimeUtil.formatTime(app.lastOpenAt)),
                getString(R.string.opens_count, PersianDigits.of(app.opens)),
                fraction(app.usageMs, maxUsage)
            )
        }

        // شبکه‌های اجتماعی
        val social = v.findViewById<LinearLayout>(R.id.containerSocial)
        social.removeAllViews()
        val socialApps = data.today.apps.filter { it.pkg in data.social }
        if (socialApps.isEmpty()) {
            addRow(social, getString(R.string.no_social_selected), "", "", "", 0)
        } else {
            val maxSocial = socialApps.maxOf { it.usageMs }.coerceAtLeast(1L)
            socialApps.forEach { app ->
                addRow(
                    social, app.label,
                    TimeUtil.formatDuration(app.usageMs),
                    getString(R.string.last_run, TimeUtil.formatTime(app.lastOpenAt)),
                    getString(R.string.opens_count, PersianDigits.of(app.opens)),
                    fraction(app.usageMs, maxSocial)
                )
            }
        }

        // مرورگر
        val sites = v.findViewById<LinearLayout>(R.id.containerSites)
        sites.removeAllViews()
        val topSites = data.today.sites.filter { !it.blocked }.take(5)
        if (topSites.isEmpty()) {
            addRow(sites, getString(R.string.no_data), "", "", "", 0)
        } else {
            val maxVisits = topSites.maxOf { it.visits }.toLong()
            topSites.forEach { site ->
                addRow(
                    sites, site.host,
                    "${PersianDigits.of(site.visits)} بار",
                    TimeUtil.formatRange(site.firstAt, site.lastAt),
                    if (site.blocked) getString(R.string.type_blocked) else "",
                    fraction(site.visits.toLong(), maxVisits)
                )
            }
        }

        // خلاصه
        v.findViewById<TextView>(R.id.txtSummary).text = buildString {
            append(Exporter.shortSummary(data.today))
            val visits = data.today.sites.sumOf { it.visits }
            append('\n')
            append(
                getString(
                    R.string.sites_count,
                    PersianDigits.of(visits),
                    PersianDigits.of(data.today.sites.size)
                )
            )
            if (data.today.blockedAttempts > 0) {
                append(" • ")
                append(getString(R.string.blocked_count, PersianDigits.of(data.today.blockedAttempts)))
            }
            append('\n')
            append(
                getString(
                    R.string.alerts_count,
                    PersianDigits.of(data.today.alerts.size)
                )
            )
        }

        val hasAnyData = data.week.any { it.updatedAt > 0L }
        v.findViewById<TextView>(R.id.txtEmpty).visibility =
            if (hasAnyData) View.GONE else View.VISIBLE
    }

    private fun fraction(value: Long, max: Long): Int =
        if (max <= 0) 0 else ((value.toFloat() / max) * 1000).toInt().coerceIn(0, 1000)

    private fun addRow(
        container: LinearLayout,
        title: String,
        value: String,
        sub: String,
        extra: String,
        progress: Int
    ) {
        val row = layoutInflater.inflate(R.layout.item_stat_row, container, false)
        row.findViewById<TextView>(R.id.txtTitle).text = title
        row.findViewById<TextView>(R.id.txtValue).text = value
        row.findViewById<TextView>(R.id.txtSub).text = sub
        row.findViewById<TextView>(R.id.txtExtra).text = extra
        row.findViewById<ProgressBar>(R.id.rowProgress).progress = progress
        container.addView(row)
    }
}
