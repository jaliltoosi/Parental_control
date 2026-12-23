package ir.parentalcontrol.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.LauncherName
import ir.parentalcontrol.app.util.Permissions
import ir.parentalcontrol.app.util.SecretEntry
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.BrowserAccessibilityService
import ir.parentalcontrol.monitor.MonitorScheduler

/**
 * آشناسازی شفاف: توضیح دقیق داده‌های ثبت‌شده/ثبت‌نشده + دریافت مجوزها + رمز والدین.
 * بدون فعال‌سازی شفاف، پایش آغاز نمی‌شود.
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var settings: SettingsStore

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // گوشی والدین هرگز نباید وارد آشناسازی و پایش شود
        if (SettingsStore(this).isParentRole) {
            startActivity(Intent(this, ir.parentalcontrol.app.screen.ParentHomeActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_onboarding)
        settings = SettingsStore(this)
        findViewById<Button>(R.id.btnOnboardingBack).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnUsage).setOnClickListener {
            Permissions.openUsageSettings(this)
        }
        findViewById<Button>(R.id.btnA11y).setOnClickListener {
            Permissions.openAccessibilitySettings(this)
        }
        findViewById<Button>(R.id.btnNotif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 &&
                !Permissions.hasNotificationPermission(this)
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Ui.message(this, R.string.status_granted)
            }
        }
        findViewById<Button>(R.id.btnPin).setOnClickListener {
            ParentalAuth.showSetPin(this, settings) { refresh() }
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startMonitoring() }
        findViewById<TextView>(R.id.txtHideIconHint).text =
            getString(R.string.onboard_hide_icon_hint, SecretEntry.DIAL_CODE, getString(R.string.app_name))
        findViewById<Button>(R.id.btnParentViewer).setOnClickListener {
            startActivity(
                Intent(this, ir.parentalcontrol.app.screen.ParentViewerActivity::class.java)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtOnboardingAppName).text = displayAppName()
        refresh()
    }

    private fun refresh() {
        findViewById<TextView>(R.id.txtUsageStatus).apply {
            text = getString(
                if (Permissions.hasUsageAccess(this@OnboardingActivity)) R.string.status_granted
                else R.string.status_missing
            )
        }
        findViewById<TextView>(R.id.txtNotifStatus).apply {
            text = getString(
                if (Permissions.hasNotificationPermission(this@OnboardingActivity)) R.string.status_granted
                else R.string.status_missing
            )
        }
        findViewById<TextView>(R.id.txtA11yStatus).apply {
            text = getString(
                if (BrowserAccessibilityService.isEnabled(this@OnboardingActivity)) R.string.status_granted
                else R.string.status_missing
            )
        }
        findViewById<TextView>(R.id.txtPinStatus).apply {
            text = getString(
                if (settings.hasPin()) R.string.status_granted else R.string.status_missing
            )
        }
    }

    private fun startMonitoring() {
        if (!Permissions.hasUsageAccess(this)) {
            Ui.message(this, R.string.onboard_requires_usage)
            return
        }
        if (!settings.hasPin()) {
            Ui.message(this, R.string.onboard_requires_pin)
            return
        }
        settings.onboardingDone = true
        settings.monitoringEnabled = true
        ParentalGate.unlock()
        // حالت مخفی کامل (در صورت انتخاب) یا نمایش با نام پیش‌فرض؛ پیش از شروع سرویس
        // اعمال می‌شود تا اعلان دائمی از همان ابتدا با تنظیم درست ساخته شود.
        val hideIcon = findViewById<SwitchMaterial>(R.id.switchHideIcon).isChecked
        val launcherIndex = if (hideIcon) LauncherName.HIDDEN_INDEX else 0
        settings.launcherNameIndex = launcherIndex
        LauncherName.apply(this, launcherIndex)
        MonitorScheduler.sync(this)
        if (hideIcon) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.launcher_hidden_title)
                .setMessage(
                    getString(
                        R.string.launcher_hidden_message,
                        SecretEntry.DIAL_CODE,
                        getString(R.string.app_name)
                    )
                )
                .setPositiveButton(android.R.string.ok) { _, _ -> openMain() }
                .setCancelable(false)
                .show()
        } else {
            openMain()
        }
    }

    /** رفتن به صفحه اصلی با intent صریح (مستقل از آیکون لانچر) */
    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
