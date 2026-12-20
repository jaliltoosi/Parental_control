package ir.parentalcontrol.app.ui.reports

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.ui.SectionHelp
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.core.export.Exporter
import ir.parentalcontrol.core.model.AlertType
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.model.NoteEntry
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** نوع رکورد گزارش — برای فیلتر نوع در صفحه گزارش‌ها */
enum class ReportKind { SCREEN, APP, SITE, BLOCKED_SITE, ALERT, NOTE, MESSAGE, SEARCH, ANON }

/** ردیف یک رکورد گزارش برای نمایش، جست‌وجو و حذف انتخابی */
data class ReportRow(
    val id: String,
    val dateKey: String,
    val typeLabel: String,
    val title: String,
    val subtitle: String,
    val time: String,
    val sortTs: Long,
    val kind: ReportKind,
    val removable: Boolean = true
)

/**
 * گزارش‌ها: جست‌وجو، فیلتر تاریخ، مشاهده، خروجی CSV و حذف انتخابی
 * (حذف و یادداشت فقط پس از احراز هویت والدین)
 */
class ReportsFragment : Fragment(R.layout.fragment_reports) {

    private lateinit var adapter: ReportAdapter
    private var loaded: List<DailyReport> = emptyList()
    private var query: String = ""
    private var rangeId: Int = R.id.rangeWeek
    private var kindFilter: ReportKind? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        SectionHelp.bind(
            view,
            "reports",
            R.string.help_reports_title,
            R.string.help_reports_body
        )
        adapter = ReportAdapter(
            onClick = { row -> openDetail(row) },
            onSelectionChanged = { updateSelectionLabel() }
        )
        view.findViewById<RecyclerView>(R.id.reportsList).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@ReportsFragment.adapter
            isNestedScrollingEnabled = false
        }

        view.findViewById<EditText>(R.id.searchBox).doAfterTextChanged {
            query = it?.toString()?.trim() ?: ""
            applyFilter()
        }

        view.findViewById<android.widget.RadioGroup>(R.id.rangeGroup).setOnCheckedChangeListener { _, checked ->
            rangeId = checked
            load()
        }

        // فیلتر نوع گزارش (چیپ‌های تک‌انتخابی)
        view.findViewById<com.google.android.material.chip.ChipGroup>(R.id.typeFilterGroup)
            .setOnCheckedStateChangeListener { _, checkedIds ->
                kindFilter = when (checkedIds.firstOrNull()) {
                    R.id.chipApp -> ReportKind.APP
                    R.id.chipSite -> ReportKind.SITE
                    R.id.chipBlockedSite -> ReportKind.BLOCKED_SITE
                    R.id.chipAlert -> ReportKind.ALERT
                    R.id.chipNote -> ReportKind.NOTE
                    R.id.chipMessage -> ReportKind.MESSAGE
                    R.id.chipSearch -> ReportKind.SEARCH
                    R.id.chipAnon -> ReportKind.ANON
                    R.id.chipScreen -> ReportKind.SCREEN
                    else -> null
                }
                applyFilter()
            }

        view.findViewById<Button>(R.id.btnExport).setOnClickListener { exportCsv() }
        view.findViewById<Button>(R.id.btnAddNote).setOnClickListener {
            requireAuth { addNote() }
        }
        view.findViewById<Button>(R.id.btnDeleteSelected).setOnClickListener {
            requireAuth { deleteSelected() }
        }

        view.findViewById<android.widget.RadioGroup>(R.id.rangeGroup)
            .check(if (savedInstanceState == null) R.id.rangeWeek else rangeId)

        load()
    }

    // ---------- بارگذاری ----------

    private fun rangeBounds(): Pair<String, String> {
        val today = TimeUtil.todayKey()
        return when (rangeId) {
            R.id.rangeToday -> today to today
            R.id.rangeMonth -> TimeUtil.shiftDays(today, -29) to today
            R.id.rangeAll -> "0001-01-01" to "9999-12-31"
            else -> TimeUtil.shiftDays(today, -6) to today
        }
    }

    private fun load() {
        if (view == null) return
        val (from, to) = rangeBounds()
        viewLifecycleOwner.lifecycleScope.launch {
            loaded = withContext(Dispatchers.IO) { ReportRepository.loadRange(from, to) }
            applyFilter()
        }
    }

    /** باز کردن صفحه جزئیات یک سطر */
    private fun openDetail(row: ReportRow) {
        val intent = Intent(requireContext(), ReportDetailActivity::class.java)
            .putExtra(ReportDetailActivity.EXTRA_DATE, row.dateKey)
            .putExtra(ReportDetailActivity.EXTRA_ID, row.id)
        startActivity(intent)
    }

    private fun applyFilter() {
        val rows = buildRows(loaded).filter { row ->
            (kindFilter == null || row.kind == kindFilter) && matchesQuery(row, query)
        }
        adapter.submit(rows)
        view?.findViewById<TextView>(R.id.txtEmptyReports)?.visibility =
            if (rows.isEmpty()) View.VISIBLE else View.GONE
        view?.findViewById<TextView>(R.id.txtReportCount)?.text =
            if (rows.isEmpty()) "" else getString(R.string.reports_count, PersianDigits.of(rows.size))
        updateSelectionLabel()
    }

    private fun matchesQuery(row: ReportRow, q: String): Boolean {
        if (q.isEmpty()) return true
        val needle = normalizeFa(q)
        return normalizeFa(row.title).contains(needle) ||
            normalizeFa(row.subtitle).contains(needle) ||
            normalizeFa(row.typeLabel).contains(needle)
    }

    /** یکسان‌سازی حروف عربی/فارسی و ارقام برای جست‌وجوی بهتر */
    private fun normalizeFa(s: String): String = buildString(s.length) {
        for (c in s.lowercase()) {
            append(
                when (c) {
                    'ي' -> 'ی'
                    'ك' -> 'ک'
                    'ة' -> 'ه'
                    in '۰'..'۹' -> '0' + (c - '۰')
                    in '٠'..'٩' -> '0' + (c - '٠')
                    else -> c
                }
            )
        }
    }

    private fun buildRows(reports: List<DailyReport>): List<ReportRow> {
        val rows = ArrayList<ReportRow>(reports.size * 8)
        for (r in reports) {
            val dateFa = TimeUtil.formatDateFa(r.date)

            if (r.screenTimeMs > 0) {
                rows.add(
                    ReportRow(
                        id = "screen|${r.dateKey()}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_screen),
                        title = TimeUtil.formatDuration(r.screenTimeMs),
                        subtitle = dateFa,
                        time = "",
                        sortTs = r.updatedAt,
                        kind = ReportKind.SCREEN,
                        removable = false
                    )
                )
            }

            r.apps.forEach { app ->
                rows.add(
                    ReportRow(
                        id = "app|${r.date}|${app.pkg}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_app),
                        title = app.label,
                        subtitle = "${TimeUtil.formatDuration(app.usageMs)} — " +
                            getString(R.string.opens_count, PersianDigits.of(app.opens)) +
                            (if (app.lastOpenAt > 0) " — " +
                                getString(R.string.last_run, TimeUtil.formatTime(app.lastOpenAt)) else ""),
                        time = TimeUtil.formatTime(app.lastOpenAt),
                        sortTs = app.lastOpenAt,
                        kind = ReportKind.APP
                    )
                )
            }

            r.sites.forEach { site ->
                rows.add(
                    ReportRow(
                        id = "site|${r.date}|${site.host}|${site.blocked}",
                        dateKey = r.date,
                        typeLabel = getString(
                            if (site.blocked) R.string.type_blocked else R.string.type_site
                        ),
                        title = site.host,
                        subtitle = "${PersianDigits.of(site.visits)} بازدید — " +
                            TimeUtil.formatRange(site.firstAt, site.lastAt) +
                            (if (site.links.isNotEmpty()) " — ${site.links.last()}" else "") +
                            (if (site.queries.isNotEmpty()) " — " + getString(R.string.search_query_short, site.queries.last()) else ""),
                        time = TimeUtil.formatTime(site.lastAt),
                        sortTs = site.lastAt,
                        kind = if (site.blocked) ReportKind.BLOCKED_SITE else ReportKind.SITE
                    )
                )
            }

            r.alerts.forEach { alert ->
                rows.add(
                    ReportRow(
                        id = "alert|${r.date}|${alert.key}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_alert),
                        title = alertTypeLabelFor(alert.type),
                        subtitle = alert.message,
                        time = TimeUtil.formatTime(alert.at),
                        sortTs = alert.at,
                        kind = ReportKind.ALERT
                    )
                )
            }

            r.notes.forEach { note ->
                rows.add(
                    ReportRow(
                        id = "note|${r.date}|${note.at}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_note),
                        title = note.text,
                        subtitle = dateFa,
                        time = TimeUtil.formatTime(note.at),
                        sortTs = note.at,
                        kind = ReportKind.NOTE
                    )
                )
            }

            r.messages.forEach { msg ->
                rows.add(
                    ReportRow(
                        id = "msg|${r.date}|${msg.at}|${msg.pkg}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_message),
                        title = msg.text,
                        subtitle = msg.appLabel,
                        time = TimeUtil.formatTime(msg.at),
                        sortTs = msg.at,
                        kind = ReportKind.MESSAGE
                    )
                )
            }

            r.searches.forEach { search ->
                rows.add(
                    ReportRow(
                        id = "srch|${r.date}|${search.at}|${search.pkg}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_search),
                        title = search.query,
                        subtitle = search.appLabel,
                        time = TimeUtil.formatTime(search.at),
                        sortTs = search.at,
                        kind = ReportKind.SEARCH
                    )
                )
            }

            if (r.anonSessions > 0) {
                rows.add(
                    ReportRow(
                        id = "anon|${r.date}",
                        dateKey = r.date,
                        typeLabel = getString(R.string.type_anon),
                        title = "نشست حالت ناشناس",
                        subtitle = "${PersianDigits.of(r.anonSessions)} بار — تاریخچه ثبت نشده است",
                        time = "",
                        sortTs = r.updatedAt,
                        kind = ReportKind.ANON,
                        removable = false
                    )
                )
            }
        }
        return rows.sortedByDescending { it.sortTs }
    }

    private fun DailyReport.dateKey() = date

    private fun alertTypeLabelFor(type: String): String = when (type) {
        AlertType.SCREEN_LIMIT -> "سقف هشدار زمان صفحه"
        AlertType.APP_LIMIT -> "سقف هشدار برنامه"
        AlertType.BLOCKED_SITE -> "سایت نامناسب (هشدار)"
        AlertType.ANON_MODE -> "حالت ناشناس"
        AlertType.SERVICE_OFF -> "سرویس غیرفعال"
        AlertType.SUSPICIOUS -> "فعالیت مشکوک"
        else -> "هشدار"
    }

    // ---------- احراز هویت ----------

    private fun requireAuth(onGranted: () -> Unit) {
        if (ParentalGate.isUnlocked()) {
            onGranted()
            return
        }
        ParentalAuth.authenticate(requireActivity(), SettingsStore(requireContext())) { ok ->
            if (ok) onGranted()
        }
    }

    // ---------- خروجی ----------

    private fun exportCsv() {
        if (loaded.isEmpty()) {
            Ui.message(view, R.string.reports_empty)
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    Exporter.writeCsvFile(File(requireContext().cacheDir, "export"), loaded)
                }
                shareFile(file)
                Ui.message(view, R.string.export_done)
            } catch (e: Exception) {
                Ui.message(view, R.string.export_failed)
            }
        }
    }

    private fun shareFile(file: File) {
        val uri = FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.btn_export)))
    }

    // ---------- یادداشت رضایت‌مند ----------

    private fun addNote() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_input, null)
        dialogView.findViewById<TextInputLayout>(R.id.inputLayout).hint =
            getString(R.string.note_prompt)
        val input = dialogView.findViewById<TextInputEditText>(R.id.inputText).apply {
            maxLines = 3
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.btn_add_note)
            .setView(dialogView)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val text = input.text?.toString().orEmpty().trim()
                if (text.isEmpty()) return@setPositiveButton
                val fragmentView = view
                viewLifecycleOwner.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        ReportRepository.mutate(TimeUtil.todayKey()) { r ->
                            r.copy(
                                notes = r.notes + NoteEntry(System.currentTimeMillis(), text),
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    }
                    Ui.message(fragmentView, R.string.note_saved)
                    load()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- حذف انتخابی ----------

    private fun updateSelectionLabel() {
        val tv = view?.findViewById<TextView>(R.id.txtSelected) ?: return
        val count = adapter.selected.size
        if (count == 0) {
            tv.visibility = View.GONE
        } else {
            tv.visibility = View.VISIBLE
            tv.text = getString(R.string.selected_count, PersianDigits.of(count))
        }
    }

    private fun deleteSelected() {
        val selected = adapter.selected.toList()
        if (selected.isEmpty()) {
            Ui.message(view, R.string.reports_empty)
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.delete_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ -> performDelete(selected) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun performDelete(ids: List<String>) {
        viewLifecycleOwner.lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                var count = 0
                ids.groupBy { id -> id.split('|')[1] }.forEach { (dateKey, rowIds) ->
                    ReportRepository.mutate(dateKey) { r ->
                        var cur = r
                        rowIds.forEach { id ->
                            val parts = id.split('|')
                            when (parts[0]) {
                                "app" -> cur = cur.copy(apps = cur.apps.filterNot { it.pkg == parts[2] })
                                "site" -> cur = cur.copy(
                                    sites = cur.sites.filterNot {
                                        it.host == parts[2] && it.blocked.toString() == parts[3]
                                    }
                                )
                                "alert" -> {
                                    val key = id.substringAfter("alert|$dateKey|")
                                    cur = cur.copy(alerts = cur.alerts.filterNot { it.key == key })
                                }
                                "note" -> cur = cur.copy(
                                    notes = cur.notes.filterNot { it.at.toString() == parts[2] }
                                )
                                "msg" -> cur = cur.copy(
                                    messages = cur.messages.filterNot {
                                        it.at.toString() == parts[2] && it.pkg == parts.getOrNull(3)
                                    }
                                )
                                "srch" -> cur = cur.copy(
                                    searches = cur.searches.filterNot {
                                        it.at.toString() == parts[2] && it.pkg == parts.getOrNull(3)
                                    }
                                )
                                "anon" -> cur = cur.copy(anonSessions = 0)
                            }
                        }
                        count += rowIds.size
                        cur
                    }
                }
                count
            }
            adapter.clearSelection()
            Ui.message(view, getString(R.string.deleted_count, PersianDigits.of(deleted)))
            load()
        }
    }
}

