package ir.parentalcontrol.app.ui

import android.app.Activity
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.snackbar.Snackbar
import ir.parentalcontrol.app.R

/**
 * پیام‌های کوتاه برنامه (به‌جای Toast خام) با ظاهر یکدست Material و گوشه‌های گرد.
 * برای صفحه‌های مختلف، نمای ریشه (View) یا Activity داده می‌شود.
 */
object Ui {

    fun message(anchor: View?, message: CharSequence) {
        val view = anchor ?: return
        try {
            Snackbar.make(view, message, Snackbar.LENGTH_SHORT)
                .setBackgroundTint(ContextCompat.getColor(view.context, R.color.on_surface))
                .setTextColor(ContextCompat.getColor(view.context, R.color.surface))
                .setActionTextColor(ContextCompat.getColor(view.context, R.color.accent))
                .show()
        } catch (e: Exception) {
            // اگر نمای لنگر از بین رفته باشد، پیام بی‌صدا رد می‌شود
        }
    }

    fun message(anchor: View?, messageRes: Int) {
        val view = anchor ?: return
        message(view, view.context.getString(messageRes))
    }

    fun message(activity: Activity?, message: CharSequence) {
        val act = activity ?: return
        if (act.isFinishing || act.isDestroyed) return
        message(act.findViewById<View>(android.R.id.content), message)
    }

    fun message(activity: Activity?, messageRes: Int) {
        val act = activity ?: return
        message(act, act.getString(messageRes))
    }
}
