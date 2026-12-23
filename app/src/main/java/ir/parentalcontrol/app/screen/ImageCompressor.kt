package ir.parentalcontrol.app.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/**
 * فشرده‌سازی سریع JPEG برای انتقال روی شبکهٔ محلی:
 * کاهش ابعاد با inSampleSize (بدون بارگذاری تصویر کامل) و سپس مقیاس/فشرده‌سازی سبک.
 */
object ImageCompressor {

    fun compressJpeg(jpeg: ByteArray, maxWidth: Int, quality: Int): ByteArray {
        if (jpeg.isEmpty()) return jpeg
        var bmp: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return jpeg
            var sample = 1
            while (srcW / (sample * 2) >= maxWidth) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts) ?: return jpeg
            val source = if (bmp!!.width > maxWidth) {
                val newH = (bmp!!.height.toLong() * maxWidth / bmp!!.width)
                    .toInt().coerceAtLeast(2)
                Bitmap.createScaledBitmap(bmp!!, maxWidth, newH, true).also { scaled = it }
            } else {
                bmp!!
            }
            val out = ByteArrayOutputStream()
            val ok = source.compress(
                Bitmap.CompressFormat.JPEG,
                quality.coerceIn(30, 90),
                out
            )
            val result = out.toByteArray()
            if (ok && result.isNotEmpty()) result else jpeg
        } catch (e: Exception) {
            jpeg
        } finally {
            try {
                if (scaled != null && scaled !== bmp) scaled!!.recycle()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                bmp?.recycle()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }
}
