package ir.parentalcontrol.app.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import ir.parentalcontrol.app.MainActivity
import ir.parentalcontrol.app.R

/**
 * نام‌های آماده برای آیکون برنامه در صفحه اصلی.
 *
 * محدودیت سیستم‌عامل: برچسب آیکون توسط لانچر از داخل فایل نصب خوانده می‌شود و
 * اندروید هیچ API عمومی برای تغییر دلخواه آن در زمان اجرا ندارد. راه حل استاندارد
 * «activity-alias» است: چند کامپوننت با نام از پیش‌تعریف‌شده در مانیفست که یکی‌یکی
 * فعال/غیرفعال می‌شوند.
 *
 * قانون مهم: همیشه دقیقاً «یک» کامپوننت لانچر فعال نگه داشته می‌شود تا آیکون
 * برنامه هرگز از صفحه اصلی حذف نشود.
 */
object LauncherName {

    /**
     * فهرست نام‌ها — ترتیب باید با activity-aliasهای مانیفست یکی باشد.
     * اندیس ۰ = نام پیش‌فرض (خودِ فعالیت اصلی).
     */
    private val labelRes = listOf(
        R.string.launcher_default,
        R.string.launcher_weather,
        R.string.launcher_calc,
        R.string.launcher_notes,
        R.string.launcher_calendar
    )

    /** نام کامپوننت‌های alias برای اندیس‌های ۱ تا n (اندیس ۰ یعنی فعالیت اصلی) */
    private val aliasNames = listOf(
        "ir.parentalcontrol.app.AliasWeather",
        "ir.parentalcontrol.app.AliasCalc",
        "ir.parentalcontrol.app.AliasNotes",
        "ir.parentalcontrol.app.AliasCalendar"
    )

    /** برچسب‌های نمایشی برای دیالوگ انتخاب */
    fun labels(context: Context): List<String> = labelRes.map { context.getString(it) }

    /** اعمال نام آیکون از روی شاخص (۰ = نام پیش‌فرض) */
    fun apply(context: Context, index: Int) {
        val pm = context.packageManager
        val chosen = index.coerceIn(0, aliasNames.size)
        val main = ComponentName(context, MainActivity::class.java.name)
        val aliases = aliasNames.map { ComponentName(context, it) }

        // ابتدا کامپوننت انتخابی فعال می‌شود تا در هیچ لحظه‌ای آیکونی وجود نداشته باشد
        if (chosen == 0) setEnabled(pm, main, true)
        else setEnabled(pm, aliases[chosen - 1], true)

        // سپس بقیه غیرفعال می‌شوند
        if (chosen != 0) setEnabled(pm, main, false)
        aliases.forEachIndexed { i, cn -> if (i != chosen - 1) setEnabled(pm, cn, false) }
    }

    private fun setEnabled(pm: PackageManager, cn: ComponentName, enabled: Boolean) {
        val wanted = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        try {
            if (pm.getComponentEnabledSetting(cn) != wanted) {
                pm.setComponentEnabledSetting(cn, wanted, PackageManager.DONT_KILL_APP)
            }
        } catch (e: Exception) {
            // هرگز نباید مانع ذخیره تنظیمات شود
        }
    }
}
