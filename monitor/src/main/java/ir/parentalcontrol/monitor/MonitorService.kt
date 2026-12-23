package ir.parentalcontrol.monitor

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.ShareRequest
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * سرویس پایش در پس‌زمینه با اعلان پایدار (Foreground Service) — حالت عادی.
 *
 * در «حالت مخفی کامل» این سرویس اجرا نمی‌شود و همگام‌سازی دوره‌ای توسط
 * [MonitorJobService] (JobScheduler، بدون اعلان) انجام می‌گیرد؛ انتخاب روش در
 * [MonitorScheduler] انجام می‌شود.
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
    private var requestSocket: DatagramSocket? = null
    private var requestThread: Thread? = null
    @Volatile
    private var lastShareRequestAt = 0L

    private val ticker = object : Runnable {
        override fun run() {
            worker.execute { syncAndUpdate() }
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
        // روی گوشی والدین، حالت مخفی کامل یا خاموش بودن پایش، سرویس پیش‌زمینه نباید ادامه یابد
        if (settings.isParentRole || !settings.monitoringEnabled || settings.isHiddenMode) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SYNC) {
            worker.execute { syncAndUpdate() }
        }
        startShareRequestListener()
        mainHandler.removeCallbacks(ticker)
        mainHandler.post(ticker)
        return START_STICKY
    }

    /**
     * گوش دادن به درخواست والدین برای فعال‌سازی «اشتراک زندهٔ صفحه» (UDP 8091).
     * فقط درخواستِ دارای UID همین گوشی و نام کاربری حساب والدین پذیرفته می‌شود و
     * به‌صورت اعلان قابل لمس نمایش داده می‌شود؛ شروع ضبط صفحه همچنان با تأیید
     * صریح کاربر در پنجرهٔ MediaProjection انجام می‌گیرد.
     */
    private fun startShareRequestListener() {
        if (requestThread != null) return
        try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(ShareRequest.UDP_PORT))
            }
            requestSocket = sock
            requestThread = Thread({
                val buf = ByteArray(ShareRequest.MAX_PACKET)
                while (!sock.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val parsed = ShareRequest.parse(text) ?: continue
                        val settings = SettingsStore(this)
                        if (parsed.first != settings.shareUid) continue
                        if (!settings.hasParentAccount() || parsed.second != settings.parentUsername) continue
                        val now = System.currentTimeMillis()
                        if (now - lastShareRequestAt < 15_000L) continue
                        lastShareRequestAt = now
                        AlertManager.notifyShareRequest(this)
                        // تلاش برای شروع خودکار اشتراک زنده (در اندروید ۱۱+ با سرویس دسترسی‌پذیری
                        // فعال بدون پنجرهٔ MediaProjection) تا والدین به‌محض درخواست متصل شوند.
                        try {
                            val resume = android.content.Intent(ShareRequest.ACTION_RESUME_SHARE)
                                .setPackage(packageName)
                            sendBroadcast(resume)
                        } catch (e: Exception) {
                            // نادیده؛ اعلان برای باز کردن دستی باقی می‌ماند
                        }
                    } catch (e: Exception) {
                        if (sock.isClosed) break
                    }
                }
            }, "pc-share-request").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "share request listener failed", e)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(ticker)
        try {
            requestSocket?.close()
        } catch (e: Exception) {
            // نادیده
        }
        requestSocket = null
        requestThread = null
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------- همگام‌سازی ----------

    private fun syncAndUpdate() {
        try {
            MonitorSync.run(applicationContext)
            // به‌روزرسانی اعلان وضعیت — فقط وضعیت سرویس؛ بدون آمار مصرف و جزئیات فعالیت
            updateNotification(statusText(SettingsStore(this)))
        } catch (e: Exception) {
            Log.w(TAG, "sync failed", e)
        }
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
        // در نسخهٔ فرزند اعلان نمایش داده نمی‌شود (حذف فوری اعلان FGS از نوار اعلان)
        if (SettingsStore(this).isChildRole) {
            try {
                getSystemService(android.app.NotificationManager::class.java)?.cancel(NOTIF_ID)
            } catch (e: Exception) {
                // نادیده
            }
        }
    }

    private fun statusText(settings: SettingsStore): String =
        if (settings.isHiddenMode || settings.isChildRole) "" else "سرویس پایش فعال است"

    private fun updateNotification(text: String) {
        // در نسخهٔ فرزند اعلانی نمایش داده نمی‌شود
        if (SettingsStore(this).isChildRole) return
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): android.app.Notification {
        val settings = SettingsStore(this)
        if (settings.isHiddenMode || settings.isChildRole) {
            // در نسخهٔ فرزند اعلان دائمی فقط عنوان خنثی برنامه را دارد تا عبارت
            // «سرویس پایش فعال است» یا وضعیت اشتراک زنده دیده نشود.
            return NotificationCompat.Builder(this, AlertManager.CHANNEL_MONITOR_HIDDEN)
                .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
                .setContentTitle(AlertManager.displayName(this))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()
        }
        val openIntent = AlertManager.openAppIntent(this)
        val builder = NotificationCompat.Builder(this, AlertManager.CHANNEL_MONITOR)
            .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
            // نام نمایشی دلخواه والد به‌جای نام اصلی (هماهنگ با عنوان برنامه)
            .setContentTitle(AlertManager.displayName(this))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (openIntent != null) {
            // دکمه صریح «باز کردن برنامه» تا وقتی آیکون مخفی است پیدا کردن برنامه آسان باشد
            builder.addAction(0, getString(R.string.notif_open_app), openIntent)
        }
        return builder.build()
    }
}
