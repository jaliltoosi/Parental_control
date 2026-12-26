package ir.parentalcontrol.core.store

import android.content.Context
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** اطلاعات یک عکس/اسکرین‌شات ذخیره‌شده در گالری والدین */
data class PhotoMeta(
    val id: String,
    val kind: String,
    val takenAt: Long,
    val childName: String
) {
    val isScreenshot: Boolean get() = kind == KIND_SCREENSHOT
    val isFrontCamera: Boolean get() = kind == KIND_CAMERA_FRONT
    val isBackCamera: Boolean get() = kind == KIND_CAMERA_BACK
    val isAutoScreenshot: Boolean get() = kind == KIND_AUTO_SCREENSHOT

    companion object {
        const val KIND_SCREENSHOT = "screen"
        const val KIND_CAMERA_FRONT = "camera_front"
        const val KIND_CAMERA_BACK = "camera_back"
        const val KIND_AUTO_SCREENSHOT = "auto_screen"
    }
}

/**
 * گالری خصوصی والدین: عکس‌ها/اسکرین‌شات‌ها به‌صورت جداگانه با AES-256-GCM
 * (کلید سخت‌افزاری AndroidKeyStore در [AesCipher]) در `filesDir/photos/` ذخیره می‌شوند.
 * نام و نوع و زمان عکس هم داخل همان فایل رمزشده است؛ به‌صورت پیش‌فرض هیچ نسخهٔ خامی
 * در حافظهٔ مشترک یا گالری سیستم نوشته نمی‌شود و نمایش فقط از داخل برنامه و پشت قفل والدین است.
 * ذخیرهٔ صریح در گالری گوشی والد فقط با اقدام مستقیم همان والد (از `PhotoGalleryActivity`) انجام می‌شود.
 */
object PhotoStore {

    private const val DIR = "photos"
    private const val PREFIX = "p_"
    private const val SUFFIX = ".enc"
    private const val MAGIC = "PCPHOTO1"

    private val lock = ReentrantLock()
    @Volatile
    private var appContext: Context? = null
    private var photosDir: File? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
        photosDir = File(context.applicationContext.filesDir, DIR).apply { mkdirs() }
    }

    private fun dir(): File {
        photosDir?.let { return it }
        val ctx = appContext ?: throw IllegalStateException(
            "PhotoStore.attach(context) باید قبل از استفاده فراخوانی شود"
        )
        return File(ctx.filesDir, DIR).apply { mkdirs() }
    }

    private fun fileFor(id: String): File = File(dir(), "$PREFIX$id$SUFFIX")

    /** ذخیرهٔ عکس (JPEG) به‌صورت رمزگذاری‌شده؛ در صورت موفقیت اطلاعات عکس برمی‌گردد */
    fun save(kind: String, takenAt: Long, childName: String, jpeg: ByteArray): PhotoMeta? = lock.withLock {
        if (jpeg.isEmpty()) return@withLock null
        return@withLock try {
            val id = "${takenAt}_${UUID.randomUUID().toString().take(8)}"
            val meta = PhotoMeta(id, kind, takenAt, childName.trim().ifEmpty { "—" })
            val file = fileFor(id)
            val tmp = File(dir(), "$PREFIX$id.tmp")
            tmp.writeBytes(AesCipher.encrypt(encode(meta, jpeg)))
            if (!tmp.renameTo(file)) {
                tmp.delete()
                return@withLock null
            }
            meta
        } catch (e: Exception) {
            null
        }
    }

    /** فهرست عکس‌ها از جدیدترین به قدیمی‌ترین */
    fun list(): List<PhotoMeta> = lock.withLock {
        val files = dir().listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?: return@withLock emptyList()
        files.mapNotNull { file ->
            try {
                val id = file.name.removePrefix(PREFIX).removeSuffix(SUFFIX)
                decodeMeta(AesCipher.decrypt(file.readBytes()), id)
            } catch (e: Exception) {
                null
            }
        }.sortedByDescending { it.takenAt }
    }

    /** خواندن JPEG رمزگشایی‌شده برای نمایش در گالری */
    fun loadJpeg(id: String): ByteArray? = lock.withLock {
        return@withLock try {
            val file = fileFor(id)
            if (!file.exists()) return@withLock null
            val plain = AesCipher.decrypt(file.readBytes())
            decodeJpeg(plain)
        } catch (e: Exception) {
            null
        }
    }

    fun delete(id: String): Boolean = lock.withLock {
        try {
            fileFor(id).delete()
        } catch (e: Exception) {
            false
        }
    }

    fun deleteAll(): Int = lock.withLock {
        val files = dir().listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?: return@withLock 0
        var count = 0
        files.forEach { if (it.delete()) count++ }
        count
    }

    fun totalSizeBytes(): Long = lock.withLock {
        dir().listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?.sumOf { it.length() } ?: 0L
    }

    // ---------- قالب فایل: MAGIC\nkind\ntakenAt\nchildNameBase64\n<jpeg> ----------

    private fun encode(meta: PhotoMeta, jpeg: ByteArray): ByteArray {
        val safeKind = meta.kind.replace('\n', ' ').take(32)
        val nameB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(meta.childName.toByteArray(Charsets.UTF_8))
        val header = "$MAGIC\n$safeKind\n${meta.takenAt}\n$nameB64\n"
        return header.toByteArray(Charsets.UTF_8) + jpeg
    }

    private fun decodeMeta(plain: ByteArray, id: String): PhotoMeta? {
        val headerEnd = findHeaderEnd(plain) ?: return null
        val lines = String(plain, 0, headerEnd, Charsets.UTF_8).split('\n')
        if (lines.size < 4 || lines[0] != MAGIC) return null
        val kind = lines[1]
        val takenAt = lines[2].toLongOrNull() ?: return null
        val childName = try {
            String(Base64.getUrlDecoder().decode(lines[3]), Charsets.UTF_8)
        } catch (e: Exception) {
            "—"
        }
        return PhotoMeta(id, kind, takenAt, childName)
    }

    private fun decodeJpeg(plain: ByteArray): ByteArray? {
        val headerEnd = findHeaderEnd(plain) ?: return null
        if (!String(plain, 0, minOf(headerEnd, MAGIC.length), Charsets.UTF_8).startsWith(MAGIC)) return null
        val start = headerEnd + 1
        if (start >= plain.size) return null
        return plain.copyOfRange(start, plain.size)
    }

    /** اندیس آخرین '\n' سرآیند (پیش از شروع JPEG) */
    private fun findHeaderEnd(plain: ByteArray): Int? {
        if (plain.size < MAGIC.length + 4) return null
        var newlines = 0
        for (i in plain.indices) {
            if (plain[i] == '\n'.code.toByte()) {
                newlines++
                if (newlines == 4) return i
            }
        }
        return null
    }
}
