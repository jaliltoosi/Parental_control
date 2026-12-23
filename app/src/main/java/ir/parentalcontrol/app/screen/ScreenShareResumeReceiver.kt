package ir.parentalcontrol.app.screen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.parentalcontrol.core.util.ShareRequest

/** گیرندهٔ داخلی برای ادامهٔ خودکار اشتراک زنده پس از به‌روزرسانی یا درخواست والدین */
class ScreenShareResumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val force = intent.action == ShareRequest.ACTION_RESUME_SHARE
        ScreenShareResume.resumeIfNeeded(context.applicationContext, force = force)
    }
}
