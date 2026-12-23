package ir.parentalcontrol.app.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.app.ui.SectionHelp
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.ui.guide.GuideActivity
import ir.parentalcontrol.app.screen.ParentHomeActivity
import ir.parentalcontrol.app.screen.ParentViewerActivity
import ir.parentalcontrol.app.screen.ScreenShareActivity
import ir.parentalcontrol.app.screen.ScreenShareService
import ir.parentalcontrol.app.util.LauncherName
import ir.parentalcontrol.app.util.Permissions
import ir.parentalcontrol.app.util.SecretEntry
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.ChildProfile
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.util.ShareUid
import ir.parentalcontrol.monitor.BrowserAccessibilityService
import ir.parentalcontrol.monitor.MonitorScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** تنظیمات والدین — پشت قفل رمز/بیومتریک */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var settings: SettingsStore

    /** صف دسترسی‌هایی که هنگام افزودن کنترل‌های جدید باید گرفته شوند */
    private val pendingAccess = java.util.ArrayDeque<SettingsAccess>()
    private var awaitingSettingsReturn = false

    /** وضعیت باز/بسته بودن دسته‌های تنظیمات (نمای جمع‌وجور برای گوشی فرزند) */
    private lateinit var categoryPrefs: SharedPreferences
    private val categoryContent = HashMap<Int, List<View>>()
    private val categoryHeaders = HashMap<Int, TextView>()
    private val categoryTitleRes = HashMap<Int, Int>()
    private val categoryExpanded = HashMap<Int, Boolean>()
    private val controlByViewId: Map<Int, SettingsControl> by lazy {
        SettingsControl.values().associateBy { controlViewId(it) }
    }

    /** درخواست مجوز اعلان‌ها (Android 13+) — باید قبل از ساخت فرگمنت ثبت شود */
    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionStatuses()
            processNextAccess()
        }

    /** درخواست مجوز میکروفون (فقط برای ضبط دستی و آشکار صدا) */
    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Ui.message(
                view,
                if (granted) R.string.perm_mic_granted else R.string.perm_mic_denied
            )
            refreshPermissionStatuses()
            processNextAccess()
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        settings = SettingsStore(requireContext())
        setupCollapsibleCategories(view)

        view.findViewById<Button>(R.id.btnSettingsBack).setOnClickListener {
            requireActivity().finish()
        }
        view.findViewById<Button>(R.id.btnUnlock).setOnClickListener {
            ParentalAuth.authenticate(requireActivity(), settings) { ok ->
                if (ok) showContent()
            }
        }

        if (ParentalGate.isUnlocked()) showContent() else showLocked()
    }

    private fun showLocked() {
        val v = view ?: return
        v.findViewById<TextView>(R.id.txtLockPanelName).text =
            requireContext().displayAppName()
        v.findViewById<View>(R.id.lockPanel).visibility = View.VISIBLE
        v.findViewById<View>(R.id.settingsContent).visibility = View.GONE
    }

    private fun showContent() {
        val v = view ?: return
        v.findViewById<View>(R.id.lockPanel).visibility = View.GONE
        v.findViewById<View>(R.id.settingsContent).visibility = View.VISIBLE
        bind()
    }

    override fun onResume() {
        super.onResume()
        // اگر قفل والدین پس از رفتن به پس‌زمینه بسته شده، محتوای تنظیمات دوباره پنهان می‌شود
        refreshGateState()
        // بازگشت از صفحه‌های مجوز اندروید → تازه‌سازی وضعیت‌ها
        refreshPermissionStatuses()
        // ادامهٔ گرفتن دسترسی‌های کنترل‌های تازه‌افزوده‌شده پس از بازگشت از صفحهٔ تنظیمات
        if (awaitingSettingsReturn) {
            awaitingSettingsReturn = false
            view?.post { processNextAccess() }
        }
    }

    /** پس از باز شدن قفل والدین (از دیالوگ اصلی برنامه) محتوای تنظیمات نمایش داده می‌شود */
    fun refreshGateState() {
        val v = view ?: return
        if (ParentalGate.isUnlocked()) {
            if (v.findViewById<View>(R.id.settingsContent).visibility != View.VISIBLE) showContent()
        } else {
            showLocked()
        }
    }

    private fun bind() {
        val v = view ?: return

        SectionHelp.bind(
            v,
            "settings_v2",
            R.string.help_settings_title,
            if (settings.isChildRole) R.string.help_settings_body_child
            else R.string.help_settings_body,
            defaultExpanded = false
        )

        // دسته‌بندی و مدیریت کنترل‌های تنظیمات
        v.findViewById<Button>(R.id.btnManageControls).setOnClickListener {
            showManageControlsDialog()
        }
        applyControlsVisibility()
        updateControlsSummary()

        // سرویس پایش
        v.findViewById<SwitchMaterial>(R.id.switchMonitoring).apply {
            isChecked = settings.monitoringEnabled
            setOnCheckedChangeListener { _, checked ->
                settings.monitoringEnabled = checked
                if (checked) MonitorScheduler.sync(requireContext())
                else MonitorScheduler.stop(requireContext())
            }
        }

        // نام برنامه (پنهان‌سازی نام اصلی)
        updateAppNameLabel()
        v.findViewById<Button>(R.id.btnChangeAppName).setOnClickListener { editAppName() }
        v.findViewById<Button>(R.id.btnLauncherName).setOnClickListener { pickLauncherName() }
        bindHiddenAppSwitch(v)
        v.findViewById<Button>(R.id.btnAddQuickTile).setOnClickListener { requestQuickTile() }
        v.findViewById<Button>(R.id.btnHiddenGuide).setOnClickListener { showHiddenGuideDialog() }

        // محدودیت‌ها
        v.findViewById<EditText>(R.id.inputScreenLimit)
            .setText(PersianDigits.of(settings.screenDailyLimitMin))
        v.findViewById<EditText>(R.id.inputSocialLimit)
            .setText(PersianDigits.of(settings.socialDailyLimitMin))

        v.findViewById<Button>(R.id.btnSaveLimits).setOnClickListener {
            // ارقام فارسی/عربی و انگلیسی هر دو پذیرفته می‌شوند
            val screen = PersianDigits.toAscii(
                v.findViewById<EditText>(R.id.inputScreenLimit).text.toString()
            ).filter { it in '0'..'9' }.toIntOrNull()
            val social = PersianDigits.toAscii(
                v.findViewById<EditText>(R.id.inputSocialLimit).text.toString()
            ).filter { it in '0'..'9' }.toIntOrNull()
            if (screen != null) settings.screenDailyLimitMin = screen
            if (social != null) settings.socialDailyLimitMin = social
            // مقادیر ذخیره‌شده (پس از اعمال سقف مجاز) دوباره نمایش داده می‌شوند
            v.findViewById<EditText>(R.id.inputScreenLimit)
                .setText(PersianDigits.of(settings.screenDailyLimitMin))
            v.findViewById<EditText>(R.id.inputSocialLimit)
                .setText(PersianDigits.of(settings.socialDailyLimitMin))
            Ui.message(view, R.string.saved)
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

        // مجوزها
        bindPermissionRows()

        v.findViewById<Button>(R.id.btnChangePin).setOnClickListener {
            ParentalAuth.authenticate(requireActivity(), settings) { ok ->
                if (ok) ParentalAuth.showSetPin(requireActivity(), settings) {
                    Ui.message(view, R.string.pin_set)
                }
            }
        }

        // تغییر نقش گوشی فقط با رمز والدین (بدون بیومتریک)
        v.findViewById<Button>(R.id.btnChangeRole).apply {
            text = getString(
                if (settings.isParentRole) R.string.btn_change_role_child
                else R.string.btn_change_role_parent
            )
            setOnClickListener { requestRoleChange() }
        }

        v.findViewById<Button>(R.id.btnChildReportView).setOnClickListener {
            startActivity(
                Intent(requireContext(), ir.parentalcontrol.app.screen.ParentReportsActivity::class.java)
            )
        }
        v.findViewById<Button>(R.id.btnGuide).setOnClickListener {
            startActivity(Intent(requireContext(), GuideActivity::class.java))
        }

        v.findViewById<Button>(R.id.btnRecorder).setOnClickListener {
            startActivity(Intent(requireContext(), ir.parentalcontrol.app.recorder.RecorderActivity::class.java))
        }

        // نمایش زنده صفحه: تعریف حساب والدین + UID یکتای این گوشی + اشتراک گوشی + فهرست فرزندان ذخیره‌شده
        updateParentAccountLabel()
        updateShareUidLabel()
        v.findViewById<Button>(R.id.btnCopyShareUid).setOnClickListener { copyShareUid() }
        v.findViewById<Button>(R.id.btnParentAccount).setOnClickListener { editParentAccount() }
        v.findViewById<Button>(R.id.btnScreenShare).setOnClickListener {
            startActivity(Intent(requireContext(), ScreenShareActivity::class.java))
        }
        v.findViewById<Button>(R.id.btnParentViewer).setOnClickListener {
            startActivity(Intent(requireContext(), ParentViewerActivity::class.java))
        }
        v.findViewById<Button>(R.id.btnAddChild).setOnClickListener { editChildProfile(null) }
        renderChildren()
        v.findViewById<Button>(R.id.btnPhotoGallery).setOnClickListener {
            startActivity(Intent(requireContext(), ir.parentalcontrol.app.screen.PhotoGalleryActivity::class.java))
        }
        updateAutoShotLabel()
        v.findViewById<Button>(R.id.btnAutoShotInterval).setOnClickListener {
            pickAutoShotInterval()
        }

        updateStorageLabel()
        v.findViewById<Button>(R.id.btnDeleteAll).setOnClickListener { confirmDeleteAll() }

        v.findViewById<TextView>(R.id.txtAbout).text =
            getString(
                R.string.about_text,
                settings.displayNameOrDefault(getString(R.string.app_display_name)),
                versionName()
            )
    }

    // ---------- دسته‌بندی و مدیریت کنترل‌های تنظیمات ----------

    /** کنترل‌های مربوط به والدین که در وضعیت فرزند نباید نمایش داده شوند */
    private fun isParentOnlyControl(control: SettingsControl): Boolean =
        control == SettingsControl.PARENT_VIEWER ||
            control == SettingsControl.CHILDREN ||
            control == SettingsControl.PHOTO_GALLERY

    private fun availableControls(): List<SettingsControl> =
        SettingsControl.values().filter { settings.isParentRole || !isParentOnlyControl(it) }

    private fun enabledControlIds(): Set<String> {
        val availableIds = availableControls().map { it.id }.toSet()
        if (!settings.hasSavedControls) return availableIds
        val saved = settings.enabledControls.filter { it in availableIds }.toSet()
        if (!settings.controlsMigratedV2) {
            // کنترل‌های جدید در نسخه‌های بعدی به‌طور پیش‌فرض به فهرست ذخیره‌شده اضافه می‌شوند
            val migrated = saved + SettingsControl.CHILD_REPORT.id
            settings.enabledControls = migrated
            settings.controlsMigratedV2 = true
            return migrated
        }
        return saved
    }

    private fun controlViewId(control: SettingsControl): Int = when (control) {
        SettingsControl.MONITORING -> R.id.ctrlMonitoring
        SettingsControl.HIDDEN -> R.id.ctrlHidden
        SettingsControl.LIMITS -> R.id.ctrlLimits
        SettingsControl.SOCIAL -> R.id.ctrlSocial
        SettingsControl.BLOCKLIST -> R.id.ctrlBlocklist
        SettingsControl.APP_NAME -> R.id.ctrlAppName
        SettingsControl.BIOMETRIC -> R.id.ctrlBiometric
        SettingsControl.CHANGE_PIN -> R.id.ctrlChangePin
        SettingsControl.CHANGE_ROLE -> R.id.ctrlChangeRole
        SettingsControl.PERM_USAGE -> R.id.ctrlPermUsage
        SettingsControl.PERM_NOTIFICATION -> R.id.ctrlPermNotification
        SettingsControl.PERM_ACCESSIBILITY -> R.id.ctrlPermAccessibility
        SettingsControl.PERM_MIC -> R.id.ctrlPermMic
        SettingsControl.PERM_BATTERY -> R.id.ctrlPermBattery
        SettingsControl.PARENT_ACCOUNT -> R.id.ctrlParentAccount
        SettingsControl.DEVICE_UID -> R.id.ctrlDeviceUid
        SettingsControl.SCREEN_SHARE -> R.id.ctrlScreenShare
        SettingsControl.PARENT_VIEWER -> R.id.ctrlParentViewer
        SettingsControl.CHILDREN -> R.id.ctrlChildren
        SettingsControl.PHOTO_GALLERY -> R.id.ctrlPhotoGallery
        SettingsControl.AUTO_SCREENSHOT -> R.id.ctrlAutoScreenshot
        SettingsControl.CHILD_REPORT -> R.id.ctrlChildReport
        SettingsControl.RECORDER -> R.id.ctrlRecorder
        SettingsControl.GUIDE -> R.id.ctrlGuide
        SettingsControl.STORAGE -> R.id.ctrlStorage
        SettingsControl.ABOUT -> R.id.ctrlAbout
    }

    private fun categoryViewId(category: SettingsCategory): Int = when (category) {
        SettingsCategory.MONITORING -> R.id.catMonitoring
        SettingsCategory.APPEARANCE -> R.id.catAppearance
        SettingsCategory.SECURITY -> R.id.catSecurity
        SettingsCategory.PERMISSIONS -> R.id.catPermissions
        SettingsCategory.LIVE_SCREEN -> R.id.catLive
        SettingsCategory.TOOLS_DATA -> R.id.catTools
    }

    /** آماده‌سازی دسته‌های تاشو (Accordion) برای نمای خلوت‌تر تنظیمات */
    private fun setupCollapsibleCategories(v: View) {
        if (categoryContent.isNotEmpty()) return
        categoryPrefs = requireContext()
            .getSharedPreferences("ui_settings_categories", Context.MODE_PRIVATE)
        val cats = listOf(
            R.id.catMonitoring to R.string.settings_cat_monitoring,
            R.id.catAppearance to R.string.settings_cat_appearance,
            R.id.catSecurity to R.string.settings_cat_security,
            R.id.catPermissions to R.string.settings_cat_permissions,
            R.id.catLive to R.string.settings_cat_live,
            R.id.catTools to R.string.settings_cat_tools
        )
        val dp = resources.displayMetrics.density
        cats.forEach { (catId, titleRes) ->
            val container = v.findViewById<ViewGroup>(catId) ?: return@forEach
            if (container.childCount < 2) return@forEach
            val header = container.getChildAt(0) as? TextView ?: return@forEach
            val content = (1 until container.childCount).map { container.getChildAt(it) }
            categoryContent[catId] = content
            categoryHeaders[catId] = header
            categoryTitleRes[catId] = titleRes
            categoryExpanded[catId] = categoryPrefs.getBoolean("cat_$catId", false)
            header.layoutParams = header.layoutParams.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
            }
            header.setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            header.isClickable = true
            header.setOnClickListener {
                val next = !(categoryExpanded[catId] ?: false)
                categoryExpanded[catId] = next
                categoryPrefs.edit().putBoolean("cat_$catId", next).apply()
                applyControlsVisibility()
            }
            updateCategoryHeader(catId)
        }
    }

    private fun updateCategoryHeader(catId: Int) {
        val header = categoryHeaders[catId] ?: return
        val titleRes = categoryTitleRes[catId] ?: return
        val expanded = categoryExpanded[catId] ?: false
        val title = getString(titleRes)
        header.text = title + "  " + if (expanded) "▲" else "▼"
        header.contentDescription = getString(
            if (expanded) R.string.category_collapse else R.string.category_expand,
            title
        )
    }

    /** نمایش/پنهان‌کردن کنترل‌ها و دسته‌ها بر اساس انتخاب والدین و وضعیت باز بودن دسته */
    private fun applyControlsVisibility() {
        val v = view ?: return
        val enabled = enabledControlIds()
        SettingsCategory.values().forEach { category ->
            val catId = categoryViewId(category)
            val anyEnabled = availableControls().any {
                it.category == category && it.id in enabled
            }
            val container = v.findViewById<View>(catId) ?: return@forEach
            container.visibility = if (anyEnabled) View.VISIBLE else View.GONE
            updateCategoryHeader(catId)
            val expanded = categoryExpanded[catId] ?: true
            val content = categoryContent[catId]
            if (content != null) {
                content.forEach { child ->
                    val control = controlByViewId[child.id]
                    child.visibility = when {
                        !expanded -> View.GONE
                        control != null -> if (control.id in enabled) View.VISIBLE else View.GONE
                        else -> View.VISIBLE
                    }
                }
            } else {
                availableControls()
                    .filter { it.category == category }
                    .forEach { control ->
                        v.findViewById<View>(controlViewId(control))?.visibility =
                            if (control.id in enabled) View.VISIBLE else View.GONE
                    }
            }
        }
    }

    private fun updateControlsSummary() {
        val enabled = enabledControlIds()
        val all = availableControls()
        val visibleCount = all.count { it.id in enabled }
        view?.findViewById<TextView>(R.id.txtControlsSummary)?.text =
            getString(
                R.string.controls_summary,
                PersianDigits.of(visibleCount),
                PersianDigits.of(all.size)
            )
    }

    /** دیالوگ افزودن/حذف کنترل‌ها؛ با افزودن کنترل‌های نیازمند مجوز، دسترسی آن‌ها درخواست می‌شود */
    private fun showManageControlsDialog() {
        val current = enabledControlIds()
        val selected = current.toMutableSet()
        val dialogView = layoutInflater.inflate(R.layout.dialog_manage_controls, null)
        val container = dialogView.findViewById<LinearLayout>(R.id.containerControls)
        val boxes = LinkedHashMap<SettingsControl, CheckBox>()
        val dp = resources.displayMetrics.density

        SettingsCategory.values().forEach { category ->
            val controls = availableControls().filter { it.category == category }
            if (controls.isEmpty()) return@forEach
            container.addView(TextView(requireContext()).apply {
                text = getString(category.titleRes)
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.primary))
                setPadding(0, (10 * dp).toInt(), 0, (2 * dp).toInt())
            })
            controls.forEach { control ->
                val label = if (control.accesses.isEmpty()) {
                    getString(control.labelRes)
                } else {
                    getString(
                        R.string.ctrl_needs_access,
                        getString(control.labelRes),
                        control.accesses.joinToString("، ") { getString(it.labelRes) }
                    )
                }
                val cb = CheckBox(requireContext()).apply {
                    text = label
                    textSize = 13f
                    isChecked = control.id in selected
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selected.add(control.id) else selected.remove(control.id)
                    }
                }
                boxes[control] = cb
                container.addView(cb)
            }
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.manage_controls_title)
            .setView(dialogView)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.btn_enable_all_controls, null)
            .show()

        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val newlyAdded = selected - current
            settings.enabledControls = selected
            settings.controlsMigratedV2 = true
            applyControlsVisibility()
            updateControlsSummary()
            refreshPermissionStatuses()
            dialog.dismiss()
            Ui.message(view, R.string.controls_saved)
            if (newlyAdded.isNotEmpty()) requestAccessForControls(newlyAdded)
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
            boxes.values.forEach { it.isChecked = true }
        }
    }

    /** افزودن دسترسی‌های لازم برای کنترل‌های تازه‌افزوده‌شده به صف */
    private fun requestAccessForControls(controlIds: Set<String>) {
        val accesses = LinkedHashSet<SettingsAccess>()
        controlIds.mapNotNull { SettingsControl.fromId(it) }
            .forEach { accesses.addAll(it.accesses) }
        pendingAccess.clear()
        pendingAccess.addAll(accesses)
        awaitingSettingsReturn = false
        processNextAccess()
    }

    /** گرفتن دسترسی‌های صف به‌ترتیب؛ صفحه‌های سیستمی یکی‌یکی باز می‌شوند و پس از بازگشت ادامه می‌یابد */
    private fun processNextAccess() {
        if (awaitingSettingsReturn || !isAdded) return
        val ctx = context ?: return
        while (true) {
            val access = pendingAccess.pollFirst() ?: return
            when (access) {
                SettingsAccess.USAGE -> if (!Permissions.hasUsageAccess(ctx)) {
                    Ui.message(view, R.string.access_opening_usage)
                    try {
                        awaitingSettingsReturn = true
                        Permissions.openUsageSettings(ctx)
                        return
                    } catch (e: Exception) {
                        awaitingSettingsReturn = false
                    }
                }
                SettingsAccess.ACCESSIBILITY -> if (!BrowserAccessibilityService.isEnabled(ctx)) {
                    Ui.message(view, R.string.access_opening_a11y)
                    try {
                        awaitingSettingsReturn = true
                        Permissions.openAccessibilitySettings(ctx)
                        return
                    } catch (e: Exception) {
                        awaitingSettingsReturn = false
                    }
                }
                SettingsAccess.BATTERY -> if (!Permissions.isIgnoringBatteryOptimizations(ctx)) {
                    Ui.message(view, R.string.access_opening_battery)
                    awaitingSettingsReturn = true
                    Permissions.openBatteryOptimizationSettings(ctx)
                    return
                }
                SettingsAccess.NOTIFICATION -> if (Build.VERSION.SDK_INT >= 33 &&
                    !Permissions.hasNotificationPermission(ctx)
                ) {
                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return
                }
                SettingsAccess.MIC -> if (!Permissions.hasMicPermission(ctx)) {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    return
                }
            }
        }
    }

    // ---------- فاصلهٔ اسکرین‌شات خودکار در حین اشتراک زنده ----------

    private val autoShotMinutes = intArrayOf(0, 1, 5, 15, 30, 60)
    private val autoShotLabelRes = intArrayOf(
        R.string.auto_shot_interval_off,
        R.string.auto_shot_interval_1,
        R.string.auto_shot_interval_5,
        R.string.auto_shot_interval_15,
        R.string.auto_shot_interval_30,
        R.string.auto_shot_interval_60
    )

    private fun autoShotLabel(minutes: Int): String {
        val idx = autoShotMinutes.indexOf(minutes)
        return getString(autoShotLabelRes[if (idx >= 0) idx else 0])
    }

    private fun updateAutoShotLabel() {
        view?.findViewById<TextView>(R.id.txtAutoShotInterval)?.text =
            getString(R.string.auto_shot_interval_current, autoShotLabel(settings.autoScreenshotIntervalMin))
    }

    private fun pickAutoShotInterval() {
        val current = settings.autoScreenshotIntervalMin
        var checked = autoShotMinutes.indexOf(current).coerceAtLeast(0)
        val labels = autoShotLabelRes.map { getString(it) }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.auto_shot_interval_title)
            .setSingleChoiceItems(labels, checked) { _, i -> checked = i }
            .setPositiveButton(R.string.btn_save) { _, _ ->
                settings.autoScreenshotIntervalMin = autoShotMinutes[checked]
                updateAutoShotLabel()
                Ui.message(view, R.string.auto_shot_interval_saved)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- تغییر نقش گوشی (والدین / فرزند) با رمز والدین ----------

    /** تغییر نقش فقط پس از ورود رمز والدین (بدون بیومتریک) و تأیید نهایی انجام می‌شود */
    private fun requestRoleChange() {
        val activity = requireActivity()
        ParentalAuth.authenticateWithPin(activity, settings, R.string.auth_role_change_title) { ok ->
            if (!ok || !isAdded || view == null) return@authenticateWithPin
            val toParent = !settings.isParentRole
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.change_role_title)
                .setMessage(
                    if (toParent) R.string.role_change_confirm_parent
                    else R.string.role_change_confirm_child
                )
                .setPositiveButton(
                    if (toParent) R.string.btn_change_role_parent
                    else R.string.btn_change_role_child
                ) { _, _ ->
                    if (toParent) switchToParentRole() else switchToChildRole()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun switchToParentRole() {
        val ctx = requireContext().applicationContext
        settings.deviceRole = SettingsStore.ROLE_PARENT
        // خروج از حالت مخفی تا آیکون برنامه روی گوشی والدین نمایان شود
        settings.launcherNameIndex = 0
        LauncherName.apply(ctx, 0)
        MonitorScheduler.stop(ctx)
        try {
            ScreenShareService.stop(ctx)
        } catch (e: Exception) {
            // نادیده
        }
        Ui.message(view, R.string.role_changed_parent)
        startActivity(
            Intent(ctx, ParentHomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        requireActivity().finish()
    }

    private fun switchToChildRole() {
        val ctx = requireContext().applicationContext
        settings.deviceRole = SettingsStore.ROLE_CHILD
        val target = if (settings.onboardingDone) {
            ir.parentalcontrol.app.MainActivity::class.java
        } else {
            ir.parentalcontrol.app.OnboardingActivity::class.java
        }
        Ui.message(view, R.string.role_changed_child)
        startActivity(
            Intent(ctx, target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        requireActivity().finish()
    }

    // ---------- نام برنامه ----------

    private fun updateAppNameLabel() {
        view?.findViewById<TextView>(R.id.txtAppNameCurrent)?.text =
            getString(
                R.string.app_name_current,
                settings.displayNameOrDefault(getString(R.string.app_display_name))
            )
    }

    /** پس از تغییر نام نمایشی: عنوان برنامه، بخش درباره، اعلان سرویس و برچسب تنظیمات فوراً به‌روز می‌شوند */
    private fun onDisplayNameChanged() {
        updateAppNameLabel()
        val displayName = settings.displayNameOrDefault(getString(R.string.app_display_name))
        view?.findViewById<TextView>(R.id.txtAbout)?.text =
            getString(R.string.about_text, displayName, versionName())
        (activity as? ir.parentalcontrol.app.MainActivity)?.refreshDisplayName()
        if (settings.monitoringEnabled) {
            try {
                MonitorScheduler.sync(requireContext().applicationContext)
            } catch (e: Exception) {
                // اگر سرویس قابل شروع نبود، در همگام‌سازی بعدی عنوان به‌روز می‌شود
            }
        }
    }

    /** دیالوگ تغییر نام نمایشی دلخواه (در همه جای برنامه و اعلان‌ها نمایش داده می‌شود) */
    private fun editAppName() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_input, null)
        dialogView.findViewById<TextInputLayout>(R.id.inputLayout).hint =
            getString(R.string.app_name_hint)
        val input = dialogView.findViewById<TextInputEditText>(R.id.inputText).apply {
            setText(settings.appName)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.app_name_section)
            .setView(dialogView)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                settings.appName = input.text?.toString().orEmpty()
                onDisplayNameChanged()
                Ui.message(view, R.string.saved)
            }
            .setNeutralButton(R.string.btn_reset_default) { _, _ ->
                settings.appName = ""
                onDisplayNameChanged()
                Ui.message(view, R.string.saved)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** انتخاب نام/نمایش آیکون در صفحه اصلی (activity-alias — محدودیت اندروید) */
    private fun pickLauncherName() {
        val labels = LauncherName.labels(requireContext()).toTypedArray()
        val current = settings.launcherNameIndex
        var checked = if (current == LauncherName.HIDDEN_INDEX) {
            settings.launcherVisibleIndex
        } else {
            current.coerceIn(0, labels.size - 1)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.launcher_name_title)
            .setMessage(getString(R.string.launcher_name_hint, SecretEntry.DIAL_CODE, getString(R.string.app_name)))
            .setSingleChoiceItems(labels, checked) { _, i -> checked = i }
            .setPositiveButton(R.string.btn_save) { _, _ ->
                settings.launcherVisibleIndex = checked
                if (checked != settings.launcherNameIndex) {
                    settings.launcherNameIndex = checked
                    LauncherName.apply(requireContext(), checked)
                    MonitorScheduler.sync(requireContext())
                }
                // انتخاب یک نام مرئی، حالت «اجرای مخفی» را خاموش می‌کند
                view?.findViewById<SwitchMaterial>(R.id.switchHiddenApp)?.isChecked = false
                view?.findViewById<View>(R.id.btnAddQuickTile)?.visibility = View.VISIBLE
                Ui.message(view, R.string.saved)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** کلید «اجرای مخفی کامل»: پنهان‌کردن آیکون، اعلان دائمی، کارت برنامه‌های اخیر و کاشی تنظیمات سریع */
    private fun bindHiddenAppSwitch(v: View) {
        val switch = v.findViewById<SwitchMaterial>(R.id.switchHiddenApp)
        val hint = v.findViewById<TextView>(R.id.txtHiddenAppHint)
        val quickTileBtn = v.findViewById<View>(R.id.btnAddQuickTile)
        hint.text = getString(
            R.string.hidden_app_hint,
            SecretEntry.DIAL_CODE,
            getString(R.string.app_name)
        )
        switch.setOnCheckedChangeListener(null)
        val hidden = settings.isHiddenMode
        switch.isChecked = hidden
        // کاشی تنظیمات سریع در حالت مخفی کامل غیرفعال است
        quickTileBtn.visibility = if (hidden) View.GONE else View.VISIBLE
        switch.setOnCheckedChangeListener { _, checked ->
            val currentlyHidden = settings.isHiddenMode
            if (checked && !currentlyHidden) {
                // آخرین آیکون مرئی را برای بازگردانی نگه می‌داریم
                settings.launcherVisibleIndex = settings.launcherNameIndex.coerceIn(0, 4)
                settings.launcherNameIndex = LauncherName.HIDDEN_INDEX
                LauncherName.apply(requireContext(), LauncherName.HIDDEN_INDEX)
                quickTileBtn.visibility = View.GONE
                // توقف سرویس پیش‌زمینه (حذف اعلان) و ادامه پایش با JobScheduler
                MonitorScheduler.sync(requireContext())
                showHiddenAppDialog()
            } else if (!checked && currentlyHidden) {
                val restore = settings.launcherVisibleIndex.coerceIn(0, 4)
                settings.launcherNameIndex = restore
                LauncherName.apply(requireContext(), restore)
                quickTileBtn.visibility = View.VISIBLE
                // بازگشت به سرویس پیش‌زمینه با اعلان دائمی و دکمه «باز کردن برنامه»
                MonitorScheduler.sync(requireContext())
                Ui.message(view, R.string.saved)
            }
        }
    }

    private fun showHiddenAppDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.launcher_hidden_title)
            .setMessage(
                getString(
                    R.string.launcher_hidden_message,
                    SecretEntry.DIAL_CODE,
                    getString(R.string.app_name)
                )
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ---------- کاشی تنظیمات سریع (دسترسی سریع والدین وقتی آیکون مخفی است) ----------

    private fun requestQuickTile() {
        val activity = requireActivity()
        ir.parentalcontrol.app.QuickAccess.requestTile(activity) { result ->
            if (!isAdded || view == null) return@requestTile
            when (result) {
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                    Ui.message(view, R.string.quick_tile_added)
                }
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> {
                    Ui.message(view, R.string.quick_tile_not_added)
                }
                else -> showQuickTileGuide()
            }
        }
    }

    private fun showHiddenGuideDialog() {
        if (!isAdded) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.hidden_guide_title)
            .setMessage(
                getString(
                    R.string.hidden_guide_message,
                    SecretEntry.DIAL_CODE,
                    getString(R.string.app_name)
                )
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showQuickTileGuide() {
        if (!isAdded) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.quick_tile_guide_title)
            .setMessage(getString(R.string.quick_tile_guide_message, requireContext().displayAppName()))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ---------- حساب والدین (نمایش زنده صفحه) ----------

    private fun updateParentAccountLabel() {
        view?.findViewById<TextView>(R.id.txtParentAccount)?.text =
            if (settings.hasParentAccount()) {
                getString(R.string.parent_account_current, settings.parentUsername)
            } else {
                getString(R.string.parent_account_none)
            }
    }

    // ---------- UID یکتای این گوشی + فهرست فرزندان ذخیره‌شده ----------

    /** نمایش شناسه اتصال یکتای همین گوشی برای ذخیره توسط والدین */
    private fun updateShareUidLabel() {
        view?.findViewById<TextView>(R.id.txtShareUid)?.text =
            getString(R.string.share_uid_current, ShareUid.format(settings.shareUid))
    }

    /** کپی UID در کلیپ‌بورد برای ذخیره/ارسال به گوشی والدین */
    private fun copyShareUid() {
        val uid = ShareUid.format(settings.shareUid)
        try {
            val cm = requireContext().getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText(getString(R.string.share_uid_clip_label), uid))
            Ui.message(view, R.string.share_uid_copied)
        } catch (e: Exception) {
            // در صورت در دسترس نبودن کلیپ‌بورد، متن UID همچنان قابل انتخاب است
        }
    }

    /** نمایش فهرست فرزندان ذخیره‌شده؛ لمس نام فرزند صفحه گوشی او را باز می‌کند */
    private fun renderChildren() {
        val container = view?.findViewById<LinearLayout>(R.id.containerChildren) ?: return
        container.removeAllViews()
        val children = settings.childProfiles()
        if (children.isEmpty()) {
            container.addView(TextView(requireContext()).apply {
                text = getString(R.string.children_empty)
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                setPadding(0, 8, 0, 8)
            })
            return
        }
        children.forEach { child ->
            val item = layoutInflater.inflate(R.layout.item_child_profile, container, false)
            item.findViewById<TextView>(R.id.txtChildName).apply {
                text = child.name
                setOnClickListener { openChildViewer(child) }
            }
            item.findViewById<TextView>(R.id.txtChildInfo).text =
                getString(R.string.child_item_info, ShareUid.format(child.uid), child.username)
            item.findViewById<Button>(R.id.btnChildEdit).setOnClickListener { editChildProfile(child) }
            item.findViewById<Button>(R.id.btnChildDelete).setOnClickListener { confirmDeleteChild(child) }
            container.addView(item)
        }
    }

    /** باز کردن صفحه مشاهده زنده صفحه فرزند با اطلاعات ذخیره‌شده */
    private fun openChildViewer(child: ChildProfile) {
        startActivity(
            Intent(requireContext(), ParentViewerActivity::class.java)
                .putExtra(ParentViewerActivity.EXTRA_CHILD_ID, child.id)
        )
    }

    /** افزودن فرزند جدید یا ویرایش فرزند موجود */
    private fun editChildProfile(existing: ChildProfile?) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_child_profile, null)
        val nameLayout = dialogView.findViewById<TextInputLayout>(R.id.childNameLayout)
        val uidLayout = dialogView.findViewById<TextInputLayout>(R.id.childUidLayout)
        val userLayout = dialogView.findViewById<TextInputLayout>(R.id.childUserLayout)
        val passLayout = dialogView.findViewById<TextInputLayout>(R.id.childPassLayout)
        val nameInput = dialogView.findViewById<TextInputEditText>(R.id.childNameInput)
        val uidInput = dialogView.findViewById<TextInputEditText>(R.id.childUidInput)
        val userInput = dialogView.findViewById<TextInputEditText>(R.id.childUserInput)
        val passInput = dialogView.findViewById<TextInputEditText>(R.id.childPassInput)
        if (existing != null) {
            nameInput.setText(existing.name)
            uidInput.setText(ShareUid.format(existing.uid))
            userInput.setText(existing.username)
            passInput.setText(existing.password)
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(
                if (existing == null) R.string.child_dialog_add_title
                else R.string.child_dialog_edit_title
            )
            .setView(dialogView)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()

        // اعتبارسنجی پیش از بستن دیالوگ تا کاربر مجبور به تایپ دوباره نشود
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val name = nameInput.text?.toString().orEmpty().trim()
            val uid = ShareUid.normalize(uidInput.text?.toString().orEmpty())
            val username = userInput.text?.toString().orEmpty().trim()
            val password = passInput.text?.toString().orEmpty()
            val nameOk = name.isNotEmpty()
            val uidOk = ShareUid.isValid(uid)
            val userOk = username.matches(Regex("^[A-Za-z0-9._-]{3,32}$"))
            val passOk = password.length >= 6
            nameLayout.error = if (nameOk) null else getString(R.string.child_name_required)
            uidLayout.error = if (uidOk) null else getString(R.string.viewer_invalid_address)
            userLayout.error = if (userOk) null else getString(R.string.parent_account_invalid_user)
            passLayout.error = if (passOk) null else getString(R.string.parent_account_invalid_pass)
            if (nameOk && uidOk && userOk && passOk) {
                settings.upsertChildProfile(
                    ChildProfile(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        name = name,
                        uid = uid,
                        username = username,
                        password = password
                    )
                )
                dialog.dismiss()
                renderChildren()
                Ui.message(view, R.string.child_profile_saved)
            }
        }
    }

    /** حذف فرزند ذخیره‌شده با تأیید */
    private fun confirmDeleteChild(child: ChildProfile) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.child_delete_title)
            .setMessage(getString(R.string.child_delete_confirm, child.name))
            .setPositiveButton(R.string.btn_child_delete) { _, _ ->
                settings.deleteChildProfile(child.id)
                renderChildren()
                Ui.message(view, R.string.child_deleted)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** دیالوگ تعیین/تغییر نام کاربری و رمز عبور والدین برای مشاهده زنده صفحه */
    private fun editParentAccount() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_parent_account, null)
        val userLayout = dialogView.findViewById<TextInputLayout>(R.id.parentUserLayout)
        val passLayout = dialogView.findViewById<TextInputLayout>(R.id.parentPassLayout)
        val userInput = dialogView.findViewById<TextInputEditText>(R.id.parentUserInput).apply {
            setText(settings.parentUsername)
        }
        val passInput = dialogView.findViewById<TextInputEditText>(R.id.parentPassInput)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.parent_account_title)
            .setView(dialogView)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()

        // اعتبارسنجی پیش از بستن دیالوگ تا کاربر مجبور به تایپ دوباره نشود
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val username = userInput.text?.toString().orEmpty().trim()
            val password = passInput.text?.toString().orEmpty()
            val userOk = username.matches(Regex("^[A-Za-z0-9._-]{3,32}$"))
            val passOk = password.length >= 6
            userLayout.error = if (userOk) null else getString(R.string.parent_account_invalid_user)
            passLayout.error = if (passOk) null else getString(R.string.parent_account_invalid_pass)
            if (userOk && passOk) {
                settings.setParentAccount(username, password)
                updateParentAccountLabel()
                dialog.dismiss()
                Ui.message(view, R.string.parent_account_saved)
            }
        }
    }

    // ---------- مجوزها ----------

    private fun bindPermissionRows() {
        val v = view ?: return
        v.findViewById<Button>(R.id.btnPermUsage).setOnClickListener {
            Permissions.openUsageSettings(requireContext())
        }
        v.findViewById<Button>(R.id.btnPermA11y).setOnClickListener {
            Permissions.openAccessibilitySettings(requireContext())
        }
        v.findViewById<Button>(R.id.btnPermNotif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 &&
                !Permissions.hasNotificationPermission(requireContext())
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                // باز کردن مستقیم صفحهٔ اعلان‌های همین برنامه برای اصلاح مجوز
                Permissions.openNotificationSettings(requireContext())
            }
        }
        // میکروفون: درخواست مجوز یا باز کردن مستقیم صفحهٔ مجوزهای برنامه برای اصلاح
        v.findViewById<Button>(R.id.btnPermMic).setOnClickListener {
            if (Permissions.hasMicPermission(requireContext())) {
                Permissions.openAppDetailsSettings(requireContext())
            } else {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        // بهینه‌سازی باتری: باز کردن صفحه تنظیمات مربوطه (بدون نیاز به مجوز اضافه)
        v.findViewById<Button>(R.id.btnPermBattery).setOnClickListener {
            Permissions.openBatteryOptimizationSettings(requireContext())
        }
        refreshPermissionStatuses()
    }

    /** به‌روزرسانی وضعیت هر مجوز (با بازگشت از صفحات اندروید دوباره صدا زده می‌شود) */
    private fun refreshPermissionStatuses() {
        val v = view ?: return
        if (v.findViewById<View>(R.id.settingsContent).visibility != View.VISIBLE) return
        val ctx = requireContext()
        val usageOn = Permissions.hasUsageAccess(ctx)
        val a11yOn = BrowserAccessibilityService.isEnabled(ctx)
        val notifOn = Permissions.hasNotificationPermission(ctx)
        val micOn = Permissions.hasMicPermission(ctx)
        val batteryOk = Permissions.isIgnoringBatteryOptimizations(ctx)

        v.findViewById<TextView>(R.id.txtPermUsageStatus)?.text = statusOf(usageOn)
        v.findViewById<TextView>(R.id.txtPermA11yStatus)?.text = statusOf(a11yOn)
        v.findViewById<TextView>(R.id.txtPermNotifStatus)?.text = statusOf(notifOn)
        v.findViewById<TextView>(R.id.txtPermMicStatus)?.text = statusOf(micOn)
        v.findViewById<TextView>(R.id.txtPermBatteryStatus)?.text =
            getString(if (batteryOk) R.string.perm_battery_ok else R.string.perm_battery_limited)

        // برچسب دکمه‌ها: فعال‌سازی برای مجوز فعال‌نشده، اصلاح مجوز برای مجوز فعال
        fun setLabel(id: Int, granted: Boolean) {
            v.findViewById<Button>(id)?.text = getString(
                if (granted) R.string.btn_fix_permission else R.string.btn_enable
            )
        }
        setLabel(R.id.btnPermUsage, usageOn)
        setLabel(R.id.btnPermA11y, a11yOn)
        setLabel(R.id.btnPermNotif, notifOn)
        setLabel(R.id.btnPermMic, micOn)
        setLabel(R.id.btnPermBattery, batteryOk)
    }

    private fun statusOf(granted: Boolean): String =
        getString(if (granted) R.string.status_granted else R.string.status_missing)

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
                    Ui.message(view, R.string.social_removed)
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
            Ui.message(view, R.string.no_data)
            return
        }

        val labels = installed.map { labelFor(pm, it) }.toTypedArray()
        val checked = BooleanArray(installed.size) { installed[it] in settings.socialPackages }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.social_pick_title)
            .setMultiChoiceItems(labels, checked) { _, i, isChecked -> checked[i] = isChecked }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val selected = installed.filterIndexed { i, _ -> checked[i] }.toSet()
                settings.setSocialPackages(selected)
                updateSocialLabel()
                Ui.message(view, R.string.saved)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- ویرایش فهرست مسدود ----------

    private fun editBlocklist() {
        val items = settings.blocklist.sorted().toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.blocklist)
            .setItems(items) { _, which ->
                confirmRemoveBlockItem(items[which])
            }
            .setPositiveButton(R.string.blocklist_dialog_title) { _, _ -> addBlockItem() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmRemoveBlockItem(item: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(item)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings.setBlocklist(settings.blocklist - item)
                updateBlocklistLabel()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addBlockItem() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_input, null)
        dialogView.findViewById<TextInputLayout>(R.id.inputLayout).hint =
            getString(R.string.blocklist_add_hint)
        val input = dialogView.findViewById<TextInputEditText>(R.id.inputText)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.blocklist_dialog_title)
            .setView(dialogView)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text?.toString().orEmpty().trim().lowercase().removePrefix("www.")
                if (value.contains('.')) {
                    settings.setBlocklist(settings.blocklist + value)
                    updateBlocklistLabel()
                    Ui.message(view, R.string.saved)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- حذف همه گزارش‌ها ----------

    private fun confirmDeleteAll() {
        ParentalAuth.authenticate(requireActivity(), settings) { ok ->
            if (!ok) return@authenticate
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.delete_all_confirm)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val count = withContext(Dispatchers.IO) { ReportRepository.deleteAll() }
                        Ui.message(view, getString(R.string.deleted_all, PersianDigits.of(count)))
                        updateStorageLabel()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }
}
