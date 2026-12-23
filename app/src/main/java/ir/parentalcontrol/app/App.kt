package ir.parentalcontrol.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.util.LauncherName
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.AlertManager

/**
 * نقطه شروع برنامه — راه‌اندازی مخزن گزارش‌ها و کانال‌های اعلان.
 *
 * قفل والدین: به‌محض اینکه برنامه به پس‌زمینه برود (رفتن به خانه، قفل صفحه،
 * خروج از برنامه) «ParentalGate» قفل می‌شود و با هر بار باز شدن برنامه،
 * ورود والدین (رمز یا بیومتریک) دوباره الزامی است.
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        ReportRepository.attach(this)
        PhotoStore.attach(this)
        // رمز پیش‌فرض 123 (یک‌بار) و الزام به تغییر آن در اولین ورود
        SettingsStore(this).ensureDefaultPin()
        // پیش‌فرض اسکرین‌شات خودکار هر ۵ دقیقه (یک‌بار برای نصب‌های قبلی هم اعمال می‌شود)
        SettingsStore(this).ensureDefaultAutoShot()
        AlertManager.ensureChannels(this)
        // همگام‌سازی وضعیت آیکون لانچر با تنظیم ذخیره‌شده (از جمله مهاجرت از نسخه قدیمی و حالت مخفی)
        LauncherName.apply(this, SettingsStore(this).launcherNameIndex)
        // ProcessLifecycleOwner تغییر چرخش صفحه را پس‌زمینه حساب نمی‌کند
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                ParentalGate.lock()
            }
        })
    }
}
