package ir.parentalcontrol.app.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.PhotoMeta
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import ir.parentalcontrol.core.time.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * گالری خصوصی والدین برای عکس‌ها و اسکرین‌شات‌های گرفته‌شده از گوشی فرزند.
 * همهٔ فایل‌ها رمزگذاری‌شده در فضای خصوصی برنامه‌اند و بدون عبور از قفل والدین
 * ([ParentalAuth.GateGuard]) نمایش داده نمی‌شوند.
 */
class PhotoGalleryActivity : AppCompatActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var container: LinearLayout
    private lateinit var btnDeleteAll: Button
    private var loadJob: Job? = null
    private var lastAutoSyncAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_gallery)
        settings = SettingsStore(this)
        container = findViewById(R.id.containerPhotos)
        btnDeleteAll = findViewById(R.id.btnDeleteAllPhotos)
        findViewById<Button>(R.id.btnGalleryBack).setOnClickListener { finish() }
        btnDeleteAll.setOnClickListener { confirmDeleteAll() }
        loadPhotos()
        syncAutoShotsFromChildren()
    }

    /**
     * دریافت خودکار اسکرین‌شات‌های خودکار در انتظار از گوشی فرزندان (در صورت در دسترس بودن
     * در شبکهٔ محلی) تا بدون باز کردن صفحهٔ مشاهدهٔ زنده در گالری والدین ظاهر شوند.
     */
    private fun syncAutoShotsFromChildren() {
        val children = settings.childProfiles()
        if (children.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncAt < 5_000L) return
        lastAutoSyncAt = now
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) {
                var total = 0
                for (child in children) {
                    try {
                        val ep = P2PClient.discover(
                            child.uid, child.username, child.password, attempts = 1
                        ) ?: continue
                        total += AutoShotSync.fetchPending(
                            ep, child.uid, child.username, child.password, child.name
                        )
                    } catch (e: Exception) {
                        // فرزند بعدی امتحان می‌شود
                    }
                }
                total
            }
            if (count > 0 && !isFinishing && !isDestroyed) {
                Ui.message(
                    findViewById(R.id.galleryRoot),
                    getString(R.string.auto_shots_synced, PersianDigits.of(count))
                )
                loadPhotos()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtGalleryAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
        syncAutoShotsFromChildren()
    }

    private fun loadPhotos() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                // اسکرین‌شات‌های خودکارِ در انتظار انتقال، در گوشی فرزند نمایش داده نمی‌شوند
                PhotoStore.list()
                    .filter { settings.isParentRole || !it.isAutoScreenshot }
                    .map { meta ->
                        meta to decodeThumb(PhotoStore.loadJpeg(meta.id))
                    }
            }
            if (isFinishing || isDestroyed) return@launch
            render(items)
        }
    }

    private fun render(items: List<Pair<PhotoMeta, Bitmap?>>) {
        container.removeAllViews()
        btnDeleteAll.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        if (items.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(R.string.photo_gallery_empty)
                textSize = 13f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                setPadding(0, 16, 0, 16)
            })
            return
        }
        items.forEach { (meta, thumb) ->
            val item = layoutInflater.inflate(R.layout.item_photo, container, false)
            val image = item.findViewById<ImageView>(R.id.imgPhotoThumb)
            if (thumb != null) image.setImageBitmap(thumb)
            val info = "${kindLabel(meta)} — ${meta.childName} — ${formatDate(meta.takenAt)}"
            item.findViewById<TextView>(R.id.txtPhotoInfo).text = info
            image.setOnClickListener { openFullView(meta) }
            item.findViewById<View>(R.id.txtPhotoTapHint).setOnClickListener { openFullView(meta) }
            item.findViewById<Button>(R.id.btnDeletePhoto).setOnClickListener {
                confirmDelete(meta)
            }
            container.addView(item)
        }
    }

    private fun openFullView(meta: PhotoMeta) {
        val activity = this
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                decodeFull(PhotoStore.loadJpeg(meta.id))
            }
            if (isFinishing || isDestroyed) return@launch
            if (bmp == null) {
                Ui.message(findViewById(R.id.galleryRoot), R.string.photo_save_failed)
                return@launch
            }
            // نمایش تمام‌صفحهٔ عکس با پس‌زمینهٔ مشکی؛ لمس تصویر یا کلید بازگشت آن را می‌بندد
            val imageView = ImageView(activity).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.BLACK)
                adjustViewBounds = false
                contentDescription = "${kindLabel(meta)} — ${meta.childName}"
                isClickable = true
                setOnClickListener { /* بستن با لمس تصویر */ }
            }
            val root = FrameLayout(activity).apply {
                setBackgroundColor(Color.BLACK)
                addView(imageView)
            }
            val dialog = android.app.Dialog(
                activity,
                android.R.style.Theme_Black_NoTitleBar_Fullscreen
            )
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
            imageView.setOnClickListener { dialog.dismiss() }
            dialog.setOnDismissListener {
                // آزادسازی حافظهٔ تصویر تمام‌صفحه
                try {
                    imageView.setImageDrawable(null)
                    bmp.recycle()
                } catch (e: Exception) {
                    // نادیده
                }
            }
            dialog.show()
        }
    }

    private fun confirmDelete(meta: PhotoMeta) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.btn_delete_photo)
            .setMessage(R.string.photo_delete_confirm)
            .setPositiveButton(R.string.btn_delete_photo) { _, _ ->
                PhotoStore.delete(meta.id)
                Ui.message(findViewById(R.id.galleryRoot), R.string.photo_deleted)
                loadPhotos()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDeleteAll() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.photo_gallery_delete_all)
            .setMessage(R.string.photo_delete_all_confirm)
            .setPositiveButton(R.string.photo_gallery_delete_all) { _, _ ->
                val count = PhotoStore.deleteAll()
                Ui.message(findViewById(R.id.galleryRoot), R.string.photos_deleted)
                if (count > 0) loadPhotos()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun kindLabel(meta: PhotoMeta): String = getString(
        when {
            meta.isAutoScreenshot -> R.string.photo_kind_auto_screen
            meta.isScreenshot -> R.string.photo_kind_screen
            meta.isFrontCamera -> R.string.photo_kind_camera_front
            else -> R.string.photo_kind_camera_back
        }
    )

    private fun formatDate(millis: Long): String =
        "${TimeUtil.formatDateFa(TimeUtil.dayKey(millis))} ${PersianDigits.of(TimeUtil.formatTime(millis))}"

    private fun decodeThumb(jpeg: ByteArray?): Bitmap? {
        if (jpeg == null) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > 900) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeFull(jpeg: ByteArray?): Bitmap? {
        if (jpeg == null) return null
        return try {
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        } catch (e: Exception) {
            null
        }
    }
}
