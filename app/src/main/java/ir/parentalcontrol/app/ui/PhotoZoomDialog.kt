package ir.parentalcontrol.app.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * نمایش تمام‌صفحهٔ عکس با پس‌زمینهٔ مشکی و امکان زوم (دو انگشتی/دوبار لمس/کشیدن).
 * لمس کوتاه روی عکس، کلید بازگشت یا لمس بیرون کادر، پنجره را می‌بندد.
 */
object PhotoZoomDialog {

    fun show(
        activity: Activity,
        bitmap: Bitmap,
        contentDescription: String,
        onDismiss: (() -> Unit)? = null
    ) {
        var dialogRef: Dialog? = null
        val imageView = ZoomImageView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setImageBitmap(bitmap)
            setBackgroundColor(Color.BLACK)
            this.contentDescription = contentDescription
            onSingleTap = { dialogRef?.dismiss() }
        }
        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            addView(imageView)
        }
        val dialog = Dialog(
            activity,
            android.R.style.Theme_Black_NoTitleBar_Fullscreen
        )
        dialogRef = dialog
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            w.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            w.setFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN
            )
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        dialog.setOnDismissListener {
            try {
                imageView.setImageDrawable(null)
            } catch (e: Exception) {
                // نادیده
            }
            onDismiss?.invoke()
        }
        dialog.show()
    }
}
