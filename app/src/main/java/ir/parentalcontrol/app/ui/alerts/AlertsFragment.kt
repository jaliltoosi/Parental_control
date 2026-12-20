package ir.parentalcontrol.app.ui.alerts

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.SectionHelp
import ir.parentalcontrol.core.model.AlertEntry
import ir.parentalcontrol.core.model.AlertType
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.time.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** فهرست هشدارهای ۳۰ روز گذشته */
class AlertsFragment : Fragment(R.layout.fragment_alerts) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        SectionHelp.bind(
            view,
            "alerts",
            R.string.help_alerts_title,
            R.string.help_alerts_body
        )
        val list = view.findViewById<RecyclerView>(R.id.alertsList)
        list.layoutManager = LinearLayoutManager(context)
        val adapter = AlertAdapter()
        list.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            val alerts = withContext(Dispatchers.IO) { loadAlerts() }
            adapter.submit(alerts)
            view.findViewById<TextView>(R.id.txtEmptyAlerts).visibility =
                if (alerts.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun loadAlerts(): List<AlertEntry> {
        val today = TimeUtil.todayKey()
        val from = TimeUtil.shiftDays(today, -29)
        return ReportRepository.loadRange(from, today)
            .flatMap { report -> report.alerts }
            .sortedByDescending { it.at }
    }
}

/** برچسب فارسی انواع هشدار */
fun alertTypeLabel(type: String): String = when (type) {
    AlertType.SCREEN_LIMIT -> "سقف هشدار زمان صفحه"
    AlertType.APP_LIMIT -> "سقف هشدار برنامه"
    AlertType.BLOCKED_SITE -> "سایت نامناسب (هشدار)"
    AlertType.ANON_MODE -> "حالت ناشناس"
    AlertType.SERVICE_OFF -> "سرویس غیرفعال"
    AlertType.SUSPICIOUS -> "فعالیت مشکوک"
    else -> "هشدار"
}

private class AlertAdapter : RecyclerView.Adapter<AlertAdapter.VH>() {

    private val items = mutableListOf<AlertEntry>()

    fun submit(data: List<AlertEntry>) {
        items.clear()
        items.addAll(data)
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val type: TextView = view.findViewById(R.id.txtAlertType)
        val whenText: TextView = view.findViewById(R.id.txtAlertWhen)
        val message: TextView = view.findViewById(R.id.txtAlertMessage)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val view = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_alert, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.type.text = alertTypeLabel(item.type)
        holder.whenText.text =
            "${TimeUtil.formatDateFa(TimeUtil.dayKey(item.at))} — ${TimeUtil.formatTime(item.at)}"
        holder.message.text = item.message
    }
}
