package ir.parentalcontrol.app.screen

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.PhotoZoomDialog
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.PhotoExporter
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
 * ([ParentalAuth.GateGuard]) نمایش داده نمی‌شوند. والد می‌تواند هر عکس یا همه را
 * به‌صورت صریح در گالری گوشی خود ذخیره و از گالری برنامه/گوشی حذف کند.
 */
class PhotoGalleryActivity : AppCompatActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var container: LinearLayout
    private lateinit var btnDeleteAll: Button
    private lateinit var btnSaveAll: Button
    private var loadJob: Job? = null
    private var lastAutoSyncAt = 0L
    private var galleryMetas: List<PhotoMeta> = emptyList()
    private var pendingStorageAction: (() -> Unit)? = null

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingStorageAction
            pendingStorageAction = null
            if (granted) {
                action?.invoke()
            } else if (!isFinishing && !isDestroyed) {
                Ui.message(
                    findViewById(R.id.galleryRoot),
                    R.string.photo_storage_permission_denied
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_gallery)
        settings = SettingsStore(this)
        container = findViewById(R.id.containerPhotos)
        btnDeleteAll = findViewById(R.id.btnDeleteAllPhotos)
        btnSaveAll = findViewById(R.id.btnSaveAllPhotos)
        findViewById<Button>(R.id.btnGalleryBack).setOnClickListener { finish() }
        btnDeleteAll.setOnClickListener { confirmDeleteAll() }
        btnSaveAll.setOnClickListener { saveAllPhotosToPhone() }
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
        galleryMetas = items.map { it.first }
        val hasItems = items.isNotEmpty()
        btnDeleteAll.visibility = if (hasItems) View.VISIBLE else View.GONE
        btnSaveAll.visibility = if (hasItems) View.VISIBLE else View.GONE
        if (!hasItems) {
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
            item.findViewById<Button>(R.id.btnSavePhoto).setOnClickListener {
                savePhotoToPhone(meta)
            }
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
            // نمایش تمام‌صفحهٔ عکس با پس‌زمینهٔ مشکی؛ زوم دو انگشتی/دوبار لمس و جابه‌جایی با کشیدن؛ لمس کوتاه پنجره را می‌بندد
            PhotoZoomDialog.show(
                activity = activity,
                bitmap = bmp,
                contentDescription = "${kindLabel(meta)} — ${meta.childName}",
                onSave = { savePhotoToPhone(meta) },
                onDelete = { confirmDelete(meta) },
                onDismiss = {
                    // آزادسازی حافظهٔ تصویر تمام‌صفحه
                    try {
                        bmp.recycle()
                    } catch (e: Exception) {
                        // نادیده
                    }
                }
            )
        }
    }

    // ---------- ذخیره در گالری گوشی والد و حذف ----------

    private fun withStoragePermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            action()
            return
        }
        pendingStorageAction = action
        try {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } catch (e: Exception) {
            pendingStorageAction = null
            Ui.message(
                findViewById(R.id.galleryRoot),
                R.string.photo_storage_permission_denied
            )
        }
    }

    private fun savePhotoToPhone(meta: PhotoMeta) {
        withStoragePermission {
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) {
                    try {
                        val jpeg = PhotoStore.loadJpeg(meta.id) ?: return@withContext false
                        PhotoExporter.saveToGallery(applicationContext, meta, jpeg) != null
                    } catch (e: Exception) {
                        false
                    }
                }
                if (!isFinishing && !isDestroyed) {
                    Ui.message(
                        findViewById(R.id.galleryRoot),
                        if (saved) R.string.photo_saved_to_phone
                        else R.string.photo_save_to_phone_failed
                    )
                }
            }
        }
    }

    private fun saveAllPhotosToPhone() {
        val metas = galleryMetas
        if (metas.isEmpty()) {
            Ui.message(findViewById(R.id.galleryRoot), R.string.photo_gallery_empty)
            return
        }
        withStoragePermission {
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) {
                    var ok = 0
                    for (meta in metas) {
                        try {
                            val jpeg = PhotoStore.loadJpeg(meta.id) ?: continue
                            if (PhotoExporter.saveToGallery(applicationContext, meta, jpeg) != null) {
                                ok++
                            }
                        } catch (e: Exception) {
                            // عکس بعدی امتحان می‌شود
                        }
                    }
                    ok
                }
                if (isFinishing || isDestroyed) return@launch
                val msg = if (saved == metas.size) {
                    getString(R.string.photos_saved_to_phone, PersianDigits.of(saved))
                } else {
                    getString(
                        R.string.photos_saved_to_phone_partial,
                        PersianDigits.of(saved),
                        PersianDigits.of(metas.size)
                    )
                }
                Ui.message(findViewById(R.id.galleryRoot), msg)
            }
        }
    }

    private fun confirmDelete(meta: PhotoMeta) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.btn_delete_photo)
            .setMessage(R.string.photo_delete_confirm)
            .setPositiveButton(R.string.btn_delete_photo) { _, _ ->
                performDelete(meta)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun performDelete(meta: PhotoMeta) {
        lifecycleScope.launch {
            val exported = withContext(Dispatchers.IO) {
                PhotoStore.delete(meta.id)
                PhotoExporter.deleteExported(applicationContext, meta)
            }
            if (isFinishing || isDestroyed) return@launch
            Ui.message(
                findViewById(R.id.galleryRoot),
                if (exported > 0) R.string.photo_deleted_with_phone_copy
                else R.string.photo_deleted
            )
            loadPhotos()
        }
    }

    private fun confirmDeleteAll() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.photo_gallery_delete_all)
            .setMessage(R.string.photo_delete_all_confirm)
            .setPositiveButton(R.string.photo_gallery_delete_all) { _, _ ->
                lifecycleScope.launch {
                    val (count, exported) = withContext(Dispatchers.IO) {
                        val removed = PhotoStore.deleteAll()
                        val exportedCount = PhotoExporter.deleteAllExported(applicationContext)
                        removed to exportedCount
                    }
                    if (isFinishing || isDestroyed) return@launch
                    Ui.message(
                        findViewById(R.id.galleryRoot),
                        if (exported > 0) R.string.photos_deleted_with_phone_copy
                        else R.string.photos_deleted
                    )
                    if (count > 0) loadPhotos()
                }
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
