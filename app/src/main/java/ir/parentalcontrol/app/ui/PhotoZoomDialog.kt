package ir.parentalcontrol.app.ui

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import ir.parentalcontrol.app.R

/**
 * نمایش تمام‌صفحهٔ عکس با پس‌زمینهٔ مشکی و امکان زوم (دو انگشتی/دوبار لمس/کشیدن).
 * لمس کوتاه روی عکس، کلید بازگشت یا لمس بیرون کادر، پنجره را می‌بندد.
 * در صورت ارسال [onSave] یا [onDelete]، دکمه‌های «ذخیره در گالری گوشی» و «حذف عکس»
 * پایین صفحه نمایش داده می‌شوند.
 */
object PhotoZoomDialog {

    fun show(
        activity: Activity,
        bitmap: Bitmap,
        contentDescription: String,
        onSave: (() -> Unit)? = null,
        onDelete: (() -> Unit)? = null,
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
        if (onSave != null || onDelete != null) {
            val actions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                val padH = dp(activity, 8)
                val padV = dp(activity, 4)
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable().apply {
                    setColor(Color.argb(180, 0, 0, 0))
                    cornerRadius = dp(activity, 24).toFloat()
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply {
                    bottomMargin = dp(activity, 32)
                }
            }
            if (onSave != null) {
                actions.addView(actionButton(activity, R.string.btn_save_photo, Color.WHITE) {
                    onSave()
                })
            }
            if (onDelete != null) {
                val deleteButton = actionButton(
                    activity,
                    R.string.btn_delete_photo,
                    Color.rgb(255, 138, 128)
                ) {
                    dialogRef?.dismiss()
                    onDelete()
                }
                if (actions.childCount > 0) {
                    (deleteButton.layoutParams as LinearLayout.LayoutParams).marginStart =
                        dp(activity, 6)
                }
                actions.addView(deleteButton)
            }
            root.addView(actions)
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

    private fun actionButton(
        activity: Activity,
        labelRes: Int,
        textColor: Int,
        onClick: () -> Unit
    ): Button {
        return Button(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            text = activity.getString(labelRes)
            isAllCaps = false
            textSize = 13f
            setTextColor(textColor)
            minWidth = 0
            minimumWidth = 0
            val padH = dp(activity, 14)
            val padV = dp(activity, 4)
            setPadding(padH, padV, padH, padV)
            backgroundTintList = ColorStateList.valueOf(Color.argb(70, 255, 255, 255))
            setOnClickListener { onClick() }
        }
    }

    private fun dp(activity: Activity, value: Int): Int {
        return (value * activity.resources.displayMetrics.density + 0.5f).toInt()
    }
}
