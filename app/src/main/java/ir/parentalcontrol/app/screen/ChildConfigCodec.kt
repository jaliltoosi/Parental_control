package ir.parentalcontrol.app.screen

import ir.parentalcontrol.core.store.ChildConfig
import org.json.JSONArray
import org.json.JSONObject

/** کدگذاری JSON تنظیمات اختصاصی هر فرزند برای انتقال رمزگذاری‌شده در P2P */
object ChildConfigCodec {

    fun toJson(c: ChildConfig): String {
        val o = JSONObject()
        o.put("screenLimitMin", c.screenLimitMin)
        o.put("socialLimitMin", c.socialLimitMin)
        o.put("blockCategories", c.blockCategories)
        o.put("monitoringEnabled", c.monitoringEnabled)
        o.put("socialPackages", JSONArray(c.socialPackages.toList()))
        o.put("blocklist", JSONArray(c.blocklist.toList()))
        return o.toString()
    }

    fun fromJson(json: String): ChildConfig? {
        return try {
            val o = JSONObject(json)
            ChildConfig(
                screenLimitMin = o.optInt("screenLimitMin", 240),
                socialLimitMin = o.optInt("socialLimitMin", 120),
                blockCategories = o.optBoolean("blockCategories", true),
                monitoringEnabled = o.optBoolean("monitoringEnabled", true),
                socialPackages = setOfArray(o.optJSONArray("socialPackages")),
                blocklist = setOfArray(o.optJSONArray("blocklist"))
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun setOfArray(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }
}
