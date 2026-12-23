package ir.parentalcontrol.app

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ir.parentalcontrol.app.screen.ParentHomeActivity
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.monitor.MonitorScheduler

/**
 * انتخاب نقش گوشی در اولین اجرای برنامه (فقط یک‌بار):
 *  - فرزند: ادامه به آشناسازی و فعال‌سازی پایش/کنترل‌ها روی همین گوشی
 *  - والدین: بدون هیچ پایشی روی این گوشی؛ فقط مدیریت فرزندان، مشاهدهٔ صفحه، عکس و گالری
 */
class RoleSelectionActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_role_selection)
        findViewById<Button>(R.id.btnRoleBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnRoleChild).setOnClickListener {
            choose(SettingsStore.ROLE_CHILD)
        }
        findViewById<Button>(R.id.btnRoleParent).setOnClickListener {
            choose(SettingsStore.ROLE_PARENT)
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtRoleAppName).text = displayAppName()
    }

    private fun choose(role: String) {
        val settings = SettingsStore(this)
        // برای گوشی والدین (که آشناسازی پایش ندارد) رمز والدین تعیین می‌شود تا
        // تغییر نقش در آینده فقط با وارد کردن رمز ممکن باشد.
        if (role == SettingsStore.ROLE_PARENT && !settings.hasPin()) {
            ParentalAuth.showSetPin(this, settings) { ok ->
                if (ok && !isFinishing && !isDestroyed) finishChoice(role)
            }
            return
        }
        finishChoice(role)
    }

    private fun finishChoice(role: String) {
        val settings = SettingsStore(this)
        settings.deviceRole = role
        if (role == SettingsStore.ROLE_PARENT) {
            // روی گوشی والدین هیچ پایشی نباید اجرا شود
            MonitorScheduler.stop(this)
            startActivity(Intent(this, ParentHomeActivity::class.java))
        } else {
            val target = if (settings.onboardingDone) {
                MainActivity::class.java
            } else {
                OnboardingActivity::class.java
            }
            startActivity(Intent(this, target))
        }
        finish()
    }
}
