package ir.parentalcontrol.app.screen

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CameraMetadata
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * گرفتن عکس با دوربین جلو/عقب بدون باز کردن رابط دوربین (بدون پیش‌نمایش).
 * فقط زمانی استفاده می‌شود که والدین صریحاً درخواست عکس داده باشند و مجوز
 * CAMERA قبلاً گرفته شده باشد. عکس خام هرگز روی حافظه ذخیره نمی‌شود.
 */
object CameraCapture {

    private const val TAG = "CameraCapture"

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    /** گرفتن عکس JPEG؛ در صورت نبود مجوز/دوربین یا خطا null برمی‌گردد */
    fun capture(context: Context, front: Boolean, timeoutMs: Long = 12_000L): ByteArray? {
        if (!hasPermission(context)) return null
        val cm = context.getSystemService(CameraManager::class.java) ?: return null
        val wanted = if (front) CameraCharacteristics.LENS_FACING_FRONT
        else CameraCharacteristics.LENS_FACING_BACK
        val cameraId = try {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == wanted
            }
        } catch (e: Exception) {
            null
        } ?: return null

        val size = try {
            val map = cm.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
            val sizes = map.getOutputSizes(ImageFormat.JPEG)?.toList() ?: return null
            sizes.filter { it.width <= 1600 && it.height <= 1600 }
                .maxByOrNull { it.width.toLong() * it.height }
                ?: sizes.minByOrNull { it.width.toLong() * it.height }
                ?: return null
        } catch (e: Exception) {
            return null
        } ?: return null

        val thread = HandlerThread("pc-camera-capture").apply { start() }
        val handler = Handler(thread.looper)
        val latch = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        val result = AtomicReference<ByteArray?>()
        val readerRef = AtomicReference<ImageReader?>()
        val deviceRef = AtomicReference<CameraDevice?>()
        val sessionRef = AtomicReference<CameraCaptureSession?>()

        fun complete(bytes: ByteArray?) {
            if (finished.compareAndSet(false, true)) {
                result.set(bytes)
                latch.countDown()
            }
        }

        try {
            val stateCallback = object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    deviceRef.set(camera)
                    try {
                        val reader = ImageReader.newInstance(
                            size.width, size.height, ImageFormat.JPEG, 1
                        )
                        readerRef.set(reader)
                        reader.setOnImageAvailableListener({ r ->
                            try {
                                val image = r.acquireLatestImage()
                                if (image != null) {
                                    val buffer = image.planes[0].buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    image.close()
                                    complete(bytes)
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "image read failed", e)
                                complete(null)
                            }
                        }, handler)

                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(reader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    sessionRef.set(session)
                                    try {
                                        val request = camera.createCaptureRequest(
                                            CameraDevice.TEMPLATE_STILL_CAPTURE
                                        ).apply {
                                            addTarget(reader.surface)
                                            set(
                                                CaptureRequest.CONTROL_MODE,
                                                CameraMetadata.CONTROL_MODE_AUTO
                                            )
                                            set(CaptureRequest.JPEG_QUALITY, 85.toByte())
                                        }.build()
                                        session.capture(
                                            request,
                                            object : CameraCaptureSession.CaptureCallback() {
                                                override fun onCaptureFailed(
                                                    s: CameraCaptureSession,
                                                    r: CaptureRequest,
                                                    failure: android.hardware.camera2.CaptureFailure
                                                ) {
                                                    complete(null)
                                                }
                                            },
                                            handler
                                        )
                                    } catch (e: Exception) {
                                        Log.w(TAG, "capture request failed", e)
                                        complete(null)
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    complete(null)
                                }
                            },
                            handler
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "capture session failed", e)
                        complete(null)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    complete(null)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    complete(null)
                }
            }
            cm.openCamera(cameraId, stateCallback, handler)
            val done = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            if (!done) complete(null)
            return result.get()
        } catch (e: Exception) {
            Log.w(TAG, "camera capture failed", e)
            return null
        } finally {
            try {
                sessionRef.get()?.close()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                deviceRef.get()?.close()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                readerRef.get()?.close()
            } catch (e: Exception) {
                // نادیده
            }
            try {
                thread.quitSafely()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }
}
