package ir.parentalcontrol.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.util.Permissions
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
                Toast.makeText(this, R.string.status_granted, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.btnPin).setOnClickListener {
            ParentalAuth.showSetPin(this, settings) { refresh() }
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startMonitoring() }
    }

    override fun onResume() {
        super.onResume()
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
            Toast.makeText(this, R.string.onboard_requires_usage, Toast.LENGTH_LONG).show()
            return
        }
        if (!settings.hasPin()) {
            Toast.makeText(this, R.string.onboard_requires_pin, Toast.LENGTH_LONG).show()
            return
        }
        settings.onboardingDone = true
        settings.monitoringEnabled = true
        ParentalGate.unlock()
        MonitorService.start(this)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
