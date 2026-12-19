package ir.parentalcontrol.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** ابزارهای زمان و ارقام فارسی */
object TimeUtil {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    private val dayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** کلید روز (yyyy-MM-dd) برای یک زمان */
    fun dayKey(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().format(dayFormatter)

    fun todayKey(): String = dayKey(System.currentTimeMillis())

    /** ابتدای روز (نیمه‌شب) */
    fun dayStart(dateKey: String): Long =
        LocalDate.parse(dateKey).atStartOfDay(zone).toInstant().toEpochMilli()

    /** انتهای روز (آخرین لحظه) */
    fun dayEnd(dateKey: String): Long =
        LocalDate.parse(dateKey).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1

    fun dayStartToday(): Long = dayStart(todayKey())

    fun shiftDays(dateKey: String, days: Int): String =
        LocalDate.parse(dateKey).plusDays(days.toLong()).format(dayFormatter)

    fun today(): LocalDate = LocalDate.now(zone)

    /** ساعت «HH:mm» */
    fun formatTime(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalTime().format(timeFormatter)

    /** تاریخ جلالی خوانا: «۱۴ آذر ۱۴۰۵» */
    fun formatDateFa(dateKey: String): String =
        PersianDigits.of(Jalali.format(LocalDate.parse(dateKey)))

    fun weekdayFa(dateKey: String): String = Jalali.weekdayOf(LocalDate.parse(dateKey))

    /** «۱۴ آذر ۱۴۰۵ — شنبه» */
    fun formatDateFullFa(dateKey: String): String =
        "${weekdayFa(dateKey)} ${formatDateFa(dateKey)}"

    /** مدت به فارسی: «۲ ساعت و ۳۵ دقیقه» */
    fun formatDuration(ms: Long): String {
        val totalMin = ms / 60_000
        if (totalMin < 1) return "کمتر از یک دقیقه"
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "${PersianDigits.of(m)} دقیقه"
            m == 0L -> "${PersianDigits.of(h)} ساعت"
            else -> "${PersianDigits.of(h)} ساعت و ${PersianDigits.of(m)} دقیقه"
        }
    }

    /** ساعت‌های یک روز به‌صورت بازه: «۰۸:۳۰ تا ۱۰:۱۵» */
    fun formatRange(first: Long, last: Long): String =
        "${formatTime(first)} تا ${formatTime(last)}"

    /** «۳ دقیقه پیش» */
    fun formatRelative(millis: Long): String {
        val diff = System.currentTimeMillis() - millis
        val min = diff / 60_000
        return when {
            min < 1 -> "همین حالا"
            min < 60 -> "${PersianDigits.of(min)} دقیقه پیش"
            min < 60 * 24 -> "${PersianDigits.of(min / 60)} ساعت پیش"
            else -> "${PersianDigits.of(min / (60 * 24))} روز پیش"
        }
    }

    fun localDateTimeOf(millis: Long): LocalDateTime =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
}

/** ارقام فارسی */
object PersianDigits {
    private val fa = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')

    fun of(text: String): String = buildString(text.length) {
        for (c in text) {
            append(if (c in '0'..'9') fa[c - '0'] else c)
        }
    }

    fun of(value: Int): String = of(value.toString())
    fun of(value: Long): String = of(value.toString())

    /** تبدیل ارقام فارسی/عربی به انگلیسی (برای ورودی‌های عددی مثل محدودیت‌ها) */
    fun toAscii(text: String): String = buildString(text.length) {
        for (c in text) {
            append(
                when (c) {
                    in '۰'..'۹' -> '0' + (c - '۰')
                    in '٠'..'٩' -> '0' + (c - '٠')
                    else -> c
                }
            )
        }
    }
}
