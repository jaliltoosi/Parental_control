package ir.parentalcontrol.app.util

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import ir.parentalcontrol.app.R
import ir.parentalcontrol.core.store.SettingsStore

/**
 * نام نمایشی برنامه: نام دلخواه والد (تنظیمات ← نام نمایشی برنامه) یا نام پیش‌فرض
 * «برنامه کنترل والدین» — نام اصلی برنامه («controller») به کاربر نشان داده نمی‌شود.
 */
fun Context.displayAppName(): String =
    SettingsStore(this).displayNameOrDefault(getString(R.string.app_display_name))

/**
 * اعمال نام نمایشی روی برچسب فعالیت در نمای «برنامه‌های اخیر» (Recents).
 * عنوان داخل هر صفحه (مثل «راهنما» یا «ضبط صدا») دست‌نخورده می‌ماند.
 */
fun Activity.applyDisplayNameToRecents() {
    val name = displayAppName()
    try {
        setTaskDescription(ActivityManager.TaskDescription(name))
    } catch (e: Exception) {
        // در برخی رام‌ها ممکن است در دسترس نباشد
    }
}
