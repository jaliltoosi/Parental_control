package ir.parentalcontrol.app.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import ir.parentalcontrol.app.R
import ir.parentalcontrol.core.time.PersianDigits

/**
 * نمودار میله‌ای سبک و بدون وابستگی خارجی (کم‌حجم).
 * ورودی: فهرست میله‌ها از «جدیدترین» در سمت راست تا «قدیمی‌ترین» در سمت چپ (چیدمان RTL).
 */
class BarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Bar(val label: String, val value: Long)

    var bars: List<Bar> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics
    private fun sp(v: Float): Float = v * density.scaledDensity

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.chart_bar)
    }
    private val barOverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.danger)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(10f)
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.on_surface)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.muted)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(13f)
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.muted)
    }
    private val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent)
        strokeWidth = sp(1.5f)
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(sp(6f), sp(6f)), 0f)
    }

    /** محدودیت روزانه برای هشدار بصری (میلی‌ثانیه)؛ صفر یعنی بدون محدودیت */
    var limitMs: Long = 0L
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (bars.isEmpty()) {
            canvas.drawText("بدون داده", w / 2f, h / 2f, emptyPaint)
            return
        }

        val labelSpace = sp(18f)
        val valueSpace = sp(14f)
        val chartTop = valueSpace
        val chartBottom = h - labelSpace
        val chartH = (chartBottom - chartTop).coerceAtLeast(1f)

        val max = maxOf(bars.maxOf { it.value }, limitMs).coerceAtLeast(60_000L)
        val count = bars.size
        val slot = w / count
        val barW = slot * 0.5f

        for (i in bars.indices) {
            val bar = bars[i]
            val cx = w - slot * (i + 0.5f) // جدیدترین در سمت راست
            val ratio = (bar.value.toFloat() / max).coerceIn(0f, 1f)
            val barH = chartH * ratio
            val rect = RectF(cx - barW / 2f, chartBottom - barH, cx + barW / 2f, chartBottom)
            canvas.drawRoundRect(rect, sp(4f), sp(4f), if (limitMs > 0 && bar.value > limitMs) barOverPaint else barPaint)

            val minutes = bar.value / 60_000L
            if (bar.value > 0) {
                canvas.drawText(PersianDigits.of(minutes), cx, chartBottom - barH - sp(4f), valuePaint)
            }
            canvas.drawText(bar.label, cx, h - sp(3f), labelPaint)
        }

        // خطچین محدودیت
        if (limitMs > 0) {
            val y = chartBottom - chartH * (limitMs.toFloat() / max)
            canvas.drawLine(0f, y, w, y, limitPaint)
        }
    }
}
