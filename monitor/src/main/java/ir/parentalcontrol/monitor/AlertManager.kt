package ir.parentalcontrol.monitor

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.parentalcontrol.core.model.AlertEntry
import ir.parentalcontrol.core.model.AlertType
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil

/**
 * موتور هشدار: عبور از محدودیت‌ها، سایت مسدود، حالت ناشناس و غیرفعال شدن سرویس.
 * هر هشدار در هر دوره فقط یک بار ثبت و اعلان می‌شود (با کلید یکتا).
 */
object AlertManager {

    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_MONITOR = "monitor"

    /** محاسبه هشدارهای جدید بر اساس وضعیت فعلی (بدون تکرار) */
    fun compute(settings: SettingsStore, report: DailyReport, accessibilityOn: Boolean): List<AlertEntry> {
        val out = ArrayList<AlertEntry>()
        val now = System.currentTimeMillis()
        val dateKey = report.date
        fun add(type: String, key: String, message: String) {
            if (!report.hasAlert(key)) {
                out.add(AlertEntry(at = now, type = type, message = message, key = key))
            }
        }

        // ۱) عبور از محدودیت زمان کل صفحه
        val screenLimitMs = settings.screenDailyLimitMin * 60_000L
        if (report.screenTimeMs > screenLimitMs) {
            add(
                AlertType.SCREEN_LIMIT,
                "SCREEN_LIMIT@$dateKey",
                "عبور از محدودیت زمان صفحه: ${TimeUtil.formatDuration(report.screenTimeMs)} " +
                    "(سقف ${PersianDigits.of(settings.screenDailyLimitMin)} دقیقه)"
            )
        }

        // ۲) عبور از محدودیت برنامه‌های اجتماعی
        val socialLimitMs = settings.socialDailyLimitMin * 60_000L
        settings.socialPackages.forEach { pkg ->
            val usage = report.appUsage(pkg) ?: return@forEach
            if (usage.usageMs > socialLimitMs) {
                add(
                    AlertType.APP_LIMIT,
                    "APP_LIMIT@$dateKey@$pkg",
                    "عبور از محدودیت «${usage.label}»: ${TimeUtil.formatDuration(usage.usageMs)} " +
                        "(سقف ${PersianDigits.of(settings.socialDailyLimitMin)} دقیقه)"
                )
            }
        }

        // ۳) تلاش برای ورود به سایت نامناسب
        report.sites.filter { it.blocked }.forEach { site ->
            add(
                AlertType.BLOCKED_SITE,
                "BLOCKED_SITE@$dateKey@${site.host}",
                "تلاش برای ورود به سایت مسدود: ${site.host}"
            )
        }

        // ۴) محدودیت ثبت تاریخچه در حالت ناشناس
        if (report.anonSessions > 0) {
            add(
                AlertType.ANON_MODE,
                "ANON_MODE@$dateKey",
                "استفاده از حالت ناشناس شناسایی شد؛ مرورگر در این حالت تاریخچه را ثبت نمی‌کند. " +
                    "برای راهکار قانونی به «راهنمای حریم خصوصی» مراجعه کنید."
            )
        }

        // ۵) غیرفعال شدن سرویس دسترسی‌پذیری مرورگر
        if (!accessibilityOn) {
            add(
                AlertType.SERVICE_OFF,
                "SERVICE_OFF@$dateKey",
                "سرویس پایش مرورگر غیرفعال شده است؛ ثبت بازدیدها موقتاً متوقف است."
            )
        }

        return out
    }

    /** ثبت فوری یک هشدار (با جلوگیری از تکرار) + اعلان */
    fun raise(context: Context, type: String, key: String, message: String): Boolean {
        var added = false
        ReportRepository.mutate(TimeUtil.todayKey()) { r ->
            if (r.hasAlert(key)) {
                r
            } else {
                added = true
                r.copy(
                    alerts = r.alerts + AlertEntry(System.currentTimeMillis(), type, message, key),
                    updatedAt = System.currentTimeMillis()
                )
            }
        }
        if (added) notify(context, message)
        return added
    }

    /** ارسال اعلان سیستمی (در صورت وجود مجوز) */
    fun notify(context: Context, message: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
            .setContentTitle("هشدار پایش خانوادگی")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context)
                .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (e: SecurityException) {
            // مجوز اعلان داده نشده
        }
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ALERTS) == null) {
            nm.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_ALERTS, "هشدارها",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "هشدار عبور از محدودیت و فعالیت مشکوک" }
            )
        }
        if (nm.getNotificationChannel(CHANNEL_MONITOR) == null) {
            nm.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_MONITOR, "سرویس پایش",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "نمایش وضعیت سرویس پایش در پس‌زمینه" }
            )
        }
    }
}
