package ir.parentalcontrol.app.screen

import ir.parentalcontrol.core.store.PhotoMeta
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.util.PhotoCrypto
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.DataInputStream

/**
 * دریافت اسکرین‌شات‌های خودکار از گوشی فرزند روی اتصال P2P و ذخیرهٔ آن‌ها در
 * گالری خصوصی والدین. فقط اسکرین‌شات‌هایی که در حین اشتراک زنده گرفته شده‌اند
 * منتقل می‌شوند و پس از ذخیرهٔ موفق، نسخهٔ موقت روی گوشی فرزند حذف می‌شود.
 *
 * برای سرعت بیشتر از مسیر گروهی `/auto-shots/batch` (فشرده‌شده و چندتایی در یک
 * پاسخ رمزگذاری‌شده) استفاده می‌شود؛ در صورت نبود آن روی سرور قدیمی به مسیر
 * تکی `/auto-shots/list|get|ack` برمی‌گردد.
 */
object AutoShotSync {

    private const val BATCH_LIMIT = 12
    private const val MAX_ROUNDS = 30

    fun fetchPending(
        endpoint: P2PClient.Endpoint,
        uid: String,
        user: String,
        pass: String,
        childName: String
    ): Int {
        val auth = P2PClient.authHeader(user, pass)
        var savedCount = 0
        var legacyTried = false
        var round = 0
        while (round < MAX_ROUNDS) {
            round++
            val encBatch = P2PClient.getBytes(
                endpoint, "/auto-shots/batch?limit=$BATCH_LIMIT", auth, 15000
            )
            if (encBatch == null) {
                // سرور قدیمی فاقد مسیر batch است
                if (!legacyTried) {
                    legacyTried = true
                    savedCount += fetchLegacy(endpoint, auth, uid, user, pass, childName)
                }
                break
            }
            val plain = PhotoCrypto.decrypt(encBatch, user, pass, uid) ?: break
            var count = 0
            val ids = ArrayList<String>()
            val din = DataInputStream(ByteArrayInputStream(plain))
            try {
                count = din.readInt()
                if (count in 1..50) {
                    for (i in 0 until count) {
                        val idLen = din.readUnsignedShort()
                        if (idLen <= 0 || idLen > 200) {
                            count = 0
                            break
                        }
                        val idBytes = ByteArray(idLen)
                        din.readFully(idBytes)
                        val id = String(idBytes, Charsets.UTF_8)
                        val takenAt = din.readLong()
                        val jpgLen = din.readInt()
                        if (jpgLen <= 0 || jpgLen > 4_000_000) {
                            count = 0
                            break
                        }
                        val jpeg = ByteArray(jpgLen)
                        din.readFully(jpeg)
                        val saved = PhotoStore.save(
                            PhotoMeta.KIND_AUTO_SCREENSHOT, takenAt, childName, jpeg
                        )
                        if (saved != null) {
                            savedCount++
                            ids.add(id)
                        }
                    }
                }
            } catch (e: Exception) {
                // بستهٔ ناقص/خراب؛ ادامه نمی‌دهیم
                count = 0
            } finally {
                try {
                    din.close()
                } catch (e: Exception) {
                    // نادیده
                }
            }
            if (count <= 0) break
            if (ids.isNotEmpty()) {
                P2PClient.getBytes(
                    endpoint,
                    "/auto-shots/ack-batch?ids=${ids.joinToString(",")}",
                    auth,
                    5000
                )
            } else {
                break
            }
            if (count < BATCH_LIMIT) {
                // ممکن است باز هم موردی مانده باشد؛ دور بعد پاسخ خالی می‌دهد و پایان می‌یابد
                continue
            }
        }
        return savedCount
    }

    private fun fetchLegacy(
        endpoint: P2PClient.Endpoint,
        auth: String,
        uid: String,
        user: String,
        pass: String,
        childName: String
    ): Int {
        val encList = P2PClient.getBytes(endpoint, "/auto-shots/list", auth, 6000) ?: return 0
        val listJson = PhotoCrypto.decrypt(encList, user, pass, uid)?.toString(Charsets.UTF_8)
            ?: return 0
        val arr = try {
            JSONArray(listJson)
        } catch (e: Exception) {
            return 0
        }
        var savedCount = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            if (id.isBlank()) continue
            val takenAt = obj.optLong("takenAt", System.currentTimeMillis())
            val enc = P2PClient.getBytes(endpoint, "/auto-shots/get?id=$id", auth, 8000) ?: continue
            val jpeg = PhotoCrypto.decrypt(enc, user, pass, uid) ?: continue
            val saved = PhotoStore.save(PhotoMeta.KIND_AUTO_SCREENSHOT, takenAt, childName, jpeg)
            if (saved != null) {
                savedCount++
                P2PClient.getBytes(endpoint, "/auto-shots/ack?id=$id", auth, 4000)
            }
        }
        return savedCount
    }
}
