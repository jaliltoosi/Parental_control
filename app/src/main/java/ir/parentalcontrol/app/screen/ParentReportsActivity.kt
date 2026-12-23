package ir.parentalcontrol.app.screen

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.store.ChildProfile
import ir.parentalcontrol.core.store.ReportCodec
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import ir.parentalcontrol.core.util.PhotoCrypto
import ir.parentalcontrol.core.util.ShareUid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * نمایش گزارش‌ها در نقش والدین (پشت قفل والدین):
 *  ۱) گزارش‌های ذخیره‌شده روی همین گوشی (مثلاً اگر همین گوشی قبلاً در نقش فرزند پایش شده)
 *  ۲) دریافت مستقیم و رمزگذاری‌شدهٔ گزارش‌های گوشی فرزند از طریق اتصال P2P روی Wi-Fi مشترک
 */
class ParentReportsActivity : AppCompatActivity() {

    companion object {
        /** اگر از دکمهٔ «گزارش عملکرد» یک فرزند باز شود، گزارش همان فرزند خودکار دریافت می‌شود */
        const val EXTRA_CHILD_ID = "child_id"
        const val EXTRA_CHILD_NAME = "child_name"
        const val EXTRA_UID = "uid"
        const val EXTRA_USER = "user"
        const val EXTRA_PASS = "pass"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
    }

    private sealed class FetchOutcome {
        class Success(val reports: List<DailyReport>) : FetchOutcome()
        class Error(val messageRes: Int) : FetchOutcome()
    }

