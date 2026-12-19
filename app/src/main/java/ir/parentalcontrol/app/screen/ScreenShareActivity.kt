package ir.parentalcontrol.app.screen

import android.app.Activity
import android.content.Context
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
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.ShareUid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtShareAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
        refreshUi()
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
    }
}
