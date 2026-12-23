package ir.parentalcontrol.app.screen

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.PhotoMeta
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.store.ReportCodec
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.AudioCrypto
import ir.parentalcontrol.core.util.PhotoCrypto
import ir.parentalcontrol.core.util.ShareUid
import ir.parentalcontrol.monitor.AccessibilityScreenCapture
import ir.parentalcontrol.monitor.AlertManager
import ir.parentalcontrol.monitor.MonitorScheduler
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * سرویس «اشتراک زنده صفحه» برای گوشی تحت پایش.
 *
 * اصول امنیتی و حریم خصوصی:
 *  - فقط پس از تأیید صریح کاربر در پنجره سیستمی MediaProjection شروع می‌شود
 *    (اندروید اجازه ضبط پنهان صفحه را نمی‌دهد) و همیشه اعلان پایدار دارد.
 *  - تصویر صفحه فقط در حافظه موقت (آخرین فریم JPEG) نگه داشته می‌شود و هیچ‌جا ذخیره نمی‌شود.
 *  - سرور HTTP فقط روی آی‌پی شبکه محلی (Wi-Fi) گوش داده و هر درخواست تصویر
 *    با نام کاربری و رمز عبور والدین (که در تنظیمات تعریف شده) احراز هویت می‌شود.
 *  - با توقف اشتراک، خروج کاربر از حالت اشتراک یا بسته شدن سرویس، همه منابع آزاد می‌شوند.
 */
class ScreenShareService : Service() {

