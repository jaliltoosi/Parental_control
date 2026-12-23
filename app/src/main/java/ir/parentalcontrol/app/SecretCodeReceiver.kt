package ir.parentalcontrol.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.parentalcontrol.app.util.LauncherName
import ir.parentalcontrol.app.util.SecretEntry
import ir.parentalcontrol.core.store.SettingsStore

/**
 * گیرندهٔ کد مخفی شماره‌گیر (`*#*#1363#*#*`):
 *  - برنامه را باز می‌کند (همچنان پشت قفل رمز/بیومتریک والدین).
 *  - اگر «اجرای مخفی کامل» روشن باشد، آن را خاموش می‌کند و آیکون برنامه را دوباره
 *    در صفحه اصلی/فهرست برنامه‌ها نمایان می‌کند. برای مخفی‌کردن دوباره، والدین باید
 *    از تنظیمات حالت مخفی کامل را دوباره روشن کنند.
 */
class SecretCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != "android.provider.Telephony.SECRET_CODE") return
        val data = intent.data?.host ?: return
        if (data != SecretEntry.HOST) return

        try {
            val settings = SettingsStore(context)
            val restoreIndex = if (settings.isHiddenMode) {
                settings.launcherVisibleIndex.coerceIn(0, 4)
            } else {
                settings.launcherNameIndex.coerceIn(0, 4)
            }
            settings.launcherNameIndex = restoreIndex
            LauncherName.apply(context.applicationContext, restoreIndex)
        } catch (e: Exception) {
            // اگر تغییر آیکون ممکن نشد، برنامه همچنان باز می‌شود
        }

        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_REVEAL_ICON, true)
        }
        try {
            context.startActivity(launch)
        } catch (e: Exception) {
            // در صورت محدودیت سیستم، از اعلان سرویس پایش می‌توان برنامه را باز کرد
        }
    }
}
