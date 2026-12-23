package ir.parentalcontrol.app.screen

import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.switchmaterial.SwitchMaterial
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.KnownPackages
import ir.parentalcontrol.core.store.ChildConfig
import ir.parentalcontrol.core.store.ChildProfile
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.util.DomainUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * تنظیمات اختصاصی هر فرزند در نقش والدین (پشت قفل والدین):
 * سایت‌های نامناسب (فقط هشدار)، شبکه‌های اجتماعی تحت پایش و تنظیمات عمومی.
 * ذخیره روی گوشی والدین انجام می‌شود و از طریق P2P رمزگذاری‌شده روی گوشی فرزند اعمال می‌گردد.
 */
class ChildConfigActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CHILD_ID = "child_id"
    }

    private lateinit var settings: SettingsStore
    private lateinit var child: ChildProfile
    private val socialBoxes = LinkedHashMap<String, CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_child_config)
        settings = SettingsStore(this)
        val childId = intent.getStringExtra(EXTRA_CHILD_ID)
        val found = childId?.let { id -> settings.childProfiles().firstOrNull { it.id == id } }
        if (found == null) {
            Ui.message(findViewById(R.id.childConfigRoot), R.string.child_config_child_not_found)
            finish()
            return
        }
        child = found
        findViewById<Button>(R.id.btnConfigBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.txtConfigChildName).text =
            getString(R.string.child_config_header, child.name)

        val config = settings.childConfig(child.id)
        findViewById<EditText>(R.id.inputChildScreenLimit)
            .setText(PersianDigits.of(config.screenLimitMin))
        findViewById<EditText>(R.id.inputChildSocialLimit)
            .setText(PersianDigits.of(config.socialLimitMin))
        findViewById<SwitchMaterial>(R.id.switchChildBlockCategories).isChecked =
            config.blockCategories
        findViewById<SwitchMaterial>(R.id.switchChildMonitoring).isChecked =
            config.monitoringEnabled
        findViewById<EditText>(R.id.inputChildBlocklist).setText(
            config.blocklist.sorted().joinToString("\n")
        )

        renderSocialPackages(config.socialPackages)

        findViewById<Button>(R.id.btnSaveChildConfig).setOnClickListener { saveConfig() }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtConfigAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
    }

    private fun renderSocialPackages(selected: Set<String>) {
        val container = findViewById<LinearLayout>(R.id.containerChildSocial)
        container.removeAllViews()
        val labels = LinkedHashMap<String, String>()
        KnownPackages.socialCatalog.forEach { (pkg, label) -> labels[pkg] = label }
        // بسته‌های ذخیره‌شده که در کاتالوگ نیستند هم نمایش داده می‌شوند
        selected.forEach { pkg -> if (!labels.containsKey(pkg)) labels[pkg] = pkg }
        labels.forEach { (pkg, label) ->
            val cb = CheckBox(this).apply {
                text = label
                textSize = 13f
                isChecked = pkg in selected
                setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            }
            socialBoxes[pkg] = cb
            container.addView(cb)
        }
    }

    private fun saveConfig() {
        val screen = PersianDigits.toAscii(
            findViewById<EditText>(R.id.inputChildScreenLimit).text.toString()
        ).filter { it in '0'..'9' }.toIntOrNull() ?: settings.childConfig(child.id).screenLimitMin
        val social = PersianDigits.toAscii(
            findViewById<EditText>(R.id.inputChildSocialLimit).text.toString()
        ).filter { it in '0'..'9' }.toIntOrNull() ?: settings.childConfig(child.id).socialLimitMin
        val selectedPackages = socialBoxes.filterValues { it.isChecked }.keys.toSet()
        val blocklist = findViewById<EditText>(R.id.inputChildBlocklist).text.toString()
            .split('\n', ',', ' ', ';')
            .mapNotNull { DomainUtil.normalizeHost(it) }
            .toSet()
        val config = ChildConfig(
            screenLimitMin = screen.coerceIn(10, 24 * 60),
            socialLimitMin = social.coerceIn(5, 24 * 60),
            blockCategories = findViewById<SwitchMaterial>(R.id.switchChildBlockCategories).isChecked,
            monitoringEnabled = findViewById<SwitchMaterial>(R.id.switchChildMonitoring).isChecked,
            socialPackages = selectedPackages,
            blocklist = blocklist
        )
        settings.saveChildConfig(child.id, config)
        val root = findViewById<android.view.View>(R.id.childConfigRoot)
        val status = findViewById<TextView>(R.id.txtChildConfigStatus)
        status.text = getString(R.string.child_config_saving)
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    ChildConfigSync.push(child, config, attempts = 2)
                } catch (e: Exception) {
                    false
                }
            }
            if (isFinishing || isDestroyed) return@launch
            val msg = if (ok) R.string.child_config_applied else R.string.child_config_pending
            status.text = getString(msg)
            Ui.message(root, msg)
        }
    }
}
