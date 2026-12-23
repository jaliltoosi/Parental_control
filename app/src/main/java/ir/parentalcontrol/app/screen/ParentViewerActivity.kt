package ir.parentalcontrol.app.screen

import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.util.Base64
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.PhotoMeta
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.util.AudioCrypto
import ir.parentalcontrol.core.util.PhotoCrypto
import ir.parentalcontrol.core.util.ShareUid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.io.InputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections

/**
 * صفحه «مشاهده زنده صفحه فرزند» روی گوشی والدین.
 *
 * والدین «شناسه اتصال (UID)» گوشی فرزند را وارد می‌کنند. برنامه در شبکه محلی
 * (Wi-Fi مشترک) گوشی فرزند را با UDP پیدا می‌کند و سپس تصویر را با احراز هویت
 * Basic (نام کاربری و رمز عبور والدینِ تعریف‌شده در تنظیمات گوشی فرزند) دریافت
 * و نمایش می‌دهد. هر کسی که UID و نام کاربری و رمز عبور والدین را داشته باشد و
 * روی همان شبکه باشد می‌تواند صفحه را ببیند. اگر صفحه از فهرست فرزندان ذخیره‌شده
 * باز شود، اطلاعات (از جمله رمز) از پروفایل رمزگذاری‌شده خوانده و اتصال خودکار
 * آغاز می‌شود.
 */
class ParentViewerActivity : AppCompatActivity() {

    companion object {
        /** شناسهٔ پروفایل ذخیره‌شده در SettingsStore.childProfiles() برای اتصال خودکار */
        const val EXTRA_CHILD_ID = "child_id"
    }

    private data class Endpoint(val host: String, val port: Int)

    private lateinit var settings: SettingsStore
    private lateinit var inputUid: EditText
    private lateinit var inputDirect: EditText
    private lateinit var inputUser: EditText
    private lateinit var inputPass: EditText
    private lateinit var btnConnect: Button
    private lateinit var txtStatus: TextView
    private lateinit var image: ImageView
    private var viewJob: Job? = null
    @Volatile
    private var currentEndpoint: Endpoint? = null
    @Volatile
    private var captureBusy = false
    @Volatile
    private var autoSyncBusy = false
    private var lastAutoSyncAt = 0L
    private var childName: String = ""
    private var childProfileId: String? = null
    private var configPushed = false
    private lateinit var btnLiveAudio: Button
    private var audioJob: Job? = null
    @Volatile
    private var audioPlaying = false
    @Volatile
    private var audioConn: HttpURLConnection? = null

    private sealed class FetchResult {
        class Frame(val bytes: ByteArray) : FetchResult()
        object Unauthorized : FetchResult()
        object Waiting : FetchResult()
        object Error : FetchResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_parent_viewer)
        settings = SettingsStore(this)
        inputUid = findViewById(R.id.inputViewerUid)
        inputDirect = findViewById(R.id.inputViewerDirect)
        inputUser = findViewById(R.id.inputViewerUser)
        inputPass = findViewById(R.id.inputViewerPass)
        btnConnect = findViewById(R.id.btnViewerConnect)
        txtStatus = findViewById(R.id.txtViewerStatus)
        image = findViewById(R.id.imgViewerFrame)

        findViewById<Button>(R.id.btnViewerBack).setOnClickListener { finish() }
        btnConnect.setOnClickListener { toggleConnect() }
        findViewById<Button>(R.id.btnRequestShare).setOnClickListener { requestShareFromChild() }
        findViewById<Button>(R.id.btnCaptureScreen).setOnClickListener {
            captureRemote("screen")
        }
        findViewById<Button>(R.id.btnCaptureFront).setOnClickListener {
            captureRemote("front")
        }
        findViewById<Button>(R.id.btnCaptureBack).setOnClickListener {
            captureRemote("back")
        }
        findViewById<Button>(R.id.btnPhotoGallery).setOnClickListener {
            startActivity(android.content.Intent(this, PhotoGalleryActivity::class.java))
        }
        btnLiveAudio = findViewById(R.id.btnLiveAudio)
        btnLiveAudio.setOnClickListener { toggleLiveAudio() }
        findViewById<Button>(R.id.btnViewerReport).setOnClickListener { openChildReport() }