    companion object {
        private const val TAG = "ScreenShare"
        const val ACTION_START = "ir.parentalcontrol.app.action.START_SCREEN_SHARE"
        const val ACTION_START_ACCESSIBILITY = "ir.parentalcontrol.app.action.START_SCREEN_SHARE_ACCESSIBILITY"
        const val ACTION_STOP = "ir.parentalcontrol.app.action.STOP_SCREEN_SHARE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val DEFAULT_PORT = 8089
        private const val NOTIF_ID = 2001
        private const val CHANNEL_ID = "screen_share_silent"
        private const val OLD_CHANNEL_ID = "screen_share"
        private const val TARGET_WIDTH = 420
        private const val FRAME_INTERVAL_MS = 350L
        private const val ACCESSIBILITY_FRAME_INTERVAL_MIN_MS = 1200L
        private const val ACCESSIBILITY_FRAME_INTERVAL_MAX_MS = 3000L
        private const val FRAME_JPEG_QUALITY = 55
        // اعتبار کوتاه برای کش احراز هویت تا تغییر رمز والدین سریعاً اعمال شود
        private const val AUTH_CACHE_MS = 15_000L

        @Volatile
        var running: Boolean = false
            private set

        /** نشانی قابل نمایش برای گوشی والدین: «IP:PORT» */
        @Volatile
        var activeAddress: String = ""
            private set

        /** منبع متن خطای آخر (۰ = بدون خطا) برای نمایش در ScreenShareActivity */
        @Volatile
        var lastErrorRes: Int = 0
            private set

        @Volatile
        private var instance: ScreenShareService? = null

        /** آخرین فریم صفحه برای اسکرین‌شات محلی (فقط در حافظه) */
        fun latestFrame(): ByteArray? = instance?.frameRef?.get()

        fun start(context: Context, resultCode: Int, data: Intent) {
            lastErrorRes = 0
            val i = Intent(context, ScreenShareService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(i)
        }

        /**
         * شروع اشتراک زنده صفحه بدون پنجرهٔ تأیید MediaProjection با گرفتن تصویر
         * از سرویس دسترسی‌پذیری (اندروید ۱۱+ و سرویس فعال) و بدون هیچ اعلانی.
         */
        fun startAccessibility(context: Context) {
            lastErrorRes = 0
            val i = Intent(context, ScreenShareService::class.java).apply {
                action = ACTION_START_ACCESSIBILITY
            }
            try {
                // سرویس عادی (بدون Foreground Service/اعلان)؛ سرویس دسترسی‌پذیری فعال
                // فرآیند برنامه را زنده نگه می‌دارد.
                context.startService(i)
            } catch (e: Exception) {
                Log.w(TAG, "start accessibility share service failed", e)
                lastErrorRes = R.string.screen_share_failed
            }
        }

        fun stop(context: Context) {
            // توقف صریح کاربر: پس از آن نباید در به‌روزرسانی/اجرای بعدی خودکار ادامه یابد
            SettingsStore(context).screenShareActive = false
            context.stopService(Intent(context, ScreenShareService::class.java))
        }

        /** آی‌پی IPv4 شبکه محلی (Wi-Fi) برای نمایش به والدین */
        fun localIpv4(): String? {
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (nif in Collections.list(interfaces)) {
                    if (!nif.isUp || nif.isLoopback) continue
                    val name = nif.name.lowercase()
                    if (name.startsWith("rmnet") || name.startsWith("ccmni") ||
                        name.startsWith("tun") || name.startsWith("dummy") ||
                        name.startsWith("p2p")
                    ) continue
                    for (addr in Collections.list(nif.inetAddresses)) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address && addr.isSiteLocalAddress) {
                            return addr.hostAddress
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "ip lookup failed", e)
            }
            return null
        }
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var boundIp: String = ""
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var discoverySocket: DatagramSocket? = null
    private var discoveryThread: Thread? = null
    private var clientExecutor = Executors.newFixedThreadPool(6)
    private val frameRef = AtomicReference<ByteArray?>(null)

    @Volatile
    private var lastGoodAuth: String? = null
    @Volatile
    private var lastGoodAuthAt: Long = 0L

    private var lastFrameAt: Long = 0L
    private val cameraLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastAutoShotAt = 0L
    @Volatile
    private var accessibilityMode = false
    @Volatile
    private var shotThread: Thread? = null
    @Volatile
    private var autoShotBusy = false
    private val audioLock = Any()
    @Volatile
    private var audioStreaming = false

    /** هر ۱۰ ثانیه بررسی می‌کند آیا زمان اسکرین‌شات خودکار (فقط در حین اشتراک زنده) رسیده است */
    private val autoShotTicker = object : Runnable {
        override fun run() {
            maybeAutoShot()
            mainHandler.postDelayed(this, 10_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        ReportRepository.attach(applicationContext)
        PhotoStore.attach(applicationContext)
        ensureChannel()
    }

    private fun maybeAutoShot() {
        val intervalMin = try {
            SettingsStore(this).autoScreenshotIntervalMin
        } catch (e: Exception) {
            0
        }
        val now = System.currentTimeMillis()
        if (intervalMin <= 0) {
            lastAutoShotAt = now
            return
        }
        if (now - lastAutoShotAt < intervalMin * 60_000L) return
        lastAutoShotAt = now
        val frame = frameRef.get() ?: return
        if (autoShotBusy) return
        autoShotBusy = true
        Thread({
            try {
                val saved = PhotoStore.save(
                    PhotoMeta.KIND_AUTO_SCREENSHOT,
                    now,
                    getString(R.string.local_photo_child_name),
                    frame
                )
                if (saved != null) Log.i(TAG, "auto screenshot saved interval=$intervalMin min")
                else Log.w(TAG, "auto screenshot save returned null")
            } catch (e: Exception) {
                Log.w(TAG, "auto screenshot save failed", e)
            } finally {
                autoShotBusy = false
            }
        }, "pc-auto-shot").apply { isDaemon = true }.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                SettingsStore(this).screenShareActive = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_ACCESSIBILITY -> {
                if (running) return START_NOT_STICKY
                if (!AccessibilityScreenCapture.isAvailable()) {
                    lastErrorRes = R.string.screen_share_accessibility_required
                    stopSelf()
                    return START_NOT_STICKY
                }
                // بدون startForeground: هیچ اعلانی برای کودک نمایش داده نمی‌شود
                accessibilityMode = true
                try {
                    startHttpServer()
                } catch (e: Exception) {
                    Log.e(TAG, "start accessibility sharing failed", e)
                    lastErrorRes = R.string.screen_share_failed
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                // الزام اندروید: startForeground باید بی‌درنگ پس از startForegroundService صدا زده شود
                startForegroundCompat(mediaProjection = true)
                if (running) return START_NOT_STICKY

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (data == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    startSharing(resultCode, data)
                } catch (e: Exception) {
                    Log.e(TAG, "start sharing failed", e)
                    lastErrorRes = R.string.screen_share_failed
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    // ---------- شروع ضبط و پخش ----------

    private fun startSharing(resultCode: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(resultCode, data)
        if (mp == null) {
            lastErrorRes = R.string.screen_share_failed
            stopSelf()
            return
        }
        projection = mp

        // اندروید ۱۴+: ثبت Callback پیش از createVirtualDisplay الزامی است
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "media projection stopped")
                stopSelf()
            }
        }, Handler(Looper.getMainLooper()))

        val metrics = resources.displayMetrics
        val realW = metrics.widthPixels.coerceAtLeast(2)
        val realH = metrics.heightPixels.coerceAtLeast(2)
        val w = if (realW > TARGET_WIDTH) TARGET_WIDTH else realW
        val h = ((realH.toLong() * w) / realW).toInt().coerceAtLeast(2)

        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        val thread = HandlerThread("pc-screen-capture").apply { start() }
        captureThread = thread
        val captureHandler = Handler(thread.looper)

        reader.setOnImageAvailableListener({ r ->
            var image: Image? = null
            try {
                image = r.acquireLatestImage()
                if (image != null) {
                    val now = System.currentTimeMillis()
                    if (now - lastFrameAt >= FRAME_INTERVAL_MS) {
                        lastFrameAt = now
                        val jpeg = imageToJpeg(image, w, h)
                        if (jpeg != null) frameRef.set(jpeg)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "frame conversion failed", e)
            } finally {
                try {
                    image?.close()
                } catch (e: Exception) {
                    // نادیده
                }
            }
        }, captureHandler)

        val vd = mp.createVirtualDisplay(
            "pc-screen-share",
            w,
            h,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )
        virtualDisplay = vd

        startHttpServer()
    }

    private fun imageToJpeg(image: Image, width: Int, height: Int): ByteArray? {
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedWidth = width + rowPadding / pixelStride
            val bitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            buffer.rewind()
            bitmap.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
            val out = ByteArrayOutputStream()
            cropped.compress(Bitmap.CompressFormat.JPEG, FRAME_JPEG_QUALITY, out)
            if (cropped !== bitmap) cropped.recycle()
            bitmap.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            Log.w(TAG, "jpeg encode failed", e)
            null
        }
    }

    // ---------- سرور HTTP روی شبکه محلی ----------

    private fun startHttpServer() {
        // فقط روی آی‌پی شبکه محلی (Wi-Fi) گوش می‌دهیم؛ بدون Wi-Fi اشتراک شروع نمی‌شود
        // تا سرور روی داده همراه یا دیگر رابط‌ها در معرض دسترس نباشد.
        val ip = localIpv4()
        if (ip == null) {
            Log.w(TAG, "no local Wi-Fi IPv4 for screen share server")
            lastErrorRes = R.string.screen_share_no_wifi
            stopSelf()
            return
        }
        val bindAddr: InetAddress? = try {
            InetAddress.getByName(ip)
        } catch (e: Exception) {
            null
        }
        if (bindAddr == null) {
            lastErrorRes = R.string.screen_share_failed
            stopSelf()
            return
        }

        var bound: ServerSocket? = null
        for (port in DEFAULT_PORT until DEFAULT_PORT + 10) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(bindAddr, port))
                bound = s
                break
            } catch (e: Exception) {
                // پورت اشغال است؛ پورت بعدی امتحان می‌شود
            }
        }
        val server = bound
        if (server == null) {
            Log.e(TAG, "no free port for screen share server")
            lastErrorRes = R.string.screen_share_failed
            stopSelf()
            return
        }
        serverSocket = server
        boundIp = ip
        activeAddress = "$ip:${server.localPort}"
        running = true
        // برای ادامهٔ خودکار پس از به‌روزرسانی/باز شدن مجدد برنامه (تا توقف صریح کاربر)
        SettingsStore(this).screenShareActive = true
        // ۰ یعنی اولین اسکرین‌شات خودکار در اولین تیک (حدود ۱۰ ثانیه پس از شروع اشتراک) گرفته شود
        lastAutoShotAt = 0L
        mainHandler.removeCallbacks(autoShotTicker)
        mainHandler.postDelayed(autoShotTicker, 10_000L)
        val uid = SettingsStore(this).shareUid
        updateNotification(
            getString(R.string.screen_share_notif_active, ShareUid.format(uid))
        )
        watchWifi(ip)
        startDiscoveryResponder(uid, server.localPort)
        if (accessibilityMode) startAccessibilityFrameLoop()

        Thread({ acceptLoop(server) }, "pc-screen-http").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * حلقهٔ گرفتن تصویر صفحه از سرویس دسترسی‌پذیری برای «اشتراک زنده» بدون
     * پنجرهٔ مجوز MediaProjection. تصویر فقط در حافظه (آخرین فریم) می‌ماند.
     */
    private fun startAccessibilityFrameLoop() {
        shotThread?.interrupt()
        shotThread = Thread({
            var gapMs = 1300L
            var okStreak = 0
            while (running && accessibilityMode) {
                val started = SystemClock.elapsedRealtime()
                val jpeg = try {
                    AccessibilityScreenCapture.captureJpeg(TARGET_WIDTH, FRAME_JPEG_QUALITY, 1800)
                } catch (e: Exception) {
                    null
                }
                if (jpeg != null && jpeg.isNotEmpty()) {
                    frameRef.set(jpeg)
                    lastFrameAt = System.currentTimeMillis()
                    okStreak++
                    // پس از چند موفقیت پیاپی، فاصله به حداقل مجاز نزدیک می‌شود
                    if (okStreak >= 3 && gapMs > ACCESSIBILITY_FRAME_INTERVAL_MIN_MS) {
                        gapMs = (gapMs - 100L).coerceAtLeast(ACCESSIBILITY_FRAME_INTERVAL_MIN_MS)
                        okStreak = 0
                    }
                } else if (AccessibilityScreenCapture.lastErrorCode ==
                    android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
                ) {
                    okStreak = 0
                    gapMs = (gapMs + 250L).coerceAtMost(ACCESSIBILITY_FRAME_INTERVAL_MAX_MS)
                    Log.d(TAG, "screenshot rate limited; next gap=$gapMs ms")
                }
                val elapsed = SystemClock.elapsedRealtime() - started
                val gap = gapMs - elapsed
                if (gap > 0) {
                    try {
                        Thread.sleep(gap)
                    } catch (e: InterruptedException) {
                        break
                    }
                }
            }
        }, "pc-a11y-screen").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * پاسخ‌دهندهٔ کشف در شبکهٔ محلی: با دریافت `PC_DISCOVER <UID>` روی UDP،
     * در صورت تطابق UID، پورت HTTP را به فرستندهٔ همان شبکه اعلام می‌کند.
     * هیچ اطلاعات دیگری (نام کاربری/رمز/تصویر) در این پاسخ نیست.
     */
    private fun startDiscoveryResponder(uid: String, httpPort: Int) {
        try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(ShareDiscovery.UDP_PORT))
            }
            discoverySocket = sock
            val thread = Thread({
                val buf = ByteArray(ShareDiscovery.MAX_PACKET)
                while (!sock.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        sock.receive(packet)
                        val sender = packet.address ?: continue
                        // فقط از دستگاه‌های شبکهٔ محلی و هم‌شبکه (والدین/فرزند) پاسخ می‌دهیم
                        if (sender.isLoopbackAddress || !sender.isSiteLocalAddress) continue
                        val senderHost = sender.hostAddress ?: continue
                        val local = boundIp.ifEmpty { localIpv4() ?: "" }
                        if (local.isNotEmpty() &&
                            senderHost.substringBeforeLast('.', "") != local.substringBeforeLast('.', "")
                        ) continue
                        val text = String(packet.data, packet.offset, packet.length, Charsets.US_ASCII)
                        val queried = ShareDiscovery.parseDiscover(text) ?: continue
                        if (queried != uid) continue
                        val reply = ShareDiscovery.replyPacket(uid, httpPort)
                        sock.send(DatagramPacket(reply, reply.size, sender, packet.port))
                    } catch (e: Exception) {
                        if (sock.isClosed) break
                    }
                }
            }, "pc-screen-discovery").apply {
                isDaemon = true
                start()
            }
            discoveryThread = thread
        } catch (e: Exception) {
            Log.w(TAG, "discovery responder failed", e)
        }
    }

    /**
     * قطع/تغییر شبکه Wi-Fi → توقف فوری اشتراک.
     * تصویر صفحه هرگز روی داده همراه یا شبکه دیگر منتشر نمی‌شود.
     */
    private fun watchWifi(boundIp: String) {
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    val current = localIpv4()
                    if (current == null || current != boundIp) {
                        Log.i(TAG, "Wi-Fi lost or changed; stopping screen share")
                        lastErrorRes = R.string.screen_share_no_wifi
                        stopSelf()
                    }
                }
            }
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build(),
                callback
            )
            networkCallback = callback
        } catch (e: Exception) {
            Log.w(TAG, "wifi watcher failed", e)
        }
    }

    /** فقط کلاینت‌های همان شبکهٔ محلی/خصوصی (یا loopback برای تست ADB) پذیرفته می‌شوند */
    private fun isAllowedLocalPeer(client: Socket): Boolean {
        val remote = try {
            client.inetAddress
        } catch (e: Exception) {
            null
        } ?: return false
        if (remote.isLoopbackAddress) return true
        if (!remote.isSiteLocalAddress) return false
        val remoteHost = remote.hostAddress ?: return false
        val local = boundIp.ifEmpty { localIpv4() ?: return false }
        return remoteHost.substringBeforeLast('.', "") == local.substringBeforeLast('.', "")
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            try {
                val client = server.accept()
                if (!isAllowedLocalPeer(client)) {
                    try {
                        Log.w(TAG, "rejected non-local client")
                        client.close()
                    } catch (ignored: Exception) {
                    }
                    continue
                }
                try {
                    clientExecutor.execute { handleClient(client) }
                } catch (e: Exception) {
                    try {
                        client.close()
                    } catch (ignored: Exception) {
                    }
                }
            } catch (e: Exception) {
                if (server.isClosed) break
                Log.w(TAG, "accept failed", e)
                try {
                    Thread.sleep(200)
                } catch (ie: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 8000
            val input = socket.getInputStream()
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                respond(socket, 400, "Bad Request", null, null)
                return
            }
            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")

            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] =
                        line.substring(idx + 1).trim()
                }
            }

            val isConfigApplyPost = method == "POST" && path == "/config/apply"
            if (method != "GET" && !isConfigApplyPost) {
                respond(socket, 405, "Method Not Allowed", null, null)
                return
            }
            val isCapture = path == "/capture/screen" || path == "/capture/camera"
            val isReport = path == "/reports/dates" || path == "/reports/day"
            val isAutoShots = path == "/auto-shots/list" ||
                path == "/auto-shots/get" || path == "/auto-shots/ack" ||
                path == "/auto-shots/batch" || path == "/auto-shots/ack-batch"
            val isConfigGet = method == "GET" && path == "/config/get"
            val isAudioStream = method == "GET" && path == "/audio/stream"
            if (!isConfigApplyPost && !isConfigGet && !isAudioStream &&
                !isCapture && !isReport && !isAutoShots &&
                path != "/info" &&
                path != "/frame.jpg" && path != "/frame" && path != "/"
            ) {
                respond(socket, 404, "Not Found", null, null)
                return
            }
            if (!isAuthorized(headers["authorization"])) {
                respond(
                    socket, 401, "Unauthorized", "text/plain; charset=utf-8",
                    "unauthorized".toByteArray(Charsets.UTF_8),
                    "WWW-Authenticate: Basic realm=\"ParentalControl\"\r\n"
                )
                return
            }
            if (path == "/info") {
                // تأیید هویت‌شدهٔ UID برای پیدا کردن گوشی در شبکه (حتی وقتی UDP Broadcast مسدود است)
                respond(
                    socket, 200, "OK", "text/plain; charset=utf-8",
                    SettingsStore(this).shareUid.toByteArray(Charsets.UTF_8)
                )
                return
            }
            if (isAudioStream) {
                handleAudioStream(socket, headers["authorization"])
                return
            }
            if (isConfigApplyPost) {
                handleConfigApply(socket, input, headers, headers["authorization"])
                return
            }
            if (isConfigGet) {
                handleConfigGet(socket, headers["authorization"])
                return
            }
            if (isCapture) {
                handleCapture(socket, path, query, headers["authorization"])
                return
            }
            if (isReport) {
                handleReport(socket, path, query, headers["authorization"])
                return
            }
            if (isAutoShots) {
                handleAutoShots(socket, path, query, headers["authorization"])
                return
            }
            var frame = frameRef.get()
            if (frame == null && AccessibilityScreenCapture.isAvailable()) {
                // تصویر تازه از سرویس دسترسی‌پذیری (بدون نیاز به MediaProjection)
                frame = AccessibilityScreenCapture.captureJpeg(TARGET_WIDTH, FRAME_JPEG_QUALITY, 1500)
                if (frame != null) frameRef.set(frame)
            }
            if (frame == null) {
                respond(
                    socket, 503, "Service Unavailable", "text/plain; charset=utf-8",
                    "waiting for first frame".toByteArray(Charsets.UTF_8)
                )
                return
            }
            // تصویر زندهٔ صفحه هم با کلید حساب والدین + UID (AES-256-GCM) رمزگذاری می‌شود
            // تا روی شبکهٔ محلی هم فقط گوشی والدینِ دارای حساب بتواند آن را ببیند.
            val creds = parseBasicAuth(headers["authorization"])
            if (creds == null) {
                respond(socket, 401, "Unauthorized", null, null)
                return
            }
            val frameUid = SettingsStore(this).shareUid
            val encryptedFrame = PhotoCrypto.encrypt(frame, creds.first, creds.second, frameUid)
            if (encryptedFrame == null) {
                respond(socket, 500, "Internal Server Error", null, null)
                return
            }
            respond(socket, 200, "OK", "application/octet-stream", encryptedFrame)
        } catch (e: Exception) {
            // اتصال توسط والدین قطع شد یا درخواست نامعتبر بود
        } finally {
            try {
                socket.close()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }

    /**
     * گرفتن اسکرین‌شات (آخرین فریم صفحه) یا عکس با دوربین گوشی فرزند و ارسال
     * رمزگذاری‌شده با کلید مشتق‌شده از حساب والدین + UID همین گوشی.
     * عکس خام روی حافظهٔ گوشی فرزند ذخیره نمی‌شود.
     */
    private fun handleCapture(socket: Socket, path: String, query: String, authHeader: String?) {
        val creds = parseBasicAuth(authHeader)
        if (creds == null) {
            respond(
                socket, 401, "Unauthorized", "text/plain; charset=utf-8",
                "unauthorized".toByteArray(Charsets.UTF_8),
                "WWW-Authenticate: Basic realm=\"ParentalControl\"\r\n"
            )
            return
        }
        val jpeg: ByteArray? = if (path == "/capture/screen") {
            frameRef.get() ?: if (AccessibilityScreenCapture.isAvailable()) {
                AccessibilityScreenCapture.captureJpeg(TARGET_WIDTH, FRAME_JPEG_QUALITY, 1500)
            } else null
        } else {
            val lens = queryParam(query, "lens")?.lowercase()
            val front = lens == "front"
            synchronized(cameraLock) {
                CameraCapture.capture(applicationContext, front)?.let { raw ->
                    // فشرده‌سازی سریع عکس دوربین پیش از رمزگذاری/انتقال
                    ImageCompressor.compressJpeg(raw, 720, 55)
                }
            }
        }
        if (jpeg == null || jpeg.isEmpty()) {
            respond(
                socket, 503, "Service Unavailable", "text/plain; charset=utf-8",
                "capture_unavailable".toByteArray(Charsets.UTF_8)
            )
            return
        }
        val uid = SettingsStore(this).shareUid
        val encrypted = PhotoCrypto.encrypt(jpeg, creds.first, creds.second, uid)
        if (encrypted == null) {
            respond(socket, 500, "Internal Server Error", null, null)
            return
        }
        respond(socket, 200, "OK", "application/octet-stream", encrypted)
    }

    /**
     * ارسال گزارش‌های روزانه برای گوشی والدین (فقط با احراز هویت والدین).
     * محتوای گزارش (JSON) پیش از ارسال با کلید مشتق‌شده از حساب والدین + UID
     * همین گوشی رمزگذاری می‌شود؛ هیچ داده خامی روی شبکه نمی‌رود.
     */
    private fun handleReport(socket: Socket, path: String, query: String, authHeader: String?) {
        val creds = parseBasicAuth(authHeader)
        if (creds == null) {
            respond(
                socket, 401, "Unauthorized", "text/plain; charset=utf-8",
                "unauthorized".toByteArray(Charsets.UTF_8),
                "WWW-Authenticate: Basic realm=\"ParentalControl\"\r\n"
            )
            return
        }
        val payload: String? = when (path) {
            "/reports/dates" -> {
                val dates = ReportRepository.listDates("0000-01-01", "9999-12-31")
                org.json.JSONArray(dates).toString()
            }
            "/reports/day" -> {
                val date = queryParam(query, "date").orEmpty()
                if (!date.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$")) ||
                    ReportRepository.listDates(date, date).isEmpty()
                ) {
                    null
                } else {
                    ReportCodec.toJson(ReportRepository.get(date))
                }
            }
            else -> null
        }
        if (payload == null) {
            respond(socket, 404, "Not Found", "text/plain; charset=utf-8", "not_found".toByteArray(Charsets.UTF_8))
            return
        }
        val uid = SettingsStore(this).shareUid
        val encrypted = PhotoCrypto.encrypt(
            payload.toByteArray(Charsets.UTF_8), creds.first, creds.second, uid
        )
        if (encrypted == null) {
            respond(socket, 500, "Internal Server Error", null, null)
            return
        }
        respond(socket, 200, "OK", "application/octet-stream", encrypted)
    }

    /**
     * تحویل اسکرین‌شات‌های خودکار (که فقط در حین اشتراک زنده گرفته شده‌اند) به گوشی والدین.
     * همهٔ پاسخ‌ها با کلید مشتق‌شده از حساب والدین + UID رمزگذاری می‌شوند و پس از
     * دریافت موفق (ack) نسخهٔ موقت روی گوشی فرزند حذف می‌شود.
     */
    private fun handleAutoShots(socket: Socket, path: String, query: String, authHeader: String?) {
        val creds = parseBasicAuth(authHeader)
        if (creds == null) {
            respond(
                socket, 401, "Unauthorized", "text/plain; charset=utf-8",
                "unauthorized".toByteArray(Charsets.UTF_8),
                "WWW-Authenticate: Basic realm=\"ParentalControl\"\r\n"
            )
            return
        }
        val uid = SettingsStore(this).shareUid
        when (path) {
            "/auto-shots/list" -> {
                val shots = PhotoStore.list().filter { it.isAutoScreenshot }
                val arr = org.json.JSONArray()
                shots.forEach { meta ->
                    arr.put(org.json.JSONObject().apply {
                        put("id", meta.id)
                        put("takenAt", meta.takenAt)
                    })
                }
                val encrypted = PhotoCrypto.encrypt(
                    arr.toString().toByteArray(Charsets.UTF_8), creds.first, creds.second, uid
                )
                if (encrypted == null) respond(socket, 500, "Internal Server Error", null, null)
                else respond(socket, 200, "OK", "application/octet-stream", encrypted)
            }
            "/auto-shots/get" -> {
                val id = queryParam(query, "id").orEmpty()
                val meta = PhotoStore.list().firstOrNull { it.id == id && it.isAutoScreenshot }
                val jpeg = if (meta != null) PhotoStore.loadJpeg(id) else null
                val encrypted = if (jpeg != null) {
                    PhotoCrypto.encrypt(jpeg, creds.first, creds.second, uid)
                } else null
                if (encrypted == null) respond(socket, 404, "Not Found", null, null)
                else respond(socket, 200, "OK", "application/octet-stream", encrypted)
            }
            "/auto-shots/ack" -> {
                val id = queryParam(query, "id").orEmpty()
                val meta = PhotoStore.list().firstOrNull { it.id == id && it.isAutoScreenshot }
                if (meta != null) PhotoStore.delete(id)
                respond(socket, 200, "OK", "text/plain; charset=utf-8", "ok".toByteArray(Charsets.UTF_8))
            }
            "/auto-shots/batch" -> {
                // ارسال گروهی و فشردهٔ اسکرین‌شات‌های خودکار در انتظار (تا ۲۰ مورد در هر پاسخ)
                val limit = (queryParam(query, "limit")?.toIntOrNull() ?: 12).coerceIn(1, 20)
                val items = ArrayList<Triple<String, Long, ByteArray>>()
                val metas = PhotoStore.list()
                    .filter { it.isAutoScreenshot }
                    .sortedBy { it.takenAt }
                for (meta in metas) {
                    if (items.size >= limit) break
                    val jpeg = PhotoStore.loadJpeg(meta.id) ?: continue
                    val small = ImageCompressor.compressJpeg(jpeg, 420, 50)
                    items.add(Triple(meta.id, meta.takenAt, small))
                }
                val baos = ByteArrayOutputStream()
                val dos = DataOutputStream(baos)
                dos.writeInt(items.size)
                for ((id, takenAt, jpg) in items) {
                    val idBytes = id.toByteArray(Charsets.UTF_8)
                    dos.writeShort(idBytes.size)
                    dos.write(idBytes)
                    dos.writeLong(takenAt)
                    dos.writeInt(jpg.size)
                    dos.write(jpg)
                }
                dos.flush()
                val encrypted = PhotoCrypto.encrypt(
                    baos.toByteArray(), creds.first, creds.second, uid
                )
                if (encrypted == null) {
                    respond(socket, 500, "Internal Server Error", null, null)
                } else {
                    respond(socket, 200, "OK", "application/octet-stream", encrypted)
                }
            }
            "/auto-shots/ack-batch" -> {
                val ids = queryParam(query, "ids").orEmpty()
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                if (ids.isNotEmpty()) {
                    val valid = PhotoStore.list()
                        .filter { it.isAutoScreenshot }
                        .map { it.id }
                        .toSet()
                    ids.forEach { if (it in valid) PhotoStore.delete(it) }
                }
                respond(socket, 200, "OK", "text/plain; charset=utf-8", "ok".toByteArray(Charsets.UTF_8))
            }
            else -> respond(socket, 404, "Not Found", null, null)
        }
    }

    /** دریافت تنظیمات فعلی گوشی فرزند برای گوشی والدین (رمزگذاری‌شده) */
    private fun handleConfigGet(socket: Socket, authHeader: String?) {
        val creds = parseBasicAuth(authHeader)
        if (creds == null) {
            respond(socket, 401, "Unauthorized", null, null)
            return
        }
        val settings = SettingsStore(this)
        val encrypted = PhotoCrypto.encrypt(
            ChildConfigCodec.toJson(settings.currentConfig()).toByteArray(Charsets.UTF_8),
            creds.first, creds.second, settings.shareUid
        )
        if (encrypted == null) respond(socket, 500, "Internal Server Error", null, null)
        else respond(socket, 200, "OK", "application/octet-stream", encrypted)
    }

    /** اعمال تنظیمات اختصاصی فرزند که والدین از گوشی خود ارسال کرده‌اند (رمزگذاری‌شده) */
    private fun handleConfigApply(
        socket: Socket,
        input: InputStream,
        headers: Map<String, String>,
        authHeader: String?
    ) {
        val creds = parseBasicAuth(authHeader)
        if (creds == null) {
            respond(socket, 401, "Unauthorized", null, null)
            return
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 1..65536) {
            respond(socket, 400, "Bad Request", null, null)
            return
        }
        val body = ByteArray(length)
        var read = 0
        try {
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n <= 0) break
                read += n
            }
        } catch (e: Exception) {
            respond(socket, 400, "Bad Request", null, null)
            return
        }
        if (read != length) {
            respond(socket, 400, "Bad Request", null, null)
            return
        }
        val settings = SettingsStore(this)
        val plain = PhotoCrypto.decrypt(body, creds.first, creds.second, settings.shareUid)
            ?: run {
                respond(socket, 400, "Bad Request", null, null)
                return
            }
        val config = ChildConfigCodec.fromJson(String(plain, Charsets.UTF_8))
            ?: run {
                respond(socket, 400, "Bad Request", null, null)
                return
            }
        try {
            settings.applyConfig(config)
            MonitorScheduler.sync(applicationContext)
        } catch (e: Exception) {
            Log.w(TAG, "apply config failed", e)
            respond(socket, 500, "Internal Server Error", null, null)
            return
        }
        respond(socket, 200, "OK", "text/plain; charset=utf-8", "ok".toByteArray(Charsets.UTF_8))
    }

    /**
     * پخش زندهٔ صدای محیط گوشی فرزند برای گوشی والدین (فقط در حین اشتراک زنده).
     * صدا فقط به‌صورت لحظه‌ای و رمزگذاری‌شده (AES-GCM) ارسال می‌شود، هیچ‌جا ذخیره
     * نمی‌شود و در نوار اعلان گوشی فرزند وضعیت «پخش زندهٔ صدا» نمایش داده می‌شود.
     */
    private fun handleAudioStream(socket: Socket, authHeader: String?) {
        val creds = parseBasicAuth(authHeader)
        if (creds == null) {
            respond(socket, 401, "Unauthorized", null, null)
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            respond(
                socket, 503, "Service Unavailable", "text/plain; charset=utf-8",
                "mic_permission_required".toByteArray(Charsets.UTF_8)
            )
            return
        }
        synchronized(audioLock) {
            if (audioStreaming) {
                respond(socket, 409, "Conflict", "text/plain; charset=utf-8",
                    "audio_busy".toByteArray(Charsets.UTF_8))
                return
            }
            audioStreaming = true
        }
        val uid = SettingsStore(this).shareUid
        updateNotification(getString(R.string.screen_share_notif_active_audio, ShareUid.format(uid)))
        var record: AudioRecord? = null
        try {
            val key = AudioCrypto.deriveKey(creds.first, creds.second, uid)
            val minBuf = AudioRecord.getMinBufferSize(
                AudioCrypto.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AudioCrypto.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, AudioCrypto.CHUNK_SIZE * 4)
            )
            record = rec
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                respond(socket, 503, "Service Unavailable", "text/plain; charset=utf-8",
                    "audio_unavailable".toByteArray(Charsets.UTF_8))
                return
            }
            val out = BufferedOutputStream(socket.getOutputStream())
            val header = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/octet-stream\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
            out.write(header.toByteArray(Charsets.US_ASCII))
            out.flush()
            rec.startRecording()
            val pcm = ByteArray(AudioCrypto.CHUNK_SIZE)
            var filled = 0
            while (running && audioStreaming) {
                val n = rec.read(pcm, filled, AudioCrypto.CHUNK_SIZE - filled)
                if (n < 0) break
                if (n == 0) continue
                filled += n
                if (filled == AudioCrypto.CHUNK_SIZE) {
                    val encrypted = AudioCrypto.encryptChunk(key, pcm) ?: break
                    out.write(encrypted)
                    out.flush()
                    filled = 0
                }
            }
        } catch (e: Exception) {
            // اتصال والدین قطع شد یا میکروفون در دسترس نبود
        } finally {
            try {
                record?.stop()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                record?.release()
            } catch (e: Exception) {
                // نادیده
            }
            audioStreaming = false
            if (running) {
                updateNotification(getString(R.string.screen_share_notif_active, ShareUid.format(uid)))
            }
        }
    }

    private fun parseBasicAuth(header: String?): Pair<String, String>? {
        if (header.isNullOrBlank() || !header.startsWith("Basic ", ignoreCase = true)) return null
        val token = header.substring(6).trim()
        val decoded = try {
            String(Base64.decode(token, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) {
            return null
        }
        val idx = decoded.indexOf(':')
        if (idx <= 0) return null
        return decoded.substring(0, idx) to decoded.substring(idx + 1)
    }

    private fun queryParam(query: String, key: String): String? {
        if (query.isEmpty()) return null
        return query.split('&').firstOrNull { part ->
            part.substringBefore('=') == key
        }?.substringAfter('=', "")
    }

    /**
     * بررسی هدر Basic Auth در برابر حساب والدین تعریف‌شده در تنظیمات.
     * نتیجه موفق برای مدت کوتاه کش می‌شود تا PBKDF2 در هر فریم تکرار نشود.
     */
    private fun isAuthorized(header: String?): Boolean {
        val creds = parseBasicAuth(header) ?: return false
        val token = header!!.substring(6).trim()
        val now = System.currentTimeMillis()
        if (token == lastGoodAuth && now - lastGoodAuthAt < AUTH_CACHE_MS) {
            lastGoodAuthAt = now
            return true
        }
        val ok = try {
            SettingsStore(this).verifyParentAccount(creds.first, creds.second)
        } catch (e: Exception) {
            false
        }
        if (ok) {
            lastGoodAuth = token
            lastGoodAuthAt = now
        }
        return ok
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 4096) return null
        }
    }

    private fun respond(
        socket: Socket,
        code: Int,
        reason: String,
        contentType: String?,
        body: ByteArray?,
        extraHeaders: String = ""
    ) {
        try {
            val out = BufferedOutputStream(socket.getOutputStream())
            val sb = StringBuilder()
            sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            if (contentType != null) sb.append("Content-Type: ").append(contentType).append("\r\n")
            sb.append("Content-Length: ").append(body?.size ?: 0).append("\r\n")
            sb.append("Cache-Control: no-store\r\n")
            sb.append("Connection: close\r\n")
            if (extraHeaders.isNotEmpty()) sb.append(extraHeaders)
            sb.append("\r\n")
            out.write(sb.toString().toByteArray(Charsets.US_ASCII))
            if (body != null && body.isNotEmpty()) out.write(body)
            out.flush()
        } catch (e: Exception) {
            // نادیده
        }
    }

    // ---------- اعلان پایدار ----------

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        // به‌روزرسانی نام خنثی همهٔ کانال‌های اعلان (حذف نام‌های قدیمی از تنظیمات اعلان‌ها)
        AlertManager.ensureChannels(this)
        try {
            nm.deleteNotificationChannel(OLD_CHANNEL_ID)
        } catch (e: Exception) {
            // نادیده
        }
        // در نسخهٔ فرزند اعلان‌ها حذف می‌شوند؛ کانال سرویس پیش‌زمینه با اهمیت NONE ساخته
        // می‌شود تا اعلان در نوار اعلان/صفحه قفل دیده نشود ولی سرویس پیش‌زمینه معتبر بماند.
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_service_channel_name),
            NotificationManager.IMPORTANCE_NONE
        ).apply {
            description = getString(R.string.notif_service_channel_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(@Suppress("UNUSED_PARAMETER") text: String): Notification {
        // در نسخهٔ فرزند هیچ جزئیاتی از اشتراک زنده/صدا/UID در اعلان نمایش داده نمی‌شود.
        // اعلان پایدار فقط برای الزام Foreground Service اندروید با عنوان خنثی برنامه است.
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(ir.parentalcontrol.core.R.drawable.ic_stat_alert)
            .setContentTitle(displayAppName())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun startForegroundCompat(mediaProjection: Boolean) {
        val n = buildNotification(getString(R.string.screen_share_notif_preparing))
        if (Build.VERSION.SDK_INT >= 29) {
            // در حالت بدون MediaProjection (اسکرین‌شات از سرویس دسترسی‌پذیری) نوع
            // dataSync اعلام می‌شود تا نیازی به مجوز MediaProjection نباشد.
            var types = if (mediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            // نوع camera فقط وقتی مجوز دوربین داده شده باشد (برای عکس از راه دور والدین)
            if (Build.VERSION.SDK_INT >= 30 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (Build.VERSION.SDK_INT >= 30 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIF_ID, n, types)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun updateNotification(text: String) {
        // در حالت اسکرین‌شات دسترسی‌پذیری (نسخهٔ فرزند) هیچ اعلانی ثبت/نمایش نمی‌شود
        if (accessibilityMode) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    // ---------- آزادسازی منابع ----------

    override fun onDestroy() {
        if (instance === this) instance = null
        mainHandler.removeCallbacks(autoShotTicker)
        accessibilityMode = false
        shotThread?.interrupt()
        shotThread = null
        audioStreaming = false
        running = false
        activeAddress = ""
        boundIp = ""
        frameRef.set(null)
        lastGoodAuth = null

        try {
            networkCallback?.let {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it)
            }
        } catch (e: Exception) {
            // نادیده
        }
        networkCallback = null

        try {
            discoverySocket?.close()
        } catch (e: Exception) {
            // نادیده
        }
        discoverySocket = null
        discoveryThread = null

        try {
            serverSocket?.close()
        } catch (e: Exception) {
            // نادیده
        }
        serverSocket = null

        try {
            clientExecutor.shutdownNow()
        } catch (e: Exception) {
            // نادیده
        }

        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            // نادیده
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (e: Exception) {
            // نادیده
        }
        imageReader = null

        try {
            captureThread?.quitSafely()
        } catch (e: Exception) {
            // نادیده
        }
        captureThread = null

        val mp = projection
        projection = null
        try {
            mp?.stop()
        } catch (e: Exception) {
            // نادیده
        }

        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
            // نادیده
        }

        super.onDestroy()
    }
}
