package ir.parentalcontrol.app.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import ir.parentalcontrol.app.MainActivity
import ir.parentalcontrol.app.R

/**
 * نام/نمایش آیکون برنامه در صفحه اصلی.
 *
 * محدودیت سیستم‌عامل: برچسب آیکون توسط لانچر از داخل فایل نصب خوانده می‌شود و
 * اندروید هیچ API عمومی برای تغییر دلخواه آن در زمان اجرا ندارد. راه حل استاندارد
 * «activity-alias» است: چند کامپوننت با نام از پیش‌تعریف‌شده در مانیفست که یکی‌یکی
 * فعال/غیرفعال می‌شوند.
 *
 * حالت «مخفی» یعنی غیرفعال شدن همهٔ aliasها؛ در نتیجه هیچ آیکونی در صفحه اصلی و
 * فهرست برنامه‌ها دیده نمی‌شود. خودِ [MainActivity] همیشه فعال می‌ماند تا اعلان‌ها و
 * کد مخفی شماره‌گیر ([SecretEntry]) بتوانند برنامه را باز کنند.
 */
object LauncherName {

    /** اندیس حالت مخفی: بدون آیکون در صفحه اصلی و فهرست برنامه‌ها */
    const val HIDDEN_INDEX = 5

    /**
     * فهرست نام‌های قابل انتخاب — ترتیب باید با activity-aliasهای مانیفست
     * (AliasDefault تا AliasCalendar) یکی باشد. حالت مخفی (اندیس [HIDDEN_INDEX])
     * در این فهرست نیست و با کلید جداگانه «اجرای مخفی برنامه» در تنظیمات فعال می‌شود.
     */
    private val labelRes = listOf(
        R.string.launcher_default,
        R.string.launcher_weather,
        R.string.launcher_calc,
        R.string.launcher_notes,
        R.string.launcher_calendar
    )

    /** نام aliasهای لانچر برای اندیس‌های ۰ تا ۴ */
    private val aliasNames = listOf(
        "ir.parentalcontrol.app.AliasDefault",
        "ir.parentalcontrol.app.AliasWeather",
        "ir.parentalcontrol.app.AliasCalc",
        "ir.parentalcontrol.app.AliasNotes",
        "ir.parentalcontrol.app.AliasCalendar"
    )

    /** برچسب‌های نمایشی برای دیالوگ انتخاب */
    fun labels(context: Context): List<String> = labelRes.map { context.getString(it) }

    /** اعمال نام/نمایش آیکون از روی شاخص (۰ = نام پیش‌فرض، ۵ = مخفی) */
    fun apply(context: Context, index: Int) {
        val pm = context.packageManager
        val chosen = index.coerceIn(0, HIDDEN_INDEX)
        // خودِ فعالیت اصلی همیشه فعال است تا باز شدن با intent صریح (اعلان/کد مخفی) کار کند
        setEnabled(pm, ComponentName(context, MainActivity::class.java.name), true)
        val aliases = aliasNames.map { ComponentName(context, it) }

        // ابتدا alias انتخابی فعال می‌شود تا در حالت غیرمخفی در هیچ لحظه‌ای آیکونی وجود نداشته باشد
        val selected = if (chosen == HIDDEN_INDEX) null else aliases[chosen]
        if (selected != null) setEnabled(pm, selected, true)

        // سپس بقیه (و در حالت مخفی همه) غیرفعال می‌شوند
        aliases.forEachIndexed { i, cn ->
            if (cn != selected) setEnabled(pm, cn, false)
        }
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
