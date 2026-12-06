package ir.parentalcontrol.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.monitor.AlertManager

/**
 * نقطه شروع برنامه — راه‌اندازی مخزن گزارش‌ها و کانال‌های اعلان.
 *
 * قفل والدین: به‌محض اینکه همه فعالیت‌های برنامه متوقف شوند (رفتن به پس‌زمینه،
 * قفل صفحه یا خروج از برنامه) «ParentalGate» قفل می‌شود و هنگام بازگشت،
 * ورود والدین (رمز یا بیومتریک) دوباره الزامی است.
 */
class App : Application(), Application.ActivityLifecycleCallbacks {

    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        ReportRepository.attach(this)
        AlertManager.ensureChannels(this)
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivities++
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        // هیچ فعالیتی از برنامه در جلو نیست → قفل والدین
        if (startedActivities == 0) ParentalGate.lock()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