/** Adapter ساده ردیف‌های گزارش با انتخاب چندتایی (لمس سطر → جزئیات) */
private class ReportAdapter(
    private val onClick: (ReportRow) -> Unit,
    private val onSelectionChanged: () -> Unit = {}
) : RecyclerView.Adapter<ReportAdapter.VH>() {

    private val items = mutableListOf<ReportRow>()
    val selected = linkedSetOf<String>()

    fun submit(rows: List<ReportRow>) {
        val previous = selected.toSet()
        items.clear()
        items.addAll(rows)
        selected.retainAll(items.map { it.id }.toSet())
        selected.addAll(previous.filter { id -> items.any { it.id == id } })
        notifyDataSetChanged()
    }

    fun clearSelection() {
        selected.clear()
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val check: CheckBox = view.findViewById(R.id.checkSelect)
        val title: TextView = view.findViewById(R.id.txtTitle)
        val sub: TextView = view.findViewById(R.id.txtSub)
        val type: TextView = view.findViewById(R.id.txtType)
        val time: TextView = view.findViewById(R.id.txtTime)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_report, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = items[position]
        holder.title.text = row.title
        holder.sub.text = row.subtitle
        holder.type.text = row.typeLabel
        holder.time.text = row.time
        holder.time.visibility = if (row.time.isEmpty()) View.INVISIBLE else View.VISIBLE

        holder.check.visibility = if (row.removable) View.VISIBLE else View.INVISIBLE
        holder.check.setOnCheckedChangeListener(null)
        holder.check.isChecked = row.id in selected

        // تیک چک‌باکس = انتخاب برای حذف
        holder.check.setOnClickListener {
            if (holder.check.isChecked) selected.add(row.id) else selected.remove(row.id)
            notifyItemChanged(position)
            onSelectionChanged()
        }
        // لمس خود سطر = مشاهده جزئیات
        holder.itemView.setOnClickListener { onClick(row) }
        holder.itemView.isLongClickable = true
        holder.itemView.setOnLongClickListener {
            if (!row.removable) return@setOnLongClickListener true
            if (row.id in selected) selected.remove(row.id) else selected.add(row.id)
            notifyItemChanged(position)
            onSelectionChanged()
            true
        }
    }
}
