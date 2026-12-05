package ir.parentalcontrol.core

import ir.parentalcontrol.core.time.Jalali
import ir.parentalcontrol.core.time.TimeUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * تست صحت تبدیل تاریخ جلالی — لنگرهای تاریخی + چرخه کامل.
 */
class JalaliTest {

    private fun j(y: Int, m: Int, d: Int) = Jalali.Date(y, m, d)

    @Test
    fun nowruzAnchors() {
        // اول فروردین سال‌های مختلف (تاریخ‌های میلادی تأییدشده)
        assertEquals(j(1403, 1, 1), Jalali.fromGregorian(LocalDate.of(2024, 3, 20)))
        assertEquals(j(1404, 1, 1), Jalali.fromGregorian(LocalDate.of(2025, 3, 21)))
        assertEquals(j(1405, 1, 1), Jalali.fromGregorian(LocalDate.of(2026, 3, 21)))
        assertEquals(j(1399, 1, 1), Jalali.fromGregorian(LocalDate.of(2020, 3, 20)))
        assertEquals(j(1400, 1, 1), Jalali.fromGregorian(LocalDate.of(2021, 3, 21)))
        assertEquals(j(1358, 1, 1), Jalali.fromGregorian(LocalDate.of(1979, 3, 21)))
        assertEquals(j(1379, 1, 1), Jalali.fromGregorian(LocalDate.of(2000, 3, 20)))
    }

    @Test
    fun knownDates() {
        // ۱۴ آذر ۱۴۰۵ = ۵ دسامبر ۲۰۲۶
        assertEquals(j(1405, 9, 14), Jalali.fromGregorian(LocalDate.of(2026, 12, 5)))
        // ۱ فروردین ۱۴۰۲ = ۲۱ مارس ۲۰۲۳
        assertEquals(j(1402, 1, 1), Jalali.fromGregorian(LocalDate.of(2023, 3, 21)))
        // ۳۰ بهمن ۱۴۰۳ = ۱۹ فوریه ۲۰۲۵
        assertEquals(j(1403, 11, 30), Jalali.fromGregorian(LocalDate.of(2025, 2, 18)))
    }

    @Test
    fun roundTripAcrossTwoCenturies() {
        var date = LocalDate.of(1950, 1, 1)
        val end = LocalDate.of(2100, 1, 1)
        while (date.isBefore(end)) {
            val back = Jalali.toGregorian(Jalali.fromGregorian(date))
            assertEquals("برگشت برای $date", date, back)
            date = date.plusDays(37)
        }
    }

    @Test
    fun persianWeekday() {
        // شنبه ۱۴ آذر ۱۴۰۵ = ۵ دسامبر ۲۰۲۶ (شنبه)
        assertEquals("شنبه", Jalali.weekdayOf(LocalDate.of(2026, 12, 5)))
        // اول فروردین ۱۴۰۵ = ۲۱ مارس ۲۰۲۶ (شنبه)
        assertEquals("شنبه", Jalali.weekdayOf(LocalDate.of(2026, 3, 21)))
        // ۴ دی ۱۴۰۴ = ۲۵ دسامبر ۲۰۲۵ (پنجشنبه)
        assertEquals("پنجشنبه", Jalali.weekdayOf(LocalDate.of(2025, 12, 25)))
    }

    @Test
    fun dayKeyAndFormatting() {
        assertEquals(10, TimeUtil.dayKey(1796472000000L).length)
        val formatted = TimeUtil.formatDateFa("2026-12-05")
        assertTrue("تاریخ جلالی باید فارسی باشد: $formatted", formatted.contains("۱۴۰۵"))
        assertTrue("باید آذر باشد: $formatted", formatted.contains("آذر"))
        assertEquals("۱۴ آذر ۱۴۰۵", formatted)
    }
}
