package ir.parentalcontrol.app.util

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import ir.parentalcontrol.core.store.PhotoMeta

/**
 * ذخیرهٔ صریح عکس‌های گالری والدین در گالری عمومی گوشی والد (پوشهٔ Pictures/ParentalControl).
 * فقط با اقدام مستقیم والد (دکمهٔ «ذخیره در گالری گوشی») و پس از عبور از قفل والدین اجرا می‌شود.
 * نام فایل‌ها با پیشوند ثابت `parental_control_` ساخته می‌شود تا حذف عکس از گالری برنامه،
 * نسخهٔ ذخیره‌شده در گالری گوشی را هم پیدا و پاک کند.
 */
object PhotoExporter {

    const val ALBUM_DIR = "ParentalControl"
    private const val NAME_PREFIX = "parental_control_"
    private val collection: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    fun fileName(meta: PhotoMeta): String = "$NAME_PREFIX${meta.id}.jpg"

    /** ذخیرهٔ JPEG در گالری گوشی؛ اگر همین عکس قبلاً ذخیره شده باشد همان فایل بازنویسی می‌شود. */
    fun saveToGallery(context: Context, meta: PhotoMeta, jpeg: ByteArray): Uri? {
        val resolver = context.contentResolver
        val name = fileName(meta)
        val existing = findByName(resolver, name)
        if (existing != null) {
            try {
                resolver.openOutputStream(existing, "wt")?.use { it.write(jpeg) }
                    ?: return null
                return existing
            } catch (e: Exception) {
                // فایل قبلی قابل نوشتن نیست؛ پاک و از نو ساخته می‌شود
                try {
                    resolver.delete(existing, null, null)
                } catch (ignored: Exception) {
                    // ادامه با درج فایل تازه
                }
            }
        }
        return insertNew(resolver, name, jpeg)
    }

    private fun findByName(resolver: ContentResolver, name: String): Uri? {
        return try {
            resolver.query(
                collection,
                arrayOf(MediaStore.Images.Media._ID),
                "${MediaStore.Images.Media.DISPLAY_NAME}=?",
                arrayOf(name),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    ContentUris.withAppendedId(collection, cursor.getLong(0))
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun insertNew(resolver: ContentResolver, name: String, jpeg: ByteArray): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/" + ALBUM_DIR
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = try {
            resolver.insert(collection, values)
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("no output stream")
            out.use { it.write(jpeg) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            }
            uri
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (ignored: Exception) {
                // نادیده
            }
            null
        }
    }

    /** حذف نسخهٔ ذخیره‌شده در گالری گوشی برای یک عکس؛ تعداد ردیف‌های حذف‌شده برگردانده می‌شود. */
    fun deleteExported(context: Context, meta: PhotoMeta): Int {
        return try {
            context.contentResolver.delete(
                collection,
                "${MediaStore.Images.Media.DISPLAY_NAME}=?",
                arrayOf(fileName(meta))
            )
        } catch (e: Exception) {
            0
        }
    }

    /** حذف همهٔ نسخه‌های ذخیره‌شده توسط این برنامه در گالری گوشی. */
    fun deleteAllExported(context: Context): Int {
        return try {
            context.contentResolver.delete(
                collection,
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("$NAME_PREFIX%")
            )
        } catch (e: Exception) {
            0
        }
    }
}
