package ir.parentalcontrol.app.screen

import ir.parentalcontrol.core.store.PhotoMeta
import ir.parentalcontrol.core.store.PhotoStore
import ir.parentalcontrol.core.util.PhotoCrypto
import org.json.JSONArray

/**
 * دریافت اسکرین‌شات‌های خودکار از گوشی فرزند روی اتصال P2P و ذخیرهٔ آن‌ها در
 * گالری خصوصی والدین. فقط اسکرین‌شات‌هایی که در حین اشتراک زنده گرفته شده‌اند
 * منتقل می‌شوند و پس از ذخیرهٔ موفق، نسخهٔ موقت روی گوشی فرزند حذف می‌شود.
 */
object AutoShotSync {

    fun fetchPending(
        endpoint: P2PClient.Endpoint,
        uid: String,
        user: String,
        pass: String,
        childName: String
    ): Int {
        val auth = P2PClient.authHeader(user, pass)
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
