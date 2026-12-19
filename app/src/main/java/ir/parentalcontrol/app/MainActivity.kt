package ir.parentalcontrol.app

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.appbar.MaterialToolbar
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.ui.alerts.AlertsFragment
import ir.parentalcontrol.app.ui.dashboard.DashboardFragment
import ir.parentalcontrol.app.ui.reports.ReportsFragment
import ir.parentalcontrol.app.ui.settings.SettingsFragment
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.MonitorService

/** فعالیت اصلی: پیمایش بین چهار بخش داشبورد، گزارش‌ها، هشدارها و تنظیمات */
class MainActivity : AppCompatActivity() {

    private var unlockPromptPending = false
    private var exitPromptPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val settings = SettingsStore(this)
        if (!settings.onboardingDone) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById(R.id.toolbar))

        // عنوان: نام نمایشی دلخواه والد (در صورت تعیین) در همه حالات نمایش داده می‌شود
        ParentalGate.onUnlock = {
            runOnUiThread {
                refreshDisplayName()
                applyGateVisibility()
                (supportFragmentManager.findFragmentById(R.id.container) as? SettingsFragment)
                    ?.refreshGateState()
            }
        }
        refreshDisplayName()
        applyGateVisibility()

        findViewById<Button>(R.id.btnMainUnlock).setOnClickListener { promptUnlock() }

        // کلید بازگشت: برای بستن برنامه رمز والدین (بدون بیومتریک) الزامی است
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { requestExitWithPin() }
        })

        val bottom = findViewById<BottomNavigationView>(R.id.bottomNav)
        bottom.setOnItemSelectedListener { item ->
            val fragment: Fragment = when (item.itemId) {
                R.id.nav_dashboard -> DashboardFragment()
                R.id.nav_reports -> ReportsFragment()
                R.id.nav_alerts -> AlertsFragment()
                else -> SettingsFragment()
            }
            supportFragmentManager.beginTransaction()
                .replace(R.id.container, fragment)
                .commit()
            true
        }

        if (savedInstanceState == null) {
            bottom.selectedItemId = R.id.nav_dashboard
        }

        if (settings.monitoringEnabled) {
            MonitorService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDisplayName()
        // محتوا تا پایان احراز هویت پنهان است تا چیزی از گزارش‌ها دیده نشود
        applyGateVisibility()
        // با هر بار باز شدن برنامه (اجرای مجدد یا بازگشت از پس‌زمینه): ورود والدین الزامی است
        if (isLocked()) promptUnlock()
    }

    private fun isLocked(): Boolean {
        val settings = SettingsStore(this)
        return settings.onboardingDone && settings.hasPin() && !ParentalGate.isUnlocked()
    }

    /**
     * نمایش/پنهان‌سازی محتوای اصلی و پوشش قفل.
     * در حالت قفل فقط پوشش «برنامه قفل است» دیده می‌شود و انصراف از دیالوگ،
     * برنامه را نمی‌بندد؛ برای خروج باید رمز والدین وارد شود.
     */
    private fun applyGateVisibility() {
        val locked = isLocked()
        findViewById<View>(R.id.mainContent)?.visibility =
            if (locked) View.INVISIBLE else View.VISIBLE
        findViewById<View>(R.id.lockOverlay)?.visibility =
            if (locked) View.VISIBLE else View.GONE
    }

    /** درخواست ورود والدین برای باز کردن قفل (رمز یا بیومتریک) */
    private fun promptUnlock() {
        if (unlockPromptPending) return
        val settings = SettingsStore(this)
        if (!settings.onboardingDone || !settings.hasPin()) return
        if (ParentalGate.isUnlocked()) {
            applyGateVisibility()
            return
        }
        unlockPromptPending = true
        ParentalAuth.authenticate(this, settings) { ok ->
            unlockPromptPending = false
            applyGateVisibility()
            if (ok) refreshDisplayName()
        }
    }

    /** بستن برنامه فقط با رمز عبور والدین (بدون بیومتریک) */
    private fun requestExitWithPin() {
        if (exitPromptPending) return
        val settings = SettingsStore(this)
        if (!settings.hasPin()) {
            finishAndRemoveTask()
            return
        }
        exitPromptPending = true
        ParentalAuth.authenticateWithPin(this, settings, R.string.auth_exit_title) { ok ->
            exitPromptPending = false
            if (ok) finishAndRemoveTask()
        }
    }

    override fun onDestroy() {
        ParentalGate.onUnlock = null
        super.onDestroy()
    }

    /**
     * به‌روزرسانی نام نمایشی برنامه در نوار عنوان و نمای «برنامه‌های اخیر» (Recents).
     * نام دلخواه والد (تنظیمات ← نام نمایشی برنامه) در هر دو حالت قفل/باز اولویت دارد
     * و در نبود آن، «برنامه کنترل والدین» نمایش داده می‌شود.
     */
    fun refreshDisplayName() {
        val name = SettingsStore(this).displayNameOrDefault(
            getString(R.string.app_display_name)
        )
        findViewById<MaterialToolbar>(R.id.toolbar)?.title = name
        findViewById<TextView>(R.id.txtLockAppName)?.text = name
        try {
            setTaskDescription(ActivityManager.TaskDescription(name))
        } catch (e: Exception) {
            // در برخی رام‌ها ممکن است در دسترس نباشد
        }
    }
}
