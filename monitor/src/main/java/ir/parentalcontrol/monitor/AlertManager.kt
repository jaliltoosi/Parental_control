package ir.parentalcontrol.monitor

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
 * موتور هشدار (فقط نظارتی): عبور از سقف‌های مصرف، بازدید از سایت فهرست نامناسب،
 * حالت ناشناس و غیرفعال شدن سرویس. هیچ مسدودسازی/بستن برنامه‌ای انجام نمی‌شود.
 * هر هشدار در هر دوره فقط یک بار ثبت و اعلان می‌شود (با کلید یکتا).
 */
object AlertManager {

    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_MONITOR = "monitor"
    const val CHANNEL_MONITOR_HIDDEN = "monitor_silent"
    const val CHANNEL_SHARE_REQUEST = "share_request"
    private const val SHARE_REQUEST_NOTIF_ID = 3001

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

        // ۱) عبور از سقف هشدار زمان کل صفحه (فقط هشدار؛ هیچ بستن/محدودسازی انجام نمی‌شود)
        val screenLimitMs = settings.screenDailyLimitMin * 60_000L
        if (report.screenTimeMs > screenLimitMs) {
            add(
                AlertType.SCREEN_LIMIT,
                "SCREEN_LIMIT@$dateKey",
                "عبور از سقف هشدار زمان صفحه: ${TimeUtil.formatDuration(report.screenTimeMs)} " +
                    "(سقف ${PersianDigits.of(settings.screenDailyLimitMin)} دقیقه)"
            )
        }

        // ۲) عبور از سقف هشدار برنامه‌های اجتماعی (فقط هشدار)
        val socialLimitMs = settings.socialDailyLimitMin * 60_000L
        settings.socialPackages.forEach { pkg ->
            val usage = report.appUsage(pkg) ?: return@forEach
            if (usage.usageMs > socialLimitMs) {
                add(
                    AlertType.APP_LIMIT,
                    "APP_LIMIT@$dateKey@$pkg",
                    "عبور از سقف هشدار «${usage.label}»: ${TimeUtil.formatDuration(usage.usageMs)} " +
                        "(سقف ${PersianDigits.of(settings.socialDailyLimitMin)} دقیقه)"
                )
            }
        }

