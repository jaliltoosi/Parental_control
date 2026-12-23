package ir.parentalcontrol.app.ui

import android.app.Dialog
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.util.displayAppName

/**
 * پوشش تمام‌صفحهٔ مات هنگام قفل/احراز هویت والدین.
 * روی پنجرهٔ فعلی فعالیت و هر پنجرهٔ بازِ زیرین (دیالوگ‌ها، عکس، فرم‌ها و…) قرار
 * می‌گیرد تا تا پایان احراز هویت هیچ محتوایی از زیر آن دیده یا لمس نشود.
 */
class AuthShield(private val activity: FragmentActivity) {

    private var dialog: Dialog? = null

    fun show() {
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            val dp = activity.resources.displayMetrics.density
            val container = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(ContextCompat.getColor(activity, R.color.bg))
                setPadding(
                    (24 * dp).toInt(), (24 * dp).toInt(),
                    (24 * dp).toInt(), (24 * dp).toInt()
                )
            }
            val appName = TextView(activity).apply {
                text = activity.displayAppName()
                textSize = 18f
                setTextColor(ContextCompat.getColor(activity, R.color.primary))
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
            }
            val title = TextView(activity).apply {
                text = activity.getString(R.string.lock_overlay_title)
                textSize = 22f
                setTextColor(ContextCompat.getColor(activity, R.color.primary))
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, (10 * dp).toInt(), 0, 0)
            }
            val desc = TextView(activity).apply {
                text = activity.getString(R.string.lock_overlay_desc)
                textSize = 14f
                setTextColor(ContextCompat.getColor(activity, R.color.muted))
                gravity = Gravity.CENTER
                setPadding(0, (8 * dp).toInt(), 0, 0)
            }
            container.addView(appName)
            container.addView(title)
            container.addView(desc)

            val d = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            d.setContentView(container)
            d.setCancelable(false)
            d.setCanceledOnTouchOutside(false)
            d.show()
            d.window?.let { w ->
                w.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            }
            dialog = d
        } catch (e: Exception) {
            dialog = null
        }
    }

    fun dismiss() {
        try {
            dialog?.dismiss()
        } catch (e: Exception) {
            // نادیده
        }
        dialog = null
    }
}
