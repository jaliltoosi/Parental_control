package ir.parentalcontrol.monitor

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import java.util.concurrent.Executors

/**
 * سرویس پایش در پس‌زمینه با اعلان پایدار (Foreground Service).
 *
 * طراحی کم‌مصرف:
 *  - بدون WakeLock (باتری را بیدار نگه نمی‌دارد)
 *  - همگام‌سازی هر ۱۵ دقیقه + هنگام شروع و درخواست دستی
 *  - کار سنگین روی Executor جدا از رشته اصلی
 */
class MonitorService : Service() {

    companion object {
        private const val TAG = "MonitorService"
        private const val NOTIF_ID = 1001
        private const val INTERVAL_MS = 15 * 60 * 1000L
        const val ACTION_SYNC = "ir.parentalcontrol.app.ACTION_SYNC"

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pc-monitor").apply { isDaemon = true }
    }

    private val ticker = object : Runnable {
        override fun run() {
            worker.execute { runSync() }
            mainHandler.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ReportRepository.attach(this)
        AlertManager.ensureChannels(this)
        startAsForeground("در حال راه‌اندازی سرویس پایش…")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val settings = SettingsStore(this)
        if (!settings.monitoringEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SYNC) {
            worker.execute { runSync() }
        }
        mainHandler.removeCallbacks(ticker)
        mainHandler.post(ticker)
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(ticker)
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------- همگام‌سازی ----------

    private fun runSync() {
        try {
            val now = System.currentTimeMillis()
            val dateKey = TimeUtil.dayKey(now)
            val settings = SettingsStore(this)

            // ۱) آمار استفاده از برنامه‌ها
            val snapshot = UsageCollector.collect(this, TimeUtil.dayStart(dateKey), now)
            ReportRepository.mutate(dateKey) { r ->
                r.copy(
                    updatedAt = now,
                    screenTimeMs = snapshot.screenTimeMs,
                    apps = snapshot.apps
                )
            }

            // ۲) بررسی هشدارها
            val accOn = isBrowserAccessibilityOn()
            var added = emptyList<ir.parentalcontrol.core.model.AlertEntry>()
            ReportRepository.mutate(dateKey) { r ->
                val computed = AlertManager.compute(settings, r, accOn)
                added = computed
                if (computed.isEmpty()) r
                else r.copy(alerts = r.alerts + computed, updatedAt = now)
            }
            added.forEach { AlertManager.notify(this, it.message) }

            // ۳) به‌روزرسانی اعلان وضعیت
            val report = ReportRepository.get(dateKey)
            val detail = buildString {
                append("امروز ${TimeUtil.formatDuration(report.screenTimeMs)}")
                val social = report.apps
                    .filter { it.pkg in settings.socialPackages }
                    .sumOf { it.usageMs }
                if (social > 0) append(" • اجتماعی ${TimeUtil.formatDuration(social)}")
                if (report.alerts.isNotEmpty()) {
                    append(" • ${PersianDigits.of(report.alerts.size)} هشدار")
                }
            }
            updateNotification(detail)
        } catch (e: Exception) {
            Log.w(TAG, "sync failed", e)
        }
    }

    private fun isBrowserAccessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val component = "${packageName}/${BrowserAccessibilityService::class.java.name}"
        return enabled.split(':').any { it.equals(component, ignoreCase = true) }
    }

    // ---------- اعلان پایدار ----------

    private fun startAsForeground(text: String) {
        val notification = buildNotification(text)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String) =
        NotificationCompat.Builder(this, AlertManager.CHANNEL_MONITOR)
            .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
            .setContentTitle("پایش خانوادگی فعال است")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}
