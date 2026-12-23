package ir.parentalcontrol.monitor

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * گرفتن تصویر صفحه از طریق سرویس دسترسی‌پذیری (API 30+) بدون پنجرهٔ تأیید
 * MediaProjection.
 *
 * اندروید برای ضبط صفحه از راه MediaProjection هر بار تأیید صریح کاربر را لازم
 * می‌داند؛ اما سرویس دسترسی‌پذیریِ فعال (که برای پایش مرورگر/پیام‌رسان‌ها روی
 * گوشی فرزند فعال است) می‌تواند با مجوز `canTakeScreenshot` از صفحه تصویر بگیرد.
 * این کلاس همان تصویر را فقط در حافظه و به‌صورت JPEG تحویل می‌دهد؛ هیچ فایلی
 * ذخیره نمی‌کند. با فعال بودن سرویس و API 30+، «اشتراک زنده صفحه» بدون پنجرهٔ
 * مجوز شروع می‌شود.
 */
object AccessibilityScreenCapture {

    private const val TAG = "A11yScreenCapture"

    @Volatile
    private var service: BrowserAccessibilityService? = null

    /** کد آخرین خطای درخواست تصویر (۰ = موفق/بدون خطا؛ مقادیر = ثابت‌های ERROR_TAKE_SCREENSHOT_*) */
    @Volatile
    var lastErrorCode: Int = 0
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    /** شناسایی فعال شدن/قطع سرویس دسترسی‌پذیری */
    internal fun attach(s: BrowserAccessibilityService) {
        service = s
    }

    internal fun detach(s: BrowserAccessibilityService) {
        if (service === s) service = null
    }

    /** آیا گرفتن تصویر بدون مجوز MediaProjection در حال حاضر ممکن است؟ */
    fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && service != null

    /**
     * گرفتن یک تصویر از صفحهٔ اصلی به‌صورت JPEG. در صورت خطا، نبود سرویس یا
     * گذشتن مهلت [timeoutMs] مقدار null برمی‌گرداند و هیچ استثنایی پرتاب نمی‌کند.
     *
     * @param maxWidth حداکثر عرض تصویر خروجی (۰ = بدون تغییر اندازه)
     * @param quality کیفیت JPEG (۱۰ تا ۹۵)
     */
    fun captureJpeg(maxWidth: Int, quality: Int, timeoutMs: Long): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val svc = service ?: return null
        synchronized(lock) {
            val latch = CountDownLatch(1)
            val result = AtomicReference<ByteArray?>(null)
            lastErrorCode = 0
            val request = Runnable {
                try {
                    svc.takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor(),
                        object : AccessibilityService.TakeScreenshotCallback {
                            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                                try {
                                    val jpeg = convert(screenshot, maxWidth, quality)
                                    if (jpeg != null) {
                                        lastErrorCode = 0
                                        result.set(jpeg)
                                    } else {
                                        lastErrorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
                                    }
                                } catch (e: Exception) {
                                    Log.w(TAG, "screenshot conversion failed", e)
                                    lastErrorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
                                } finally {
                                    latch.countDown()
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                Log.d(TAG, "screenshot failed code=$errorCode")
                                lastErrorCode = errorCode
                                latch.countDown()
                            }
                        }
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "screenshot request failed", e)
                    lastErrorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
                    latch.countDown()
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) request.run()
            else mainHandler.post(request)
            return try {
                val completed = latch.await(timeoutMs.coerceAtLeast(100L), TimeUnit.MILLISECONDS)
                if (completed) {
                    result.get()
                } else {
                    lastErrorCode = AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
                    null
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            }
        }
    }

    private fun mainExecutor(): java.util.concurrent.Executor =
        java.util.concurrent.Executor { r -> mainHandler.post(r) }

    private fun convert(
        screenshot: AccessibilityService.ScreenshotResult,
        maxWidth: Int,
        quality: Int
    ): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val buffer = screenshot.hardwareBuffer
        var wrapped: Bitmap? = null
        var soft: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            wrapped = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) ?: return null
            soft = wrapped.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val source = if (maxWidth > 0 && soft.width > maxWidth) {
                val newWidth = maxWidth
                val newHeight = (soft.height.toLong() * newWidth / soft.width)
                    .toInt().coerceAtLeast(2)
                Bitmap.createScaledBitmap(soft, newWidth, newHeight, true).also { scaled = it }
            } else {
                soft
            }
            val out = ByteArrayOutputStream()
            val ok = source.compress(
                Bitmap.CompressFormat.JPEG,
                quality.coerceIn(10, 95),
                out
            )
            return if (ok && out.size() > 0) out.toByteArray() else null
        } finally {
            try {
                scaled?.recycle()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                soft?.recycle()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                wrapped?.recycle()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                buffer.close()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }
}
