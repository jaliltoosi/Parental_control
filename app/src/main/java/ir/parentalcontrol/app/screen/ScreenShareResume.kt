package ir.parentalcontrol.app.screen

import android.content.Context
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.AccessibilityScreenCapture

/**
 * ادامهٔ خودکار «اشتراک زندهٔ صفحه» روی گوشی فرزند:
 *  - پس از به‌روزرسانی برنامه (اکشن سیستمی MY_PACKAGE_REPLACED) اگر قبلاً روشن بوده؛
 *  - هنگام باز شدن برنامهٔ فرزند اگر قبلاً روشن بوده؛
 *  - هنگام دریافت «درخواست فعال‌سازی مشاهدهٔ صفحه» از گوشی والدین در شبکهٔ محلی
 *    (فقط وقتی سرویس دسترسی‌پذیری فعال است تا پنجرهٔ MediaProjection لازم نباشد).
 */
object ScreenShareResume {

    fun resumeIfNeeded(context: Context, force: Boolean = false) {
        try {
            val settings = SettingsStore(context)
            if (!settings.isChildRole) return
            if (ScreenShareService.running) return
            if (!force && !settings.screenShareActive) return
            if (!settings.hasParentAccount()) return
            if (!AccessibilityScreenCapture.isAvailable()) return
            if (ScreenShareService.localIpv4() == null) return
            ScreenShareService.startAccessibility(context)
        } catch (e: Exception) {
            // در اندروید ۱۲+ ممکن است شروع سرویس از پس‌زمینه مجاز نباشد؛ کاربر می‌تواند
            // اشتراک را دستی از صفحهٔ تنظیمات روشن کند.
        }
    }
}
