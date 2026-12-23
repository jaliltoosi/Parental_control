package ir.parentalcontrol.app.util

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

/** بررسی و بازکردن صفحه‌های مجوز اندروید */
object Permissions {

    /** مجوز آمار استفاده (Usage Access) */
    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(AppOpsManager::class.java)
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            false
        }
    }

    fun openUsageSettings(context: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            // تلاش برای باز کردن مستقیم صفحهٔ دسترسی آمار استفادهٔ همین برنامه
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:${context.packageName}")
                    addFlags(flags)
                }
            )
        } catch (e: Exception) {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(flags)
            )
        }
    }

    fun openAccessibilitySettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** صفحهٔ اعلان‌های همین برنامه در تنظیمات اندروید (برای فعال/اصلاح مجوز اعلان) */
    fun openNotificationSettings(context: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(flags)
                }
            )
        } catch (e: Exception) {
            openAppDetailsSettings(context)
        }
    }

    /** صفحهٔ جزئیات/مجوزهای همین برنامه در تنظیمات اندروید (برای اصلاح مجوز میکروفون و…) */
    fun openAppDetailsSettings(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            // صفحه تنظیمات در دسترس نیست
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** مجوز میکروفون (فقط برای ضبط دستی و آشکار صدا) */
    fun hasMicPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** مجوز دوربین (فقط برای عکس/اسکرین‌شات صریح والدین) */
    fun hasCameraPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** آیا برنامه از بهینه‌سازی باتری (Doze) مستثنا شده است؟ */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(android.os.PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (e: Exception) {
            false
        }
    }

    /**
     * باز کردن مستقیم مجوز بهینه‌سازی باتری برای همین برنامه:
     * اگر هنوز معاف نشده باشد، پنجرهٔ سیستمی «اجازهٔ اجرا در پس‌زمینه» برای همین برنامه
     * نمایش داده می‌شود (بدون نیاز به پیدا کردن نام برنامه در فهرست)؛ در غیر این صورت
     * صفحهٔ جزئیات برنامه باز می‌شود تا بتواند مجوز را اصلاح کند.
     */
    fun openBatteryOptimizationSettings(context: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        if (isIgnoringBatteryOptimizations(context)) {
            openAppDetailsSettings(context)
            return
        }
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:${context.packageName}")
                ).addFlags(flags)
            )
            return
        } catch (e: Exception) {
            // پایین‌تر صفحهٔ فهرست یا جزئیات برنامه امتحان می‌شود
        }
        try {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(flags)
            )
        } catch (e: Exception) {
            openAppDetailsSettings(context)
        }
    }
}