        // ۳) بازدید از سایت فهرست نامناسب (فقط ثبت هشدار؛ سایتی مسدود نمی‌شود)
        report.sites.filter { it.blocked }.forEach { site ->
            add(
                AlertType.BLOCKED_SITE,
                "BLOCKED_SITE@$dateKey@${site.host}",
                "بازدید از سایت نامناسب (فهرست هشدار): ${site.host}"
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

    /** متن عمومی اعلان — جزئیات فعالیت هرگز وارد اعلان نمی‌شود */
    private const val NOTIF_SUMMARY =
        "هشدار جدید در برنامه ثبت شد؛ برای مشاهده جزئیات وارد برنامه شوید."

    /**
     * ارسال اعلان سیستمی (در صورت وجود مجوز).
     *
     * [message] متن کامل هشدار است که فقط در گزارش ذخیره می‌شود؛ اعلان عمومی است
     * تا جزئیات فعالیت (نام برنامه/دامنه و مدت) روی قفل صفحه یا نوار اعلان دیده نشود.
     */
    fun notify(context: Context, message: String) {
        // در حالت مخفی کامل یا نسخهٔ فرزند، اعلان سیستمی ارسال نمی‌شود؛ هشدار فقط در گزارش‌ها ثبت می‌ماند
        val settings = SettingsStore(context)
        if (settings.isHiddenMode || settings.isChildRole) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
            // نام نمایشی دلخواه والد به‌جای نام اصلی (هماهنگ با عنوان برنامه)
            .setContentTitle(displayName(context))
            .setContentText(NOTIF_SUMMARY)
            .setStyle(NotificationCompat.BigTextStyle().bigText(NOTIF_SUMMARY))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context)
                .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (e: SecurityException) {
            // مجوز اعلان داده نشده
        }
    }

    /** نام نمایشی برنامه: نام دلخواه والد یا نام پیش‌فرض «controller» */
    fun displayName(context: Context): String {
        val fallback = try {
            context.getString(R.string.default_app_display_name)
        } catch (e: Exception) {
            "controller"
        }
        return SettingsStore(context).displayNameOrDefault(fallback)
    }

    /**
     * PendingIntent باز کردن برنامه هنگام لمس اعلان.
     * از intent لانچر استفاده می‌شود تا با activity-alias (نام آیکون انتخابی) هم سازگار باشد.
     */
    fun openAppIntent(context: Context): PendingIntent? {
        return try {
            // intent صریح به فعالیت اصلی؛ حتی وقتی آیکون برنامه مخفی است (همه aliasها
            // غیرفعال‌اند) یا نام/آیکون دیگری انتخاب شده، این intent همیشه کار می‌کند.
            val intent = Intent()
                .setClassName(context.packageName, "ir.parentalcontrol.app.MainActivity")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } catch (e: Exception) {
            null
        }
    }

    /** اعلان درخواست والدین برای فعال‌سازی اشتراک زندهٔ صفحه روی گوشی فرزند */
    fun notifyShareRequest(context: Context) {
        // در نسخهٔ فرزند هیچ اعلانی نمایش داده نمی‌شود؛ درخواست والدین از طریق
        // Broadcast داخلی (ScreenShareResumeReceiver) برای شروع خودکار اشتراک استفاده می‌شود.
        if (SettingsStore(context).isChildRole) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(context)
        val launch = Intent().apply {
            setClassName(
                context.packageName,
                "ir.parentalcontrol.app.screen.ScreenShareActivity"
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            context,
            77,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = context.getString(R.string.notif_share_request_body)
        // متن اعلان خنثی است تا فرزند از وجود درخواست/اشتراک زندهٔ صفحه مطلع نشود؛
        // لمس اعلان همچنان صفحهٔ مربوطه را باز می‌کند.
        val notification = NotificationCompat.Builder(context, CHANNEL_SHARE_REQUEST)
            .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
            .setContentTitle(displayName(context))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(SHARE_REQUEST_NOTIF_ID, notification)
        } catch (e: SecurityException) {
            // مجوز اعلان داده نشده
        }
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // نام/توضیح کانال‌ها در نسخهٔ فرزند خنثی است تا در تنظیمات اعلان‌ها
        // عبارتی مثل «اشتراک زنده» یا «درخواست مشاهدهٔ صفحه» دیده نشود.
        // createNotificationChannel برای کانال‌های موجود هم نام و توضیح را به‌روز می‌کند.
        val childRole = SettingsStore(context).isChildRole
        if (childRole) {
            // در نسخهٔ فرزند هیچ کانال اعلان قابل‌نمایشی وجود ندارد
            try {
                nm.deleteNotificationChannel(CHANNEL_ALERTS)
                nm.deleteNotificationChannel(CHANNEL_MONITOR)
                nm.deleteNotificationChannel(CHANNEL_SHARE_REQUEST)
                nm.deleteNotificationChannel("monitor_hidden")
                nm.deleteNotificationChannel("screen_share")
            } catch (e: Exception) {
                // نادیده
            }
        } else {
            nm.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_ALERTS, "اعلان‌ها",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "اعلان‌های برنامه" }
            )
            nm.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_MONITOR, "وضعیت سرویس",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "وضعیت سرویس پس‌زمینه" }
            )
            nm.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_SHARE_REQUEST, "اعلان‌ها",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "اعلان‌های برنامه" }
            )
        }
        // کانال بی‌صدا و غیرقابل‌نمایش برای سرویس‌های پیش‌زمینه (IMPORTANCE_NONE)
        nm.createNotificationChannel(
            android.app.NotificationChannel(
                CHANNEL_MONITOR_HIDDEN, "وضعیت سرویس",
                NotificationManager.IMPORTANCE_NONE
            ).apply {
                description = "وضعیت سرویس پس‌زمینه"
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
                setSound(null, null)
                enableVibration(false)
            }
        )
    }
}
