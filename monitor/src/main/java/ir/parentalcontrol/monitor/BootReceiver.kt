package ir.parentalcontrol.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** راه‌اندازی مجدد پایش پس از ریاستارت دستگاه، به‌روزرسانی برنامه یا بوت سریع */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) return

        MonitorScheduler.sync(context)
    }
}