    private lateinit var settings: SettingsStore
    private var fetching = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_parent_reports)
        settings = SettingsStore(this)
        findViewById<Button>(R.id.btnReportsBack).setOnClickListener { finish() }
        loadLocalReports()
        renderChildSources()
        val requestedChildId = intent.getStringExtra(EXTRA_CHILD_ID)
        val extraHost = intent.getStringExtra(EXTRA_HOST)
        val extraPort = intent.getIntExtra(EXTRA_PORT, 0)
        val directEndpoint = if (!extraHost.isNullOrBlank() && extraPort > 0) {
            P2PClient.Endpoint(extraHost, extraPort)
        } else null
        val requestedChild: ChildProfile? =
            requestedChildId?.let { id -> settings.childProfiles().firstOrNull { it.id == id } }
                ?: run {
                    val uid = intent.getStringExtra(EXTRA_UID)
                    val user = intent.getStringExtra(EXTRA_USER)
                    val pass = intent.getStringExtra(EXTRA_PASS)
                    if (!uid.isNullOrBlank() && !user.isNullOrBlank() && pass != null) {
                        ChildProfile(
                            id = "",
                            name = intent.getStringExtra(EXTRA_CHILD_NAME)
                                ?: getString(R.string.photo_default_child_name),
                            uid = uid,
                            username = user,
                            password = pass
                        )
                    } else null
                }
        if (requestedChild != null) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) fetchChildReports(requestedChild, directEndpoint)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtReportsAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
    }

    private fun loadLocalReports() {
        lifecycleScope.launch {
            val reports = withContext(Dispatchers.IO) {
                try {
                    ReportRepository.listDates("0000-01-01", "9999-12-31")
                        .sortedDescending()
                        .take(31)
                        .map { ReportRepository.get(it) }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            if (isFinishing || isDestroyed) return@launch
            renderReports(
                findViewById(R.id.containerLocalReports),
                reports,
                getString(R.string.parent_reports_local_child_name),
                R.string.parent_reports_local_empty
            )
        }
    }

    private fun renderChildSources() {
        val container = findViewById<LinearLayout>(R.id.containerChildSources)
        container.removeAllViews()
        val children = settings.childProfiles()
        if (children.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(R.string.parent_reports_no_children)
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                setPadding(0, 8, 0, 8)
            })
            return
        }
        children.forEach { child ->
            val item = layoutInflater.inflate(R.layout.item_child_report_source, container, false)
            item.findViewById<TextView>(R.id.txtChildReportName).text = child.name
            item.findViewById<TextView>(R.id.txtChildReportInfo).text =
                getString(R.string.child_item_info, ShareUid.format(child.uid), child.username)
            item.findViewById<Button>(R.id.btnFetchChildReports).setOnClickListener {
                fetchChildReports(child)
            }
            container.addView(item)
        }
    }

    private fun fetchChildReports(
        child: ChildProfile,
        directEndpoint: P2PClient.Endpoint? = null
    ) {
        if (fetching) return
        fetching = true
        val root = findViewById<View>(R.id.parentReportsRoot)
        Ui.message(root, R.string.reports_fetching)
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val endpoint = directEndpoint ?: P2PClient.discover(
                        child.uid, child.username, child.password, attempts = 2
                    ) ?: return@withContext FetchOutcome.Error(R.string.reports_child_not_found)
                    val auth = P2PClient.authHeader(child.username, child.password)
                    val encDates = P2PClient.getBytes(endpoint, "/reports/dates", auth, 6000)
                        ?: return@withContext FetchOutcome.Error(R.string.reports_fetch_failed)
                    val datesBytes = PhotoCrypto.decrypt(
                        encDates, child.username, child.password, child.uid
                    ) ?: return@withContext FetchOutcome.Error(R.string.reports_fetch_failed)
                    val arr = JSONArray(String(datesBytes, Charsets.UTF_8))
                    val dates = (0 until arr.length())
                        .mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
                        .sortedDescending()
                        .take(31)
                    val reports = ArrayList<DailyReport>()
                    for (date in dates) {
                        val enc = P2PClient.getBytes(
                            endpoint, "/reports/day?date=$date", auth, 8000
                        ) ?: continue
                        val jsonBytes = PhotoCrypto.decrypt(
                            enc, child.username, child.password, child.uid
                        ) ?: continue
                        try {
                            reports.add(ReportCodec.fromJson(String(jsonBytes, Charsets.UTF_8)))
                        } catch (e: Exception) {
                            // گزارش خراب/ناسازگار نادیده گرفته می‌شود
                        }
                    }
                    // اعمال تنظیمات ذخیره‌شدهٔ والدین و انتقال اسکرین‌شات‌های خودکار در انتظار
                    try {
                        ChildConfigSync.pushIfConfigured(settings, child, attempts = 1)
                    } catch (e: Exception) {
                        // نادیده
                    }
                    try {
                        AutoShotSync.fetchPending(
                            endpoint, child.uid, child.username, child.password, child.name
                        )
                    } catch (e: Exception) {
                        // نادیده؛ اتصال بعدی دوباره تلاش می‌کند
                    }
                    FetchOutcome.Success(reports)
                } catch (e: Exception) {
                    FetchOutcome.Error(R.string.reports_fetch_failed)
                }
            }
            fetching = false
            if (isFinishing || isDestroyed) return@launch
            when (outcome) {
                is FetchOutcome.Success -> {
                    renderReports(
                        findViewById(R.id.containerChildReports),
                        outcome.reports,
                        child.name,
                        R.string.reports_no_reports
                    )
                    if (outcome.reports.isNotEmpty()) {
                        Ui.message(
                            root,
                            getString(
                                R.string.reports_fetched_count,
                                PersianDigits.of(outcome.reports.size)
                            )
                        )
                    }
                }
                is FetchOutcome.Error -> Ui.message(root, outcome.messageRes)
            }
        }
    }

    private fun renderReports(
        container: LinearLayout,
        reports: List<DailyReport>,
        childName: String,
        emptyRes: Int
    ) {
        container.removeAllViews()
        if (reports.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(emptyRes)
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                setPadding(0, 8, 0, 8)
            })
            return
        }
        reports.forEach { r ->
            val item = layoutInflater.inflate(R.layout.item_parent_report, container, false)
            item.findViewById<TextView>(R.id.txtReportTitle).text =
                getString(
                    R.string.report_item_title,
                    TimeUtil.formatDateFullFa(r.date),
                    childName
                )
            item.findViewById<TextView>(R.id.txtReportSummary).text = getString(
                R.string.report_summary_line,
                TimeUtil.formatDuration(r.screenTimeMs),
                PersianDigits.of(r.apps.size),
                PersianDigits.of(r.sites.size),
                PersianDigits.of(r.alerts.size),
                PersianDigits.of(r.messages.size),
                PersianDigits.of(r.searches.size)
            )
            setSection(
                item, R.id.txtReportApps, R.string.report_apps_title,
                r.apps.sortedByDescending { it.usageMs }.take(5).joinToString("\n") {
                    "• ${it.label}: ${TimeUtil.formatDuration(it.usageMs)}"
                }
            )
            setSection(
                item, R.id.txtReportAlerts, R.string.report_alerts_title,
                r.alerts.take(6).joinToString("\n") { "• ${it.message}" }
            )
            setSection(
                item, R.id.txtReportSites, R.string.report_sites_title,
                r.sites.sortedByDescending { it.visits }.take(5).joinToString("\n") {
                    "• ${it.host} (${PersianDigits.of(it.visits)}${if (it.blocked) " — نامناسب" else ""})"
                }
            )
            setSection(
                item, R.id.txtReportMessages, R.string.report_messages_title,
                r.messages.takeLast(5).joinToString("\n") {
                    "• ${it.appLabel}: ${it.text.replace('\n', ' ').take(140)}"
                }
            )
            setSection(
                item, R.id.txtReportSearches, R.string.report_searches_title,
                r.searches.takeLast(5).joinToString("\n") {
                    "• ${it.appLabel}: ${it.query.replace('\n', ' ').take(140)}"
                }
            )
            container.addView(item)
        }
    }

    private fun setSection(item: View, viewId: Int, titleRes: Int, body: String) {
        val tv = item.findViewById<TextView>(viewId)
        if (body.isBlank()) {
            tv.visibility = View.GONE
        } else {
            tv.visibility = View.VISIBLE
            tv.text = getString(titleRes) + "\n" + body
        }
    }
}