        if (savedInstanceState == null) {
            val childId = intent.getStringExtra(EXTRA_CHILD_ID)
            childProfileId = childId
            val child = childId?.let { id -> settings.childProfiles().firstOrNull { it.id == id } }
            if (child != null) {
                childName = child.name
                inputUid.setText(ShareUid.format(child.uid))
                inputUser.setText(child.username)
                inputPass.setText(child.password)
                // اتصال خودکار پس از چیده شدن ویوها (والدین فقط روی نام فرزند زده‌اند)
                window.decorView.post { if (!isFinishing) toggleConnect() }
            } else {
                inputUid.setText(ShareUid.format(settings.viewerUid))
                inputUser.setText(settings.viewerUsername)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtViewerAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
    }

    override fun onStop() {
        super.onStop()
        stopLiveAudio()
        stopViewing(clearStatus = false)
    }

    override fun onDestroy() {
        viewJob?.cancel()
        viewJob = null
        super.onDestroy()
    }

    // ---------- اتصال ----------

    private fun toggleConnect() {
        if (viewJob?.isActive == true) {
            stopViewing(clearStatus = true)
            return
        }
        val rawInput = inputUid.text?.toString().orEmpty().trim()
        val uid = ShareUid.normalize(rawInput)
        if (!ShareUid.isValid(uid)) {
            txtStatus.text = getString(R.string.viewer_invalid_address)
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_invalid_address)
            return
        }
        val rawDirect = inputDirect.text?.toString().orEmpty().trim()
        val directEndpoint = if (rawDirect.isEmpty()) null else parseDirectEndpoint(rawDirect)
        if (rawDirect.isNotEmpty() && directEndpoint == null) {
            txtStatus.text = getString(R.string.viewer_direct_invalid)
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_direct_invalid)
            return
        }
        if (directEndpoint != null && !P2PClient.isLocalHost(directEndpoint.host)) {
            txtStatus.text = getString(R.string.viewer_direct_not_local)
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_direct_not_local)
            return
        }
        val user = inputUser.text?.toString().orEmpty().trim()
        val pass = inputPass.text?.toString().orEmpty()
        if (user.isEmpty() || pass.isEmpty()) {
            txtStatus.text = getString(R.string.viewer_credentials_required)
            return
        }
        // کشف P2P فقط روی شبکهٔ محلی (Wi-Fi مشترک یا هات‌اسپات) ممکن است؛
        // اگر گوشی والدین فقط روی اینترنت همراه باشد، پیام روشن نمایش داده می‌شود.
        if (directEndpoint == null && P2PClient.localWifiIpv4() == null) {
            txtStatus.text = getString(R.string.viewer_needs_same_wifi)
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_needs_same_wifi)
            return
        }
        // فقط UID/نشانی و نام کاربری برای اتصال بعدی نگه داشته می‌شود؛
        // رمز فقط در صورت ذخیرهٔ صریح پروفایل فرزند (رمزگذاری‌شده) نگه داشته می‌شود
        settings.viewerUid = uid
        settings.viewerUsername = user

        btnConnect.text = getString(R.string.viewer_disconnect)
        txtStatus.text = getString(
            if (directEndpoint == null) R.string.viewer_searching else R.string.viewer_connecting
        )
        currentEndpoint = directEndpoint

        viewJob = lifecycleScope.launch(Dispatchers.IO) {
            val auth = "Basic " + Base64.encodeToString(
                "$user:$pass".toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            var endpoint: Endpoint? = directEndpoint
            var failures = 0
            while (isActive) {
                // مرحله ۱: پیدا کردن گوشی فرزند با UID در شبکه محلی
                if (endpoint == null) {
                    val found = P2PClient.discover(uid, user, pass, attempts = 1)
                        ?.let { Endpoint(it.host, it.port) }
                    if (found != null) {
                        endpoint = found
                        currentEndpoint = found
                        failures = 0
                        pushPendingConfig()
                        withContext(Dispatchers.Main) {
                            if (isActive) txtStatus.text = getString(R.string.viewer_connecting)
                        }
                    } else {
                        failures++
                        withContext(Dispatchers.Main) {
                            if (isActive) txtStatus.text = getString(R.string.viewer_not_found)
                        }
                        if (failures >= 6) {
                            withContext(Dispatchers.Main) { resetConnectButton() }
                            return@launch
                        }
                        delay(900)
                        continue
                    }
                }
                val ep = endpoint ?: continue
                // مرحله ۲: دریافت فریم‌های رمزگذاری‌شده با احراز هویت والدین
                when (val result = fetchFrame(
                    "http://${ep.host}:${ep.port}/frame.jpg", auth, uid, user, pass
                )) {
                    is FetchResult.Frame -> {
                        failures = 0
                        val bmp = BitmapFactory.decodeByteArray(
                            result.bytes, 0, result.bytes.size
                        )
                        if (bmp != null) {
                            withContext(Dispatchers.Main) {
                                if (isActive) {
                                    image.setImageBitmap(bmp)
                                    txtStatus.text = getString(R.string.viewer_connected)
                                }
                                if (isActive) maybeSyncAutoShots(ep, uid, user, pass)
                                if (!isActive) {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                    FetchResult.Unauthorized -> {
                        withContext(Dispatchers.Main) {
                            txtStatus.text = getString(R.string.viewer_unauthorized)
                            resetConnectButton()
                        }
                        return@launch
                    }
                    FetchResult.Waiting -> {
                        failures = 0
                        withContext(Dispatchers.Main) {
                            if (isActive) txtStatus.text = getString(R.string.viewer_waiting)
                        }
                    }
                    FetchResult.Error -> {
                        failures++
                        if (failures == 1 || failures % 5 == 0) {
                            withContext(Dispatchers.Main) {
                                if (isActive) txtStatus.text = getString(R.string.viewer_error)
                            }
                        }
                        if (failures >= 30) {
                            withContext(Dispatchers.Main) {
                                txtStatus.text = getString(R.string.viewer_error)
                                resetConnectButton()
                            }
                            return@launch
                        }
                        // شاید IP گوشی فرزند عوض شده؛ دوباره با UID پیدا شود
                        if (failures % 6 == 0) {
                            endpoint = null
                            currentEndpoint = null
                        }
                    }
                }
                delay(600)
            }
        }
    }

    /** جست‌وجوی گوشی فرزند در شبکه محلی با ارسال UDP Broadcast و انتظار پاسخ UID */
    private fun discoverEndpoint(uid: String): Endpoint? {
        val targets = localBroadcastAddresses()
        if (targets.isEmpty()) return null
        val payload = ShareDiscovery.discoverPacket(uid)
        return try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val buf = ByteArray(ShareDiscovery.MAX_PACKET)
                repeat(2) {
                    for (addr in targets) {
                        try {
                            socket.send(
                                DatagramPacket(payload, payload.size, addr, ShareDiscovery.UDP_PORT)
                            )
                        } catch (e: Exception) {
                            // این نشانی پخش در دسترس نیست؛ بقیه امتحان می‌شوند
                        }
                    }
                    val deadline = System.currentTimeMillis() + 900
                    while (System.currentTimeMillis() < deadline) {
                        val resp = DatagramPacket(buf, buf.size)
                        socket.soTimeout =
                            (deadline - System.currentTimeMillis()).coerceAtLeast(50).toInt()
                        try {
                            socket.receive(resp)
                        } catch (e: SocketTimeoutException) {
                            break
                        }
                        val text = String(
                            resp.data, resp.offset, resp.length, Charsets.US_ASCII
                        )
                        val parsed = ShareDiscovery.parseReply(text) ?: continue
                        if (parsed.uid == uid) {
                            val host = resp.address?.hostAddress ?: continue
                            return Endpoint(host, parsed.httpPort)
                        }
                    }
                }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** نشانی‌های Broadcast شبکه‌های IPv4 محلی (Wi-Fi) */
    private fun localBroadcastAddresses(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        ia.broadcast?.let { out.add(it) }
                    }
                }
            }
        } catch (e: Exception) {
            // نادیده
        }
        try {
            out.add(InetAddress.getByName("255.255.255.255"))
        } catch (e: Exception) {
            // نادیده
        }
        return out.toList()
    }

    private fun stopViewing(clearStatus: Boolean) {
        viewJob?.cancel()
        viewJob = null
        currentEndpoint = null
        btnConnect.text = getString(R.string.viewer_connect)
        image.setImageDrawable(null)
        if (clearStatus) txtStatus.text = getString(R.string.viewer_idle)
    }

    private fun resetConnectButton() {
        currentEndpoint = null
        btnConnect.text = getString(R.string.viewer_connect)
        image.setImageDrawable(null)
    }

    // ---------- گرفتن عکس/اسکرین‌شات از راه دور (انتقال و ذخیرهٔ رمزگذاری‌شده) ----------

    private fun captureRemote(kind: String) {
        if (captureBusy) return
        val ep = currentEndpoint
        if (ep == null) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_connect_first)
            return
        }
        val uid = ShareUid.normalize(inputUid.text?.toString().orEmpty())
        if (!ShareUid.isValid(uid)) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_invalid_address)
            return
        }
        val user = inputUser.text?.toString().orEmpty().trim()
        val pass = inputPass.text?.toString().orEmpty()
        if (user.isEmpty() || pass.isEmpty()) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_credentials_required)
            return
        }
        captureBusy = true
        Ui.message(findViewById(R.id.viewerRoot), R.string.photo_capturing)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val path = when (kind) {
                    "screen" -> "/capture/screen"
                    "front" -> "/capture/camera?lens=front"
                    else -> "/capture/camera?lens=back"
                }
                val auth = "Basic " + Base64.encodeToString(
                    "$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP
                )
                val encrypted = fetchBytes(
                    "http://${ep.host}:${ep.port}$path", auth, 20_000
                )
                val jpeg = if (encrypted != null) {
                    PhotoCrypto.decrypt(encrypted, user, pass, uid)
                } else null
                val messageRes = if (jpeg != null && jpeg.isNotEmpty()) {
                    val kindKey = when (kind) {
                        "screen" -> PhotoMeta.KIND_SCREENSHOT
                        "front" -> PhotoMeta.KIND_CAMERA_FRONT
                        else -> PhotoMeta.KIND_CAMERA_BACK
                    }
                    val name = resolveChildName(uid)
                    val saved = PhotoStore.save(kindKey, System.currentTimeMillis(), name, jpeg)
                    if (saved != null) R.string.photo_saved_to_gallery
                    else R.string.photo_save_failed
                } else {
                    R.string.photo_capture_failed
                }
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        Ui.message(findViewById(R.id.viewerRoot), messageRes)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        Ui.message(findViewById(R.id.viewerRoot), R.string.photo_capture_failed)
                    }
                }
            } finally {
                captureBusy = false
            }
        }
    }

    /** ارسال درخواست به گوشی فرزند برای فعال‌سازی اشتراک زندهٔ صفحه (اعلان روی گوشی فرزند) */
    private fun requestShareFromChild() {
        val uid = ShareUid.normalize(inputUid.text?.toString().orEmpty())
        if (!ShareUid.isValid(uid)) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_invalid_address)
            return
        }
        val user = inputUser.text?.toString().orEmpty().trim()
        if (user.isEmpty()) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_credentials_required)
            return
        }
        Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_request_sent)
        sendRequest(uid, user)
    }

    private fun sendRequest(uid: String, user: String) {
        val pass = inputPass.text?.toString().orEmpty()
        lifecycleScope.launch(Dispatchers.IO) {
            var host: String? = null
            if (pass.isNotEmpty()) {
                host = try {
                    P2PClient.discover(uid, user, pass, attempts = 1)?.host
                } catch (e: Exception) {
                    null
                }
            }
            val ok = try {
                // ابتدا ارسال مستقیم به گوشی کشف‌شده (مطمئن روی شبکه‌هایی که Broadcast را محدود می‌کنند)
                if (host != null && P2PClient.sendShareRequest(uid, user, host)) {
                    true
                } else {
                    P2PClient.sendShareRequest(uid, user)
                }
            } catch (e: Exception) {
                false
            }
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                if (!ok) {
                    Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_request_failed)
                } else if (viewJob?.isActive != true) {
                    // شروع جست‌وجو برای اتصال به‌محض فعال شدن اشتراک روی گوشی فرزند
                    toggleConnect()
                }
            }
        }
    }

    /** نمایش گزارش عملکرد گوشی فرزند روی گوشی والدین با استفاده از همان اتصال برقرارشده */
    private fun openChildReport() {
        val ep = currentEndpoint
        if (ep == null) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_connect_first)
            return
        }
        val uid = ShareUid.normalize(inputUid.text?.toString().orEmpty())
        if (!ShareUid.isValid(uid)) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_invalid_address)
            return
        }
        val user = inputUser.text?.toString().orEmpty().trim()
        val pass = inputPass.text?.toString().orEmpty()
        if (user.isEmpty() || pass.isEmpty()) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_credentials_required)
            return
        }
        val id = childProfileId ?: settings.childProfiles().firstOrNull { it.uid == uid }?.id
        val intent = android.content.Intent(this, ParentReportsActivity::class.java).apply {
            putExtra(ParentReportsActivity.EXTRA_HOST, ep.host)
            putExtra(ParentReportsActivity.EXTRA_PORT, ep.port)
            putExtra(ParentReportsActivity.EXTRA_UID, uid)
            putExtra(ParentReportsActivity.EXTRA_USER, user)
            putExtra(ParentReportsActivity.EXTRA_PASS, pass)
            putExtra(ParentReportsActivity.EXTRA_CHILD_NAME, resolveChildName(uid))
            if (id != null) putExtra(ParentReportsActivity.EXTRA_CHILD_ID, id)
        }
        startActivity(intent)
    }

    // ---------- شنیدن زندهٔ صدای محیط گوشی فرزند (فقط در حین اشتراک زنده، بدون ذخیره) ----------

    private fun toggleLiveAudio() {
        if (audioJob?.isActive == true) {
            stopLiveAudio()
            Ui.message(findViewById(R.id.viewerRoot), R.string.audio_stopped)
            return
        }
        val ep = currentEndpoint
        if (ep == null) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_connect_first)
            return
        }
        val uid = ShareUid.normalize(inputUid.text?.toString().orEmpty())
        if (!ShareUid.isValid(uid)) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_invalid_address)
            return
        }
        val user = inputUser.text?.toString().orEmpty().trim()
        val pass = inputPass.text?.toString().orEmpty()
        if (user.isEmpty() || pass.isEmpty()) {
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_credentials_required)
            return
        }
        audioPlaying = true
        btnLiveAudio.text = getString(R.string.viewer_stop_audio)
        Ui.message(findViewById(R.id.viewerRoot), R.string.audio_listening)
        audioJob = lifecycleScope.launch(Dispatchers.IO) {
            streamAudio(ep, uid, user, pass)
        }
    }

    private fun stopLiveAudio() {
        audioPlaying = false
        try {
            audioConn?.disconnect()
        } catch (e: Exception) {
            // نادیده
        }
        audioConn = null
        audioJob?.cancel()
        audioJob = null
        if (::btnLiveAudio.isInitialized) {
            btnLiveAudio.text = getString(R.string.viewer_listen_audio)
        }
    }

    private suspend fun streamAudio(ep: Endpoint, uid: String, user: String, pass: String) {
        val key = AudioCrypto.deriveKey(user, pass, uid)
        var conn: HttpURLConnection? = null
        var track: AudioTrack? = null
        var failed = false
        try {
            val auth = "Basic " + Base64.encodeToString(
                "$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP
            )
            val c = (URL("http://${ep.host}:${ep.port}/audio/stream").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 8000
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            audioConn = c
            if (c.responseCode != HttpURLConnection.HTTP_OK) {
                failed = true
                return
            }
            val input = c.inputStream
            val minBuf = AudioTrack.getMinBufferSize(
                AudioCrypto.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AudioCrypto.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, AudioCrypto.CHUNK_SIZE * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = t
            t.play()
            val encBuf = ByteArray(AudioCrypto.ENCRYPTED_CHUNK_SIZE)
            while (audioPlaying && !Thread.currentThread().isInterrupted) {
                if (!readFully(input, encBuf)) break
                val pcm = AudioCrypto.decryptChunk(key, encBuf) ?: break
                t.write(pcm, 0, pcm.size)
            }
        } catch (e: Exception) {
            if (audioPlaying) failed = true
        } finally {
            audioConn = null
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                track?.pause()
                track?.flush()
                track?.stop()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                track?.release()
            } catch (e: Exception) {
                // نادیده
            }
            val wasPlaying = audioPlaying
            audioPlaying = false
            audioJob = null
            withContext(Dispatchers.Main) {
                if (!isFinishing && !isDestroyed) {
                    btnLiveAudio.text = getString(R.string.viewer_listen_audio)
                    if (wasPlaying && failed) {
                        Ui.message(findViewById(R.id.viewerRoot), R.string.audio_failed)
                    }
                }
            }
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }

    /** اعمال تنظیمات ذخیره‌شدهٔ والدین برای این فرزند در اولین اتصال P2P */
    private fun pushPendingConfig() {
        if (configPushed) return
        val id = childProfileId ?: return
        val child = settings.childProfiles().firstOrNull { it.id == id } ?: return
        configPushed = true
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                ChildConfigSync.pushIfConfigured(settings, child, attempts = 1)
            } catch (e: Exception) {
                // اتصال بعدی دوباره تلاش می‌کند
            }
        }
    }

    /** دریافت دوره‌ای اسکرین‌شات‌های خودکار گوشی فرزند در حین اتصال زنده */
    private fun maybeSyncAutoShots(ep: Endpoint, uid: String, user: String, pass: String) {
        val now = System.currentTimeMillis()
        if (autoSyncBusy || now - lastAutoSyncAt < 15_000L) return
        autoSyncBusy = true
        lastAutoSyncAt = now
        val name = resolveChildName(uid)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val count = AutoShotSync.fetchPending(
                    P2PClient.Endpoint(ep.host, ep.port), uid, user, pass, name
                )
                if (count > 0) {
                    withContext(Dispatchers.Main) {
                        if (!isFinishing && !isDestroyed) {
                            Ui.message(
                                findViewById(R.id.viewerRoot),
                                getString(
                                    R.string.auto_shots_synced,
                                    PersianDigits.of(count)
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                // اتصال بعدی دوباره تلاش می‌کند
            } finally {
                autoSyncBusy = false
            }
        }
    }

    private fun resolveChildName(uid: String): String {
        if (childName.isNotEmpty()) return childName
        return settings.childProfiles().firstOrNull { it.uid == uid }?.name
            ?: getString(R.string.photo_default_child_name)
    }

    private fun fetchBytes(url: String, auth: String, readTimeoutMs: Int): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            if (c.responseCode == HttpURLConnection.HTTP_OK) {
                c.inputStream.use { it.readBytes() }
            } else null
        } catch (e: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }

    /**
     * پشتیبانی اختیاری از نشانی مستقیم (مثل «192.168.1.20:8089») برای شبکه‌هایی
     * که UDP Broadcast در آن‌ها مسدود است. ورودی UID معتبر هرگز به این مسیر نمی‌رود.
     */
    private fun parseDirectEndpoint(raw: String): Endpoint? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        val hasScheme = s.startsWith("http://", ignoreCase = true) ||
            s.startsWith("https://", ignoreCase = true)
        if (s.startsWith("http://", ignoreCase = true)) s = s.substring(7)
        else if (s.startsWith("https://", ignoreCase = true)) s = s.substring(8)
        s = s.substringBefore('/')
        if (s.isEmpty()) return null
        val hasPort = s.contains(':')
        if (!hasPort) s = "$s:${ScreenShareService.DEFAULT_PORT}"
        val host = s.substringBefore(':')
        val portStr = s.substringAfter(':', "")
        if (host.isEmpty() || !host.matches(Regex("^[A-Za-z0-9.\\-]+$"))) return null
        // ورودی‌های صرفاً حرفی (مثل UID اشتباه) نشانی مستقیم محسوب نمی‌شوند
        if (!hasScheme && !hasPort && !host.contains('.')) return null
        val port = portStr.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return Endpoint(host, port)
    }

    private fun fetchFrame(
        url: String,
        auth: String,
        uid: String,
        user: String,
        pass: String
    ): FetchResult {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 5000
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            when (c.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val bytes = c.inputStream.use { it.readBytes() }
                    if (bytes.isEmpty()) {
                        FetchResult.Waiting
                    } else {
                        // سرور جدید فریم را با AES-GCM رمزگذاری می‌کند؛ برای سازگاری با
                        // سرور قدیمی، در صورت شکست رمزگشایی، JPEG خام امتحان می‌شود.
                        val frame = PhotoCrypto.decrypt(bytes, user, pass, uid) ?: bytes
                        if (frame.isEmpty()) FetchResult.Waiting else FetchResult.Frame(frame)
                    }
                }
                HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN ->
                    FetchResult.Unauthorized
                503 -> FetchResult.Waiting
                else -> FetchResult.Error
            }
        } catch (e: Exception) {
            FetchResult.Error
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }
}
