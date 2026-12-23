package ir.parentalcontrol.monitor

import android.content.Context
import android.provider.Settings
import ir.parentalcontrol.core.model.AlertEntry
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.TimeUtil

/**
 * منطق مشترک همگام‌سازی پایش (آمار استفاده + محاسبه هشدارها).
 * هم توسط [MonitorService] (حالت عادی، سرویس پیش‌زمینه) و هم توسط
 * [MonitorJobService] (حالت مخفی کامل، بدون سرویس پیش‌زمینه و بدون اعلان) استفاده می‌شود.
 */
object MonitorSync {

    fun run(context: Context) {
        val app = context.applicationContext
        val settings = SettingsStore(app)
        // لایهٔ دفاعی: روی گوشی والدین هیچ همگام‌سازی/ثبتی انجام نمی‌شود
        if (settings.isParentRole) return
        val now = System.currentTimeMillis()
        val dateKey = TimeUtil.dayKey(now)

        // ۱) آمار استفاده از برنامه‌ها
        val snapshot = UsageCollector.collect(app, TimeUtil.dayStart(dateKey), now)
        ReportRepository.mutate(dateKey) { r ->
            r.copy(
                updatedAt = now,
                screenTimeMs = snapshot.screenTimeMs,
                apps = snapshot.apps
            )
        }

        // ۲) بررسی هشدارها
        val accOn = isBrowserAccessibilityOn(app)
        var added = emptyList<AlertEntry>()
        ReportRepository.mutate(dateKey) { r ->
            val computed = AlertManager.compute(settings, r, accOn)
            added = computed
            if (computed.isEmpty()) r
            else r.copy(alerts = r.alerts + computed, updatedAt = now)
        }
        added.forEach { AlertManager.notify(app, it.message) }
    }

    private fun isBrowserAccessibilityOn(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val component = "${context.packageName}/${BrowserAccessibilityService::class.java.name}"
        return enabled.split(':').any { it.equals(component, ignoreCase = true) }
    }
}
