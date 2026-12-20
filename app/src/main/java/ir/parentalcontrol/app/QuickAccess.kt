package ir.parentalcontrol.app

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.ContextCompat
import ir.parentalcontrol.app.util.displayAppName

/**
 * درخواست افزودن کاشی «باز کردن برنامه» به پنل تنظیمات سریع.
 * در اندروید ۱۳+ پنجره سیستمی تأیید نمایش داده می‌شود؛ در نسخه‌های قدیمی‌تر
 * ([RESULT_MANUAL]) راهنمای افزودن دستی نمایش داده می‌شود.
 */
object QuickAccess {

    /** نتیجه: افزودن خودکار در این نسخه اندروید ممکن نیست / خطا رخ داد */
    const val RESULT_MANUAL = -1

    fun requestTile(activity: Activity, onResult: (Int) -> Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                val sbm = activity.getSystemService(StatusBarManager::class.java)
                if (sbm != null) {
                    sbm.requestAddTileService(
                        ComponentName(activity, OpenAppTileService::class.java),
                        activity.displayAppName(),
                        Icon.createWithResource(activity, R.drawable.ic_tile_open),
                        ContextCompat.getMainExecutor(activity)
                    ) { result ->
                        onResult(result ?: RESULT_MANUAL)
                    }
                    return
                }
            } catch (e: Exception) {
                // پایین‌تر راهنمای دستی نمایش داده می‌شود
            }
        }
        onResult(RESULT_MANUAL)
    }
}
