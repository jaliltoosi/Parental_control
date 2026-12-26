package ir.parentalcontrol.app.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

/**
 * ImageView تمام‌صفحه با امکان زوم روی عکس‌ها:
 * - زوم دو انگشتی (Pinch) با حداکثر ۴ برابر اندازهٔ نمایش اولیه
 * - بزرگ‌نمایی/بازگشت به حالت عادی با دوبار لمس
 * - جابه‌جایی تصویر بزرگ‌شده با کشیدن یک انگشت (با محدودیت لبه‌ها)
 * - لمس کوتاه، callback [onSingleTap] را صدا می‌زند (برای بستن پنجرهٔ نمایش)
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    var onSingleTap: (() -> Unit)? = null

    private val matrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val drawRect = RectF()
    private var minScale = 1f
    private var maxScale = 1f
    private var baseConfigured = false
    private var ready = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                dragging = false
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val current = currentScale()
                if (current <= 0f) return false
                val desired = (current * detector.scaleFactor).coerceIn(minScale, maxScale)
                val factor = desired / current
                if (factor != 1f) {
                    matrix.postScale(factor, factor, detector.focusX, detector.focusY)
                    constrain()
                    imageMatrix = matrix
                }
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                onSingleTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                toggleZoom(e.x, e.y)
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true
        ready = true
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        if (!ready) return
        baseConfigured = false
        if (drawable != null && width > 0 && height > 0) {
            configureBase()
        } else {
            matrix.reset()
            imageMatrix = matrix
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && drawable != null) {
            configureBase()
        }
    }

    private fun configureBase() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || width <= 0 || height <= 0) return
        minScale = minOf(width / dw, height / dh)
        maxScale = minScale * MAX_ZOOM
        baseConfigured = true
        resetZoom()
    }

    private fun resetZoom() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || width <= 0 || height <= 0) return
        matrix.reset()
        matrix.postScale(minScale, minScale)
        matrix.postTranslate(
            (width - dw * minScale) / 2f,
            (height - dh * minScale) / 2f
        )
        imageMatrix = matrix
    }

    private fun currentScale(): Float {
        matrix.getValues(matrixValues)
        return matrixValues[Matrix.MSCALE_X]
    }

    private fun toggleZoom(focusX: Float, focusY: Float) {
        if (!baseConfigured) return
        if (currentScale() > minScale * 1.05f) {
            resetZoom()
        } else {
            val target = (minScale * DOUBLE_TAP_ZOOM).coerceAtMost(maxScale)
            val factor = target / currentScale()
            matrix.postScale(factor, factor, focusX, focusY)
            constrain()
            imageMatrix = matrix
        }
    }

    /** تصویر بزرگ‌شده را داخل کادر نگه می‌دارد تا لبه‌ها خالی نمانند. */
    private fun constrain() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || width <= 0 || height <= 0) return
        drawRect.set(0f, 0f, dw, dh)
        matrix.mapRect(drawRect)
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        var dx = 0f
        var dy = 0f
        if (drawRect.width() <= viewW) {
            dx = (viewW - drawRect.width()) / 2f - drawRect.left
        } else if (drawRect.left > 0f) {
            dx = -drawRect.left
        } else if (drawRect.right < viewW) {
            dx = viewW - drawRect.right
        }
        if (drawRect.height() <= viewH) {
            dy = (viewH - drawRect.height()) / 2f - drawRect.top
        } else if (drawRect.top > 0f) {
            dy = -drawRect.top
        } else if (drawRect.bottom < viewH) {
            dy = viewH - drawRect.bottom
        }
        if (dx != 0f || dy != 0f) matrix.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                dragging = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && event.pointerCount == 1 && baseConfigured) {
                    val x = event.x
                    val y = event.y
                    if (!dragging) {
                        if (abs(x - downX) > touchSlop || abs(y - downY) > touchSlop) {
                            dragging = true
                        }
                    }
                    if (dragging && currentScale() > minScale * 1.01f) {
                        matrix.postTranslate(x - lastX, y - lastY)
                        constrain()
                        imageMatrix = matrix
                    }
                    lastX = x
                    lastY = y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // با برداشتن یک انگشت، مبنای حرکت انگشت باقی‌مانده به‌روز می‌شود
                val pointerIndex = event.actionIndex
                val remainingIndex = if (pointerIndex == 0) 1 else 0
                if (remainingIndex < event.pointerCount) {
                    lastX = event.getX(remainingIndex)
                    lastY = event.getY(remainingIndex)
                    downX = lastX
                    downY = lastY
                }
                dragging = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
            }
        }
        return true
    }

    private companion object {
        const val MAX_ZOOM = 4f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}
