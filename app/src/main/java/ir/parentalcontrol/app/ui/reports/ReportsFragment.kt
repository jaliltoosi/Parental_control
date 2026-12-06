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
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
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

/** ردیف یک رکورد گزارش برای نمایش، جست‌وجو و حذف انتخابی */
data class ReportRow(
    val id: String,
    val dateKey: String,
    val typeLabel: String,
    val title: String,
    val subtitle: String,
    val time: String,
    val sortTs: Long,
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

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = ReportAdapter(onClick = { row -> openDetail(row) })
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
            query.isEmpty() ||
                row.title.contains(query, ignoreCase = true) ||
                row.subtitle.contains(query, ignoreCase = true) ||
                row.typeLabel.contains(query, ignoreCase = true)
        }
        adapter.submit(rows)
        view?.findViewById<TextView>(R.id.txtEmptyReports)?.visibility =
            if (rows.isEmpty()) View.VISIBLE else View.GONE
        updateSelectionLabel()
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
                        sortTs = app.lastOpenAt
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
                            TimeUtil.formatRange(site.firstAt, site.lastAt),
                        time = TimeUtil.formatTime(site.lastAt),
                        sortTs = site.lastAt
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
                        sortTs = alert.at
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
                        sortTs = note.at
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
                        removable = false
                    )
                )
            }
        }
        return rows.sortedByDescending { it.sortTs }
    }

    private fun DailyReport.dateKey() = date

    private fun alertTypeLabelFor(type: String): String = when (type) {
        AlertType.SCREEN_LIMIT -> "محدودیت زمان صفحه"
        AlertType.APP_LIMIT -> "محدودیت برنامه"
        AlertType.BLOCKED_SITE -> "سایت مسدود"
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
            Toast.makeText(context, R.string.reports_empty, Toast.LENGTH_SHORT).show()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    Exporter.writeCsvFile(File(requireContext().cacheDir, "export"), loaded)
                }
                shareFile(file)
                Toast.makeText(context, R.string.export_done, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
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
        val input = EditText(requireContext()).apply {
            hint = getString(R.string.note_prompt)
            maxLines = 3
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.btn_add_note)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) return@setPositiveButton
                viewLifecycleOwner.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        ReportRepository.mutate(TimeUtil.todayKey()) { r ->
                            r.copy(
                                notes = r.notes + NoteEntry(System.currentTimeMillis(), text),
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    }
                    Toast.makeText(context, R.string.note_saved, Toast.LENGTH_SHORT).show()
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
            Toast.makeText(context, R.string.reports_empty, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(requireContext())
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
            Toast.makeText(context, getString(R.string.deleted_count, PersianDigits.of(deleted)), Toast.LENGTH_SHORT).show()
            load()
        }
    }
}

/** Adapter ساده ردیف‌های گزارش با انتخاب چندتایی (لمس سطر → جزئیات) */
private class ReportAdapter(
    private val onClick: (ReportRow) -> Unit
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
        }
        // لمس خود سطر = مشاهده جزئیات
        holder.itemView.setOnClickListener { onClick(row) }
        holder.itemView.isLongClickable = true
        holder.itemView.setOnLongClickListener {
            if (!row.removable) return@setOnLongClickListener true
            if (row.id in selected) selected.remove(row.id) else selected.add(row.id)
            notifyItemChanged(position)
            true
        }
    }
}
