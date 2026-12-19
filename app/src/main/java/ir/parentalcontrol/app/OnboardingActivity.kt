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
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.Permissions
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.BrowserAccessibilityService
import ir.parentalcontrol.monitor.MonitorService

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
        setContentView(R.layout.activity_onboarding)
        settings = SettingsStore(this)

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
        findViewById<Button>(R.id.btnParentViewer).setOnClickListener {
            startActivity(
                Intent(this, ir.parentalcontrol.app.screen.ParentViewerActivity::class.java)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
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
        MonitorService.start(this)
        // راه‌اندازی از طریق intent لانچر تا با activity-alias (نام آیکون) هم کار کند
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        startActivity(launch ?: Intent(this, MainActivity::class.java))
        finish()
    }
}
