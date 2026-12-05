package ir.parentalcontrol.app.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.switchmaterial.SwitchMaterial
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.ui.guide.GuideActivity
import ir.parentalcontrol.app.util.Permissions
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.monitor.MonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** تنظیمات والدین — پشت قفل رمز/بیومتریک */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var settings: SettingsStore

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        settings = SettingsStore(requireContext())

        view.findViewById<Button>(R.id.btnUnlock).setOnClickListener {
            ParentalAuth.authenticate(requireActivity(), settings) { ok ->
                if (ok) showContent()
            }
        }

        if (ParentalGate.isUnlocked()) showContent() else showLocked()
    }

    private fun showLocked() {
        val v = view ?: return
        v.findViewById<View>(R.id.lockPanel).visibility = View.VISIBLE
        v.findViewById<View>(R.id.settingsContent).visibility = View.GONE
    }

    private fun showContent() {
        val v = view ?: return
        v.findViewById<View>(R.id.lockPanel).visibility = View.GONE
        v.findViewById<View>(R.id.settingsContent).visibility = View.VISIBLE
        bind()
    }

    private fun bind() {
        val v = view ?: return

        // سرویس پایش
        v.findViewById<SwitchMaterial>(R.id.switchMonitoring).apply {
            isChecked = settings.monitoringEnabled
            setOnCheckedChangeListener { _, checked ->
                settings.monitoringEnabled = checked
                if (checked) MonitorService.start(requireContext())
                else MonitorService.stop(requireContext())
            }
        }

        // محدودیت‌ها
        v.findViewById<EditText>(R.id.inputScreenLimit)
            .setText(PersianDigits.of(settings.screenDailyLimitMin))
        v.findViewById<EditText>(R.id.inputSocialLimit)
            .setText(PersianDigits.of(settings.socialDailyLimitMin))

        v.findViewById<Button>(R.id.btnSaveLimits).setOnClickListener {
            val screen = v.findViewById<EditText>(R.id.inputScreenLimit).text.toString().filter { it.isDigit() }
            val social = v.findViewById<EditText>(R.id.inputSocialLimit).text.toString().filter { it.isDigit() }
            if (screen.isNotEmpty()) settings.screenDailyLimitMin = screen.toInt()
            if (social.isNotEmpty()) settings.socialDailyLimitMin = social.toInt()
            Toast.makeText(context, R.string.saved, Toast.LENGTH_SHORT).show()
        }

        // برنامه‌های اجتماعی
        updateSocialLabel()
        v.findViewById<Button>(R.id.btnSocialPackages).setOnClickListener { editSocialPackages() }

        // فهرست مسدود
        updateBlocklistLabel()
        v.findViewById<Button>(R.id.btnBlocklist).setOnClickListener { editBlocklist() }

        v.findViewById<SwitchMaterial>(R.id.switchBlockCategories).apply {
            isChecked = settings.blockCategoriesEnabled
            setOnCheckedChangeListener { _, checked -> settings.blockCategoriesEnabled = checked }
        }

        v.findViewById<SwitchMaterial>(R.id.switchBiometric).apply {
            isChecked = settings.biometricEnabled
            setOnCheckedChangeListener { _, checked -> settings.biometricEnabled = checked }
        }

        v.findViewById<Button>(R.id.btnChangePin).setOnClickListener {
            ParentalAuth.authenticate(requireActivity(), settings) { ok ->
                if (ok) ParentalAuth.showSetPin(requireActivity(), settings) {
                    Toast.makeText(context, R.string.pin_set, Toast.LENGTH_SHORT).show()
                }
            }
        }

        v.findViewById<Button>(R.id.btnGuide).setOnClickListener {
            startActivity(Intent(requireContext(), GuideActivity::class.java))
        }

        v.findViewById<Button>(R.id.btnRecorder).setOnClickListener {
            startActivity(Intent(requireContext(), ir.parentalcontrol.app.recorder.RecorderActivity::class.java))
        }

        updateStorageLabel()
        v.findViewById<Button>(R.id.btnDeleteAll).setOnClickListener { confirmDeleteAll() }

        v.findViewById<TextView>(R.id.txtAbout).text =
            getString(R.string.about_text, versionName())
    }

    // ---------- برچسب‌ها ----------

    private fun updateSocialLabel() {
        val v = view ?: return
        v.findViewById<TextView>(R.id.txtSocialCount).text =
            getString(R.string.social_packages_desc, PersianDigits.of(settings.socialPackages.size))
        renderSocialTags()
    }

    /** نمایش برنامه‌های تحت پایش به‌صورت برچسب با امکان حذف یک‌کلیکی */
    private fun renderSocialTags() {
        val container = view?.findViewById<LinearLayout>(R.id.containerSocialTags) ?: return
        container.removeAllViews()
        val pm = requireContext().packageManager
        val selected = settings.socialPackages

        if (selected.isEmpty()) {
            container.addView(TextView(requireContext()).apply {
                text = getString(R.string.social_no_selection)
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                setPadding(0, 8, 0, 8)
            })
            return
        }

        selected.sortedBy { labelFor(pm, it) }.forEach { pkg ->
            val chip = com.google.android.material.chip.Chip(requireContext()).apply {
                text = labelFor(pm, pkg)
                isCloseIconVisible = true
                setOnCloseIconClickListener {
                    settings.setSocialPackages(settings.socialPackages - pkg)
                    updateSocialLabel()
                    Toast.makeText(context, R.string.social_removed, Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(chip)
        }
    }

    /** برچسب خوانا: اول کاتالوگ شبکه‌های اجتماعی، سپس نام برنامه از سیستم */
    private fun labelFor(pm: android.content.pm.PackageManager, pkg: String): String =
        ir.parentalcontrol.core.KnownPackages.socialLabel(pkg)
            ?: try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                pkg.substringAfterLast('.')
            }

    private fun updateBlocklistLabel() {
        view?.findViewById<TextView>(R.id.txtBlockCount)?.text =
            getString(R.string.blocklist_desc, PersianDigits.of(settings.blocklist.size))
    }

    private fun updateStorageLabel() {
        viewLifecycleOwner.lifecycleScope.launch {
            val kb = withContext(Dispatchers.IO) {
                ReportRepository.totalSizeBytes() / 1024
            }
            view?.findViewById<TextView>(R.id.txtStorageSize)?.text =
                getString(R.string.storage_size, PersianDigits.of(kb))
        }
    }

    private fun versionName(): String = try {
        requireContext().packageManager
            .getPackageInfo(requireContext().packageName, 0).versionName ?: "1.0.0"
    } catch (e: Exception) {
        "1.0.0"
    }

    // ---------- ویرایش برنامه‌های اجتماعی ----------

    /**
     * جدول افزودن: ابتدا شبکه‌های اجتماعی شناخته‌شده (کاتالوگ)، سپس بقیه برنامه‌های
     * نصب‌شده — هر برنامه‌ای را می‌توان به پایش اضافه کرد.
     */
    private fun editSocialPackages() {
        val pm = requireContext().packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installed = pm.queryIntentActivities(launchIntent, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .sortedWith(
                compareByDescending<String> { ir.parentalcontrol.core.KnownPackages.isSocialCatalog(it) }
                    .thenBy { labelFor(pm, it) }
            )

        if (installed.isEmpty()) {
            Toast.makeText(context, R.string.no_data, Toast.LENGTH_SHORT).show()
            return
        }

        val labels = installed.map { labelFor(pm, it) }.toTypedArray()
        val checked = BooleanArray(installed.size) { installed[it] in settings.socialPackages }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.social_pick_title)
            .setMultiChoiceItems(labels, checked) { _, i, isChecked -> checked[i] = isChecked }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val selected = installed.filterIndexed { i, _ -> checked[i] }.toSet()
                settings.setSocialPackages(selected)
                updateSocialLabel()
                Toast.makeText(context, R.string.saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- ویرایش فهرست مسدود ----------

    private fun editBlocklist() {
        val items = settings.blocklist.sorted().toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.blocklist)
            .setItems(items) { _, which ->
                confirmRemoveBlockItem(items[which])
            }
            .setPositiveButton(R.string.blocklist_dialog_title) { _, _ -> addBlockItem() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmRemoveBlockItem(item: String) {
        AlertDialog.Builder(requireContext())
            .setMessage(item)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings.setBlocklist(settings.blocklist - item)
                updateBlocklistLabel()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addBlockItem() {
        val input = EditText(requireContext()).apply {
            hint = getString(R.string.blocklist_add_hint)
            maxLines = 1
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.blocklist_dialog_title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text.toString().trim().lowercase().removePrefix("www.")
                if (value.contains('.')) {
                    settings.setBlocklist(settings.blocklist + value)
                    updateBlocklistLabel()
                    Toast.makeText(context, R.string.saved, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- حذف همه گزارش‌ها ----------

    private fun confirmDeleteAll() {
        ParentalAuth.authenticate(requireActivity(), settings) { ok ->
            if (!ok) return@authenticate
            AlertDialog.Builder(requireContext())
                .setMessage(R.string.delete_all_confirm)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val count = withContext(Dispatchers.IO) { ReportRepository.deleteAll() }
                        Toast.makeText(
                            context,
                            getString(R.string.deleted_all, PersianDigits.of(count)),
                            Toast.LENGTH_LONG
                        ).show()
                        updateStorageLabel()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }
}
