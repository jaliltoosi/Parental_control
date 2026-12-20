package ir.parentalcontrol.core.store

import ir.parentalcontrol.core.model.AlertEntry
import ir.parentalcontrol.core.model.AppUsage
import ir.parentalcontrol.core.model.ChatMessageEntry
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.model.NoteEntry
import ir.parentalcontrol.core.model.SearchEntry
import ir.parentalcontrol.core.model.SiteVisit
import org.json.JSONArray
import org.json.JSONObject

/**
 * کدگذاری JSON گزارش روزانه (بدون وابستگی خارجی — از org.json خود اندروید).
 * خروجی فشرده و تک‌خطی تا حجم فایل کم بماند.
 */
object ReportCodec {

    fun toJson(r: DailyReport): String {
        val root = JSONObject()
        root.put("v", 1)
        root.put("date", r.date)
        root.put("updatedAt", r.updatedAt)
        root.put("screenTimeMs", r.screenTimeMs)
        root.put("anon", r.anonSessions)

        root.put("apps", JSONArray().apply {
            r.apps.forEach { a ->
                put(JSONObject().apply {
                    put("p", a.pkg)
                    put("l", a.label)
                    put("ms", a.usageMs)
                    put("o", a.opens)
                    put("f", a.firstOpenAt)
                    put("u", a.lastOpenAt)
                    if (a.openTimes.isNotEmpty()) {
                        put("ot", JSONArray().apply { a.openTimes.forEach { t -> put(t) } })
                    }
                })
            }
        })

        root.put("sites", JSONArray().apply {
            r.sites.forEach { s ->
                put(JSONObject().apply {
                    put("h", s.host)
                    put("n", s.visits)
                    put("f", s.firstAt)
                    put("u", s.lastAt)
                    if (s.blocked) put("b", 1)
                    if (s.times.isNotEmpty()) {
                        put("t", JSONArray().apply { s.times.forEach { t -> put(t) } })
                    }
                    if (s.links.isNotEmpty()) {
                        put("lk", JSONArray().apply { s.links.forEach { l -> put(l) } })
                    }
                    if (s.queries.isNotEmpty()) {
                        put("sq", JSONArray().apply { s.queries.forEach { q -> put(q) } })
                    }
                })
            }
        })

        root.put("alerts", JSONArray().apply {
            r.alerts.forEach { a ->
                put(JSONObject().apply {
                    put("t", a.at)
                    put("k", a.type)
                    put("m", a.message)
                    put("id", a.key)
                })
            }
        })

        root.put("notes", JSONArray().apply {
            r.notes.forEach { n ->
                put(JSONObject().apply {
                    put("t", n.at)
                    put("m", n.text)
                })
            }
        })

        root.put("msgs", JSONArray().apply {
            r.messages.forEach { m ->
                put(JSONObject().apply {
                    put("t", m.at)
                    put("p", m.pkg)
                    put("a", m.appLabel)
                    put("m", m.text)
                })
            }
        })

        root.put("srch", JSONArray().apply {
            r.searches.forEach { s ->
                put(JSONObject().apply {
                    put("t", s.at)
                    put("p", s.pkg)
                    put("a", s.appLabel)
                    put("q", s.query)
                })
            }
        })

        return root.toString()
    }

    fun fromJson(json: String): DailyReport {
        val root = JSONObject(json)
        return DailyReport(
            date = root.getString("date"),
            updatedAt = root.optLong("updatedAt", 0L),
            screenTimeMs = root.optLong("screenTimeMs", 0L),
            anonSessions = root.optInt("anon", 0),
            apps = root.optJSONArray("apps").toAppList(),
            sites = root.optJSONArray("sites").toSiteList(),
            alerts = root.optJSONArray("alerts").toAlertList(),
            notes = root.optJSONArray("notes").toNoteList(),
            messages = root.optJSONArray("msgs").toMessageList(),
            searches = root.optJSONArray("srch").toSearchList()
        )
    }

    private fun JSONArray?.toAppList(): List<AppUsage> {
        if (this == null) return emptyList()
        val out = ArrayList<AppUsage>(length())
        for (i in 0 until length()) {
            val o = getJSONObject(i)
            out.add(
                AppUsage(
                    pkg = o.getString("p"),
                    label = o.optString("l", o.getString("p")),
                    usageMs = o.optLong("ms"),
                    opens = o.optInt("o"),
                    firstOpenAt = o.optLong("f"),
                    lastOpenAt = o.optLong("u"),
                    openTimes = o.optJSONArray("ot").toLongList()
                )
            )
        }
        return out
    }

    private fun JSONArray?.toSiteList(): List<SiteVisit> {
        if (this == null) return emptyList()
        val out = ArrayList<SiteVisit>(length())
        for (i in 0 until length()) {
            val o = getJSONObject(i)
            out.add(
                SiteVisit(
                    host = o.getString("h"),
                    visits = o.optInt("n", 1),
                    firstAt = o.optLong("f"),
                    lastAt = o.optLong("u"),
                    blocked = o.optInt("b", 0) == 1,
                    times = o.optJSONArray("t").toLongList(),
                    links = o.optJSONArray("lk").toStringList(),
                    queries = o.optJSONArray("sq").toStringList()
                )
            )
        }
        return out
    }

    private fun JSONArray?.toAlertList(): List<AlertEntry> {
        if (this == null) return emptyList()
        val out = ArrayList<AlertEntry>(length())
        for (i in 0 until length()) {
            val o = getJSONObject(i)
            out.add(
                AlertEntry(
                    at = o.optLong("t"),
                    type = o.optString("k"),
                    message = o.optString("m"),
                    key = o.optString("id")
                )
            )
        }
        return out
    }

    private fun JSONArray?.toNoteList(): List<NoteEntry> {
        if (this == null) return emptyList()
        val out = ArrayList<NoteEntry>(length())
        for (i in 0 until length()) {
            val o = getJSONObject(i)
            out.add(NoteEntry(at = o.optLong("t"), text = o.optString("m")))
        }
        return out
    }

    private fun JSONArray?.toMessageList(): List<ChatMessageEntry> {
        if (this == null) return emptyList()
        val out = ArrayList<ChatMessageEntry>(length())
        for (i in 0 until length()) {
            val o = getJSONObject(i)
            val pkg = o.optString("p")
            val text = o.optString("m")
            if (pkg.isNotEmpty() && text.isNotEmpty()) {
                out.add(
                    ChatMessageEntry(
                        at = o.optLong("t"),
                        pkg = pkg,
                        appLabel = o.optString("a", pkg),
                        text = text
                    )
                )
            }
        }
        return out
    }

    private fun JSONArray?.toSearchList(): List<SearchEntry> {
        if (this == null) return emptyList()
        val out = ArrayList<SearchEntry>(length())
        for (i in 0 until length()) {
            val o = getJSONObject(i)
            val pkg = o.optString("p")
            val query = o.optString("q")
            if (pkg.isNotEmpty() && query.isNotEmpty()) {
                out.add(
                    SearchEntry(
                        at = o.optLong("t"),
                        pkg = pkg,
                        appLabel = o.optString("a", pkg),
                        query = query
                    )
                )
            }
        }
        return out
    }

    private fun JSONArray?.toLongList(): List<Long> {
        if (this == null) return emptyList()
        val out = ArrayList<Long>(length())
        for (i in 0 until length()) out.add(getLong(i))
        return out
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val v = optString(i)
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }
}
