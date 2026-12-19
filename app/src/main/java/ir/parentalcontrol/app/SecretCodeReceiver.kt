package ir.parentalcontrol.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ir.parentalcontrol.app.util.SecretEntry

/**
 * گیرندهٔ کد مخفی شماره‌گیر (`*#*#727368#*#*`)؛ فقط برنامه را باز می‌کند.
 * برنامه همچنان پشت قفل رمز/بیومتریک والدین است.
 */
class SecretCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != "android.provider.Telephony.SECRET_CODE") return
        val data = intent.data?.host ?: return
        if (data != SecretEntry.HOST) return
        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            context.startActivity(launch)
        } catch (e: Exception) {
            // در صورت محدودیت سیستم، از اعلان سرویس پایش می‌توان برنامه را باز کرد
        }
    }
}
