package ir.parentalcontrol.app.screen

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.Permissions
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.PhotoMeta
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.ShareUid
import ir.parentalcontrol.monitor.AccessibilityScreenCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * صفحه «اشتراک زنده صفحه» روی گوشی تحت پایش.
 *
 * فقط والدین (پس از احراز هویت قفل والدین) می‌توانند آن را باز کنند؛ برای شروع ضبط،
 * تأیید صریح کاربر در پنجره سیستمی MediaProjection الزامی است.
 */
class ScreenShareActivity : AppCompatActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var txtStatus: TextView
    private lateinit var txtAddress: TextView
    private lateinit var btnToggle: Button
    private var awaitingCameraForShare = false
    private var awaitingMicForShare = false
    private var pendingLocalCapture: String? = null
    private var refreshJob: kotlinx.coroutines.Job? = null

    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (isFinishing || isDestroyed) return@registerForActivityResult
            val pending = pendingLocalCapture
            pendingLocalCapture = null
            if (!granted) {
                Ui.message(findViewById(R.id.shareRoot), R.string.perm_camera_denied)
            }
            if (awaitingCameraForShare) {
                // حتی اگر مجوز دوربین رد شد، اشتراک زندهٔ صفحه و دریافت گزارش‌ها باید کار کند
                awaitingCameraForShare = false
                if (!Permissions.hasMicPermission(this)) {
                    awaitingMicForShare = true
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    requestScreenCaptureConsent()
                }
            } else if (pending != null && granted) {
                performLocalCapture(pending)
            } else {
                refreshUi()
            }
        }

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (isFinishing || isDestroyed) return@registerForActivityResult
            if (!granted) {
                Ui.message(findViewById(R.id.shareRoot), R.string.perm_mic_denied)
            }
            if (awaitingMicForShare) {
                // حتی اگر مجوز میکروفون رد شد، اشتراک زندهٔ صفحه باید شروع شود
                awaitingMicForShare = false
                requestScreenCaptureConsent()
            }
        }

    private val captureConsent =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                try {
                    ScreenShareService.start(this, result.resultCode, result.data!!)
                    Ui.message(this, R.string.screen_share_starting)
                    // سرویس در پس‌زمینه سرور را راه می‌اندازد؛ کمی بعد وضعیت تازه می‌شود
                    lifecycleScope.launch {
                        delay(900)
                        val err = ScreenShareService.lastErrorRes
                        if (!ScreenShareService.running && err != 0) {
                            Ui.message(findViewById(R.id.shareRoot), err)
                        }
                        refreshUi()
                    }
                } catch (e: Exception) {
                    Ui.message(this, R.string.screen_share_failed)
                }
            } else {
                Ui.message(this, R.string.screen_share_denied)
            }
            refreshUi()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_screen_share)
        settings = SettingsStore(this)
        txtStatus = findViewById(R.id.txtShareStatus)
        txtAddress = findViewById(R.id.txtShareAddress)
        btnToggle = findViewById(R.id.btnToggleShare)
        findViewById<Button>(R.id.btnShareBack).setOnClickListener { finish() }
        btnToggle.setOnClickListener { toggle() }
        findViewById<Button>(R.id.btnLocalScreenshot).setOnClickListener {
            onLocalCaptureClicked("screen")
        }
        findViewById<Button>(R.id.btnLocalCameraFront).setOnClickListener {
            onLocalCaptureClicked("front")
        }
        findViewById<Button>(R.id.btnLocalCameraBack).setOnClickListener {
            onLocalCaptureClicked("back")
        }
        findViewById<Button>(R.id.btnOpenPhotoGallery).setOnClickListener {
            startActivity(Intent(this, PhotoGalleryActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtShareAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
        refreshUi()
        // سرویس اشتراک ممکن است خودکار (با درخواست والدین یا ادامهٔ قبلی) روشن شده باشد؛
        // وضعیت صفحه به‌صورت دوره‌ای تازه می‌شود تا دکمه و متن وضعیت هم‌گام بمانند.
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            while (true) {
                refreshUi()
                delay(1000)
            }
        }
    }

    override fun onPause() {
        refreshJob?.cancel()
        refreshJob = null
        super.onPause()
    }

    private fun toggle() {
        if (ScreenShareService.running) {
            ScreenShareService.stop(this)
            txtStatus.text = getString(R.string.screen_share_idle)
            lifecycleScope.launch {
                delay(400)
                refreshUi()
            }
            return
        }
        if (!settings.hasParentAccount()) {
            Ui.message(findViewById(R.id.shareRoot), R.string.parent_account_required)
            return
        }
        if (ScreenShareService.localIpv4() == null) {
            Ui.message(findViewById(R.id.shareRoot), R.string.screen_share_no_wifi)
            refreshUi()
            return
        }
        // برای عکس از راه دور و شنیدن زندهٔ صدا، مجوزهای دوربین و میکروفون پیش از شروع سرویس گرفته می‌شوند
        if (!Permissions.hasCameraPermission(this)) {
            awaitingCameraForShare = true
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        if (!Permissions.hasMicPermission(this)) {
            awaitingMicForShare = true
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        // اندروید ۱۱+ با سرویس دسترسی‌پذیری فعال: تصویر صفحه بدون پنجرهٔ تأیید
        // MediaProjection از سرویس دسترسی‌پذیری گرفته می‌شود.
        if (AccessibilityScreenCapture.isAvailable()) {
            ScreenShareService.startAccessibility(this)
            Ui.message(this, R.string.screen_share_starting_accessibility)
            lifecycleScope.launch {
                delay(900)
                val err = ScreenShareService.lastErrorRes
                if (!ScreenShareService.running && err != 0) {
                    Ui.message(findViewById(R.id.shareRoot), err)
                }
                refreshUi()
            }
            return
        }
        requestScreenCaptureConsent()
    }

    private fun requestScreenCaptureConsent() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mpm == null) {
            Ui.message(findViewById(R.id.shareRoot), R.string.screen_share_failed)
            return
        }
        try {
            captureConsent.launch(mpm.createScreenCaptureIntent())
        } catch (e: Exception) {
            Ui.message(findViewById(R.id.shareRoot), R.string.screen_share_failed)
        }
    }

    // ---------- عکس/اسکرین‌شات محلی (فقط والدین) ----------

    private fun onLocalCaptureClicked(kind: String) {
        if (isFinishing || isDestroyed) return
        if (kind == "screen") {
            if (!ScreenShareService.running) {
                Ui.message(findViewById(R.id.shareRoot), R.string.local_screenshot_needs_share)
                return
            }
            performLocalCapture(kind)
            return
        }
        if (!Permissions.hasCameraPermission(this)) {
            pendingLocalCapture = kind
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        performLocalCapture(kind)
    }

    private fun performLocalCapture(kind: String) {
        lifecycleScope.launch {
            Ui.message(findViewById(R.id.shareRoot), R.string.photo_capturing_local)
            val jpeg = withContext(Dispatchers.IO) {
                when (kind) {
                    "screen" -> ScreenShareService.latestFrame()
                    "front" -> CameraCapture.capture(applicationContext, true)
                    else -> CameraCapture.capture(applicationContext, false)
                }
            }
            if (jpeg == null || jpeg.isEmpty()) {
                if (!isFinishing && !isDestroyed) {
                    Ui.message(findViewById(R.id.shareRoot), R.string.photo_capture_failed)
                }
                return@launch
            }
            val kindKey = when (kind) {
                "screen" -> PhotoMeta.KIND_SCREENSHOT
                "front" -> PhotoMeta.KIND_CAMERA_FRONT
                else -> PhotoMeta.KIND_CAMERA_BACK
            }
            val childName = getString(R.string.local_photo_child_name)
            val saved = withContext(Dispatchers.IO) {
                PhotoStore.save(kindKey, System.currentTimeMillis(), childName, jpeg)
            }
            if (!isFinishing && !isDestroyed) {
                Ui.message(
                    findViewById(R.id.shareRoot),
                    if (saved != null) R.string.photo_saved_to_gallery else R.string.photo_save_failed
                )
            }
        }
    }

    private fun refreshUi() {
        if (isFinishing || isDestroyed) return
        val active = ScreenShareService.running
        val hasAccount = settings.hasParentAccount()
        val errorRes = ScreenShareService.lastErrorRes
        txtStatus.text = getString(
            when {
                active -> R.string.screen_share_active
                !hasAccount -> R.string.parent_account_required
                errorRes != 0 -> errorRes
                else -> R.string.screen_share_idle
            }
        )
        // شناسه اتصال (UID) ثابت این گوشی؛ والدین فقط همین UID را وارد می‌کنند
        txtAddress.text = getString(
            R.string.screen_share_address,
            ShareUid.format(settings.shareUid)
        )
        btnToggle.text = getString(
            if (active) R.string.screen_share_stop else R.string.screen_share_start
        )
        btnToggle.isEnabled = active || hasAccount
        val interval = settings.autoScreenshotIntervalMin
        findViewById<TextView>(R.id.txtAutoShotStatus)?.text = if (interval <= 0) {
            getString(R.string.auto_shot_status_off)
        } else {
            getString(
                R.string.auto_shot_status_on,
                "${ir.parentalcontrol.core.time.PersianDigits.of(interval)} دقیقه"
            )
        }
    }
}
