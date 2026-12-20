package ir.parentalcontrol.monitor

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log
import java.util.concurrent.Executors

/**
 * اجرای دوره‌ای همگام‌سازی پایش در «حالت مخفی کامل» با JobScheduler.
 * برخلاف [MonitorService] سرویس پیش‌زمینه نیست و هیچ اعلانی نمایش نمی‌دهد.
 */
class MonitorJobService : JobService() {

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pc-job").apply { isDaemon = true }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        worker.execute {
            try {
                MonitorSync.run(app)
            } catch (e: Exception) {
                Log.w(TAG, "job sync failed", e)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        // اگر سیستم کار را قطع کرد، برای اجرای بعدی دوباره زمان‌بندی شود
        return true
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MonitorJobService"
    }
}
