package ir.parentalcontrol.monitor

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.util.Log
import ir.parentalcontrol.core.store.SettingsStore

/**
 * انتخاب روش اجرای پایش بر اساس تنظیمات:
 *  - حالت عادی: [MonitorService] به‌صورت Foreground Service با اعلان دائمی
 *  - حالت مخفی کامل: [MonitorJobService] با JobScheduler دوره‌ای (۱۵ دقیقه) و بدون هیچ اعلانی
 *  - پایش خاموش: توقف هر دو
 */
object MonitorScheduler {

    private const val TAG = "MonitorScheduler"
    private const val JOB_ID = 0x50434D4F
    private const val INTERVAL_MS = 15 * 60 * 1000L

    /** همگام‌سازی وضعیت اجرای پایش با تنظیمات فعلی (پس از هر تغییر تنظیمات یا بوت) */
    fun sync(context: Context) {
        val app = context.applicationContext
        val settings = SettingsStore(app)
        // روی گوشی والدین هیچ پایشی نباید اجرا شود
        if (settings.isParentRole || !settings.monitoringEnabled) {
            stop(app)
            return
        }
        // در نسخهٔ فرزند و حالت مخفی کامل هیچ سرویس پیش‌زمینه/اعلانی اجرا نمی‌شود؛
        // پایش دوره‌ای (۱۵ دقیقه) بدون اعلان با JobScheduler انجام می‌شود.
        if (settings.isHiddenMode || settings.isChildRole) {
            MonitorService.stop(app)
            scheduleJob(app)
        } else {
            cancelJob(app)
            MonitorService.start(app)
        }
    }

    /** توقف کامل پایش (سرویس و جاب) */
    fun stop(context: Context) {
        val app = context.applicationContext
        cancelJob(app)
        MonitorService.stop(app)
    }

    private fun scheduleJob(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        try {
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, MonitorJobService::class.java))
                .setPeriodic(INTERVAL_MS)
                .setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                .build()
            js.schedule(job)
        } catch (e: Exception) {
            Log.w(TAG, "schedule job failed", e)
        }
    }

    private fun cancelJob(context: Context) {
        try {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
        } catch (e: Exception) {
            Log.w(TAG, "cancel job failed", e)
        }
    }
}
