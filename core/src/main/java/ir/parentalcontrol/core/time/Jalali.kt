package ir.parentalcontrol.core.time

import java.time.LocalDate

/**
 * تبدیل تقویم میلادی به جلالی (هجری شمسی) و برعکس.
 *
 * پیاده‌سازی الگوریتم استاندارد jalaali-js (پروژه Behrang Noruzi Niya) با پروانه MIT.
 * صحت با تست‌های واحد در [ir.parentalcontrol.core.JalaliTest] (اول فروردین + چرخه کامل) تضمین می‌شود.
 */
object Jalali {

    private val breaks = intArrayOf(
        -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
        1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178
    )

    val monthNames = arrayOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    val weekdayNames = arrayOf(
        "شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه"
    )

    /** تاریخ جلالی */
    data class Date(val year: Int, val month: Int, val day: Int) {
        /** شماره روز هفته: ۰ = شنبه … ۶ = جمعه */
        val weekday: Int
            get() = Math.floorMod(toGregorian(this).dayOfWeek.value + 1, 7)
    }

    private data class Cal(val leap: Int, val gy: Int, val march: Int)

    /** میلادی → جلالی */
    fun fromGregorian(date: LocalDate): Date = d2j(g2d(date.year, date.monthValue, date.dayOfMonth))

    /** جلالی → میلادی */
    fun toGregorian(j: Date): LocalDate {
        val g = d2g(j2d(j.year, j.month, j.day))
        return LocalDate.of(g.first, g.second, g.third)
    }

    fun format(date: LocalDate): String {
        val j = fromGregorian(date)
        return "${j.day} ${monthNames[j.month - 1]} ${j.year}"
    }

    fun weekdayOf(date: LocalDate): String =
        weekdayNames[Math.floorMod(date.dayOfWeek.value + 1, 7)]

    // ---------- هسته الگوریتم ----------

    private fun jalCal(jy: Int, withoutLeap: Boolean): Cal {
        val bl = breaks.size
        val gy = jy + 621
        var leapJ = -14
        var jp = breaks[0]
        if (jy < jp || jy >= breaks[bl - 1]) throw IllegalArgumentException("Invalid Jalaali year $jy")

        var jump = 0
        var i = 1
        while (i < bl) {
            val jm = breaks[i]
            jump = jm - jp
            if (jy < jm) break
            leapJ += (jump / 33) * 8 + (jump % 33) / 4
            jp = jm
            i++
        }
        val n = jy - jp
        leapJ += (n / 33) * 8 + ((n % 33) + 3) / 4
        if (jump % 33 == 4 && jump - n == 4) leapJ += 1

        val leapG = gy / 4 - ((gy / 100) + 1) * 3 / 4 - 150
        val march = 20 + leapJ - leapG
        if (withoutLeap) return Cal(0, gy, march)

        var n2 = n
        if (jump - n < 6) n2 = n - jump + (jump + 4) / 33 * 33
        var leap = ((n2 + 1) % 33 - 1) % 4
        if (leap == -1) leap = 4
        return Cal(leap, gy, march)
    }

    private fun g2d(gy: Int, gm: Int, gd: Int): Int {
        var d = ((gy + (gm - 8) / 6 + 100100) * 1461) / 4
        d += (153 * ((gm + 9) % 12) + 2) / 5
        d += gd - 34840408
        val a = (gy + 100100 + (gm - 8) / 6) / 100
        d = d - (a * 3) / 4 + 752
        return d
    }

    private fun d2g(jdn: Int): Triple<Int, Int, Int> {
        var g = 4 * jdn + 139361631
        g += (((4 * jdn + 183187720) / 146097) * 3) / 4 * 4 - 3908
        val i = ((g % 1461) / 4) * 5 + 308
        val gd = (i % 153) / 5 + 1
        val gm = (i / 153) % 12 + 1
        val gy = g / 1461 - 100100 + (8 - gm) / 6
        return Triple(gy, gm, gd)
    }

    private fun j2d(jy: Int, jm: Int, jd: Int): Int {
        val r = jalCal(jy, true)
        return g2d(r.gy, 3, r.march) + (jm - 1) * 31 - (jm / 7) * (jm - 7) + jd - 1
    }

    private fun d2j(jdn: Int): Date {
        val gy = d2g(jdn).first
        var jy = gy - 621
        val r = jalCal(jy, false)
        val jdn1f = g2d(r.gy, 3, r.march)
        var k = jdn - jdn1f
        if (k >= 0) {
            if (k <= 185) return Date(jy, 1 + k / 31, k % 31 + 1)
            k -= 186
        } else {
            jy -= 1
            k += 179
            if (r.leap == 1) k += 1
        }
        return Date(jy, 7 + k / 30, k % 30 + 1)
    }
}
