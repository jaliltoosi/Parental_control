package ir.parentalcontrol.app

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ir.parentalcontrol.app.util.displayAppName

/**
 * کاشی «باز کردن برنامه» در پنل تنظیمات سریع اندروید.
 *
 * راهی سریع و همیشه در دسترس برای والدین است تا وقتی آیکون برنامه از صفحه اصلی و
 * فهرست برنامه‌ها مخفی شده، با یک لمس برنامه را باز کنند. این کاشی فقط صفحهٔ قفل
 * والدین را نمایش می‌دهد و بدون رمز/بیومتریک هیچ دسترسی به گزارش‌ها یا تنظیمات
 * نمی‌دهد. عنوان کاشی همان نام نمایشی دلخواه والد است.
 */
class OpenAppTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        updateTile()
        runWhenUnlocked { openApp() }
    }

    private fun updateTile() {
        try {
            val tile = qsTile ?: return
            if (Build.VERSION.SDK_INT >= 29) {
                tile.label = displayAppName()
                tile.contentDescription = displayAppName()
            }
            tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_open)
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        } catch (e: Exception) {
            // در برخی رام‌ها ممکن است به‌روزرسانی کاشی محدود باشد
        }
    }

    private fun openApp() {
        val launchIntent = Intent().apply {
            setClassName(packageName, MainActivity::class.java.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        } catch (e: Exception) {
            // اگر سیستم اجازه باز کردن از کاشی را نداد، اعلان/کد شماره‌گیر باقی است
        }
    }

    private fun runWhenUnlocked(block: () -> Unit) {
        try {
            if (isLocked) {
                unlockAndRun { block() }
            } else {
                block()
            }
        } catch (e: Exception) {
            block()
        }
    }
}
