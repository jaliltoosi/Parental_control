package ir.parentalcontrol.app.debug

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import ir.parentalcontrol.app.MainActivity
import ir.parentalcontrol.app.screen.ChildConfigActivity
import ir.parentalcontrol.app.screen.ParentHomeActivity
import ir.parentalcontrol.app.screen.ParentReportsActivity
import ir.parentalcontrol.app.screen.ParentViewerActivity
import ir.parentalcontrol.app.screen.PhotoGalleryActivity
import ir.parentalcontrol.app.screen.ScreenShareActivity

/**
 * فقط در نسخهٔ debug: باز کردن صفحه‌های داخلی از ADB برای تست (در release وجود ندارد).
 * مثال: am start -n ir.parentalcontrol.app/.debug.DebugLauncherActivity --es target viewer --es child_id debug-child
 */
class DebugLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = intent.getStringExtra("target").orEmpty()
        val childId = intent.getStringExtra("child_id")
        val clazz = when (target) {
            "parent_home" -> ParentHomeActivity::class.java
            "viewer" -> ParentViewerActivity::class.java
            "reports" -> ParentReportsActivity::class.java
            "config" -> ChildConfigActivity::class.java
            "gallery" -> PhotoGalleryActivity::class.java
            "share_activity" -> ScreenShareActivity::class.java
            "main" -> MainActivity::class.java
            else -> null
        }
        if (clazz == null) {
            Log.i("PCDebug", "unknown launcher target=$target")
            finish()
            return
        }
        try {
            val i = Intent(this, clazz).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!childId.isNullOrEmpty()) i.putExtra("child_id", childId)
            startActivity(i)
            Log.i("PCDebug", "launched target=$target child=$childId")
        } catch (e: Exception) {
            Log.w("PCDebug", "launch failed target=$target", e)
        }
        finish()
    }
}
