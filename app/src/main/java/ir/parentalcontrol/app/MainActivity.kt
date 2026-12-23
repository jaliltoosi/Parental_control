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
import ir.parentalcontrol.app.screen.ParentHomeActivity
import ir.parentalcontrol.app.screen.ScreenShareResume
import ir.parentalcontrol.app.ui.settings.SettingsFragment
import ir.parentalcontrol.app.util.LauncherName
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.MonitorScheduler

/** فعالیت اصلی: پیمایش بین چهار بخش داشبورد، گزارش‌ها، هشدارها و تنظیمات */
class MainActivity : AppCompatActivity() {

    companion object {
        /** اگر true باشد، حالت مخفی خاموش و آیکون برنامه دوباره نمایان می‌شود */
        const val EXTRA_REVEAL_ICON = "reveal_icon"
    }

    private var unlockPromptPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val settings = SettingsStore(this)
        // کد مخفی یا میان‌بر افزایش صدا (۳ بار): خروج از حالت مخفی و نمایش دوبارهٔ آیکون
        if (intent?.getBooleanExtra(EXTRA_REVEAL_ICON, false) == true) {
            val restore = if (settings.isHiddenMode) {
                settings.launcherVisibleIndex.coerceIn(0, 4)
            } else {
                settings.launcherNameIndex.coerceIn(0, 4)
            }
            settings.launcherNameIndex = restore
            LauncherName.apply(this, restore)
            intent.removeExtra(EXTRA_REVEAL_ICON)
        }
        // بار اول: انتخاب نقش گوشی (والدین / فرزند)
        if (!settings.hasRole) {
            startActivity(Intent(this, RoleSelectionActivity::class.java))
            finish()
            return
        }
        // گوشی والدین: هیچ پایشی روی آن انجام نمی‌شود؛ فقط صفحهٔ والدین
        if (settings.isParentRole) {
            startActivity(Intent(this, ParentHomeActivity::class.java))
            finish()
            return
        }
        if (!settings.onboardingDone) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        // اگر اشتراک زنده قبلاً روشن بوده (مثلاً پیش از به‌روزرسانی برنامه)، خودکار ادامه یابد
        ScreenShareResume.resumeIfNeeded(this)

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

        // کلید بازگشت: خروج بدون رمز؛ در باز شدن دوباره، ورود والدین دوباره الزامی است
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finishAndRemoveTask() }
        })

        // در نقش فرزند، بخش‌های نمایشی (داشبورد/گزارش‌ها/هشدارها) حذف شده‌اند و
        // مشاهدهٔ گزارش‌ها فقط از طریق نقش والدین (با رمز) انجام می‌شود.
        val bottom = findViewById<BottomNavigationView>(R.id.bottomNav)
        bottom.visibility = View.GONE
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.container, SettingsFragment())
                .commit()
        }

        // انتخاب خودکار بین سرویس پیش‌زمینه (نمایش عادی) و JobScheduler (حالت مخفی کامل)
        MonitorScheduler.sync(this)
    }

    override fun onResume() {
        super.onResume()
        refreshDisplayName()
        // همگام‌سازی حذف/نمایش کارت برنامه در «برنامه‌های اخیر» با حالت مخفی کامل
        LauncherName.syncRecents(this, SettingsStore(this).isHiddenMode)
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
     * برنامه را نمی‌بندد؛ خروج با کلید بازگشت بدون رمز انجام می‌شود و در
     * باز شدن دوباره، ورود والدین دوباره الزامی است.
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

    override fun onDestroy() {
        ParentalGate.onUnlock = null
        super.onDestroy()
    }

    /**
     * به‌روزرسانی نام نمایشی برنامه در نوار عنوان و نمای «برنامه‌های اخیر» (Recents).
     * نام دلخواه والد (تنظیمات ← نام نمایشی برنامه) در هر دو حالت قفل/باز اولویت دارد
     * و در نبود آن، «controller» نمایش داده می‌شود.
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
