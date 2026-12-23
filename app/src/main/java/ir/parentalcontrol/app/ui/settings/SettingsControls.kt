package ir.parentalcontrol.app.ui.settings

import androidx.annotation.StringRes
import ir.parentalcontrol.app.R

/** دسترسی‌هایی که با افزودن برخی کنترل‌ها به تنظیمات باید از کاربر گرفته شوند */
enum class SettingsAccess(@StringRes val labelRes: Int) {
    USAGE(R.string.access_usage),
    NOTIFICATION(R.string.access_notification),
    ACCESSIBILITY(R.string.access_accessibility),
    MIC(R.string.access_mic),
    BATTERY(R.string.access_battery)
}

/** دسته‌بندی بخش‌های صفحهٔ تنظیمات */
enum class SettingsCategory(@StringRes val titleRes: Int) {
    MONITORING(R.string.settings_cat_monitoring),
    APPEARANCE(R.string.settings_cat_appearance),
    SECURITY(R.string.settings_cat_security),
    PERMISSIONS(R.string.settings_cat_permissions),
    LIVE_SCREEN(R.string.settings_cat_live),
    TOOLS_DATA(R.string.settings_cat_tools)
}

/**
 * کنترل‌های قابل افزودن/حذف در صفحهٔ تنظیمات.
 * شناسهٔ [id] در SettingsStore ذخیره می‌شود؛ [accesses] دسترسی‌هایی است که هنگام
 * افزودن کنترل باید گرفته شوند.
 */
enum class SettingsControl(
    val id: String,
    val category: SettingsCategory,
    @StringRes val labelRes: Int,
    val accesses: List<SettingsAccess> = emptyList()
) {
    MONITORING(
        "monitoring", SettingsCategory.MONITORING, R.string.ctrl_monitoring,
        listOf(SettingsAccess.USAGE, SettingsAccess.NOTIFICATION)
    ),
    HIDDEN("hidden", SettingsCategory.MONITORING, R.string.ctrl_hidden),
    LIMITS("limits", SettingsCategory.MONITORING, R.string.ctrl_limits),
    SOCIAL("social", SettingsCategory.MONITORING, R.string.ctrl_social),
    BLOCKLIST("blocklist", SettingsCategory.MONITORING, R.string.ctrl_blocklist),

    APP_NAME("app_name", SettingsCategory.APPEARANCE, R.string.ctrl_app_name),

    BIOMETRIC("biometric", SettingsCategory.SECURITY, R.string.ctrl_biometric),
    CHANGE_PIN("change_pin", SettingsCategory.SECURITY, R.string.ctrl_change_pin),
    CHANGE_ROLE("change_role", SettingsCategory.SECURITY, R.string.ctrl_change_role),

    PERM_USAGE(
        "perm_usage", SettingsCategory.PERMISSIONS, R.string.ctrl_perm_usage,
        listOf(SettingsAccess.USAGE)
    ),
    PERM_NOTIFICATION(
        "perm_notification", SettingsCategory.PERMISSIONS, R.string.ctrl_perm_notification,
        listOf(SettingsAccess.NOTIFICATION)
    ),
    PERM_ACCESSIBILITY(
        "perm_accessibility", SettingsCategory.PERMISSIONS, R.string.ctrl_perm_accessibility,
        listOf(SettingsAccess.ACCESSIBILITY)
    ),
    PERM_MIC(
        "perm_mic", SettingsCategory.PERMISSIONS, R.string.ctrl_perm_mic,
        listOf(SettingsAccess.MIC)
    ),
    PERM_BATTERY(
        "perm_battery", SettingsCategory.PERMISSIONS, R.string.ctrl_perm_battery,
        listOf(SettingsAccess.BATTERY)
    ),

    PARENT_ACCOUNT("parent_account", SettingsCategory.LIVE_SCREEN, R.string.ctrl_parent_account),
    DEVICE_UID("device_uid", SettingsCategory.LIVE_SCREEN, R.string.ctrl_device_uid),
    SCREEN_SHARE("screen_share", SettingsCategory.LIVE_SCREEN, R.string.ctrl_screen_share),
    PARENT_VIEWER("parent_viewer", SettingsCategory.LIVE_SCREEN, R.string.ctrl_parent_viewer),
    CHILDREN("children", SettingsCategory.LIVE_SCREEN, R.string.ctrl_children),
    PHOTO_GALLERY("photos", SettingsCategory.LIVE_SCREEN, R.string.ctrl_photo_gallery),
    AUTO_SCREENSHOT("auto_screenshot", SettingsCategory.LIVE_SCREEN, R.string.ctrl_auto_screenshot),

    CHILD_REPORT("child_report", SettingsCategory.TOOLS_DATA, R.string.ctrl_child_report),
    RECORDER(
        "recorder", SettingsCategory.TOOLS_DATA, R.string.ctrl_recorder,
        listOf(SettingsAccess.MIC)
    ),
    GUIDE("guide", SettingsCategory.TOOLS_DATA, R.string.ctrl_guide),
    STORAGE("storage", SettingsCategory.TOOLS_DATA, R.string.ctrl_storage),
    ABOUT("about", SettingsCategory.TOOLS_DATA, R.string.ctrl_about);

    companion object {
        fun fromId(id: String): SettingsControl? = values().firstOrNull { it.id == id }

        fun defaultEnabled(): Set<String> = values().map { it.id }.toSet()
    }
}
