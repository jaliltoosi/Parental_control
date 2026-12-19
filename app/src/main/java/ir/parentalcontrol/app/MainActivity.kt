package ir.parentalcontrol.app

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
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
        ParentalGate.onUnlock = { runOnUiThread { refreshDisplayName() } }
        refreshDisplayName()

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
        // با هر بار باز شدن برنامه از پس‌زمینه: ورود والدین الزامی است
        ParentalAuth.GateGuard.enforce(this)
        refreshDisplayName()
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
        try {
            setTaskDescription(ActivityManager.TaskDescription(name))
        } catch (e: Exception) {
            // در برخی رام‌ها ممکن است در دسترس نباشد
        }
    }
}
