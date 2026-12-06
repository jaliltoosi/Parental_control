package ir.parentalcontrol.core

import ir.parentalcontrol.core.model.AlertEntry
import ir.parentalcontrol.core.model.AppUsage
import ir.parentalcontrol.core.model.DailyReport
import ir.parentalcontrol.core.model.NoteEntry
import ir.parentalcontrol.core.model.SiteVisit
import ir.parentalcontrol.core.store.ReportCodec
import ir.parentalcontrol.core.util.DomainUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportCodecTest {

    @Test
    fun roundTrip() {
        val report = DailyReport(
            date = "2026-12-05",
            updatedAt = 1764900000000L,
            screenTimeMs = 7_500_000L,
            apps = listOf(
                AppUsage(
                    pkg = "org.telegram.messenger",
                    label = "تلگرام",
                    usageMs = 3_000_000L,
                    opens = 12,
                    firstOpenAt = 100L,
                    lastOpenAt = 200L,
                    openTimes = listOf(100L, 150L, 200L)
                )
            ),
            sites = listOf(
                SiteVisit("example.com", 4, 100L, 200L, blocked = false, times = listOf(110L, 190L)),
                SiteVisit("bad.example.org", 1, 150L, 160L, blocked = true, times = listOf(155L))
            ),
            alerts = listOf(AlertEntry(300L, "SCREEN_LIMIT", "عبور از محدودیت", "SCREEN_LIMIT@2026-12-05")),
            notes = listOf(NoteEntry(400L, "کانال X با رضایت فرزند")),
            anonSessions = 2
        )
        val back = ReportCodec.fromJson(ReportCodec.toJson(report))
        assertEquals(report, back)
    }

    @Test
    fun minimalJson() {
        val back = ReportCodec.fromJson("""{"date":"2026-12-05"}""")
        assertEquals("2026-12-05", back.date)
        assertEquals(0, back.apps.size)
        assertTrue(back.alerts.isEmpty())
    }

    /** فایل‌های قدیمی (بدون زمان‌های دقیق) باید بدون خطا خوانده شوند */
    @Test
    fun backwardCompatibleJson() {
        val legacy = """{"v":1,"date":"2026-12-05","apps":[{"p":"com.x","l":"X","ms":1000,"o":2,"f":1,"u":2}],""" +
            """"sites":[{"h":"a.com","n":1,"f":1,"u":2}]}"""
        val back = ReportCodec.fromJson(legacy)
        assertEquals(1, back.apps.size)
        assertTrue(back.apps[0].openTimes.isEmpty())
        assertEquals(1, back.sites.size)
        assertTrue(back.sites[0].times.isEmpty())
    }

    @Test
    fun domainNormalization() {
        assertEquals("example.com", DomainUtil.normalizeHost("https://www.example.com/path?q=1"))
        assertEquals("example.com", DomainUtil.normalizeHost("HTTPS://example.com"))
        assertNull(DomainUtil.normalizeHost("chrome://settings"))
        assertNull(DomainUtil.normalizeHost("about:blank"))
        assertNull(DomainUtil.normalizeHost("localhost"))
        // هرگز بخش user:pass را نگه نمی‌داریم (رمز عبور کاربر ذخیره نمی‌شود)
        assertNull(DomainUtil.normalizeHost("user:pass@example.com"))
        // بدون «://» و با علامت @: ممکن است ایمیل/اطلاعات ورود باشد → ذخیره نمی‌شود
        assertNull(DomainUtil.normalizeHost("user@example.com/path"))
        assertNull(DomainUtil.normalizeHost("https://user@example.com"))
    }

    @Test
    fun blocklistMatching() {
        val blocks = setOf("bad-site.ir", "example.org")
        assertTrue(DomainUtil.matchesList("www.bad-site.ir", blocks))
        assertTrue(DomainUtil.matchesList("sub.bad-site.ir", blocks))
        assertFalse(DomainUtil.matchesList("good-site.ir", blocks))
        // دامنه اصلی با کلیدواژه دسته‌بندی
        assertTrue(DomainUtil.isBlocked("xx-porn-site.com", emptySet()))
        assertTrue(DomainUtil.isBlocked("casino.example.com", emptySet()))
        assertFalse(DomainUtil.isBlocked("example.com", emptySet()))
        // امکان غیرفعال‌کردن دسته‌ها توسط والد
        assertFalse(DomainUtil.isBlocked("casino.example.com", emptySet(), useCategories = false))
    }
}
