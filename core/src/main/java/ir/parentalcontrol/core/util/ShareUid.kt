package ir.parentalcontrol.core.util

import java.security.SecureRandom

/**
 * شناسه اتصال (UID) یکتای گوشی فرزند برای «نمایش زنده صفحه».
 * ۸ نویسه از الفبای بدون نویسه‌های مبهم (0/O/1/I) — قابل تایپ و خواندن آسان.
 */
object ShareUid {

    const val LENGTH = 8
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun generate(random: SecureRandom = SecureRandom()): String {
        val chars = CharArray(LENGTH)
        for (i in 0 until LENGTH) {
            chars[i] = ALPHABET[random.nextInt(ALPHABET.length)]
        }
        return String(chars)
    }

    /**
     * نرمال‌سازی ورودی کاربر: حذف فاصله/خط تیره، تبدیل ارقام فارسی/عربی و بزرگ کردن حروف.
     */
    fun normalize(input: String): String {
        val sb = StringBuilder(LENGTH)
        for (ch in input) {
            val c = when (ch) {
                in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')
                in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')
                else -> ch
            }
            if (c.isLetterOrDigit()) sb.append(c.uppercaseChar())
        }
        return sb.toString()
    }

    /** آیا [uid] یک شناسه اتصال معتبر (۸ نویسه از الفبای مجاز) است؟ */
    fun isValid(uid: String): Boolean =
        uid.length == LENGTH && uid.all { it in ALPHABET }

    /** نمایش خوانا برای کاربر: XXXX-XXXX */
    fun format(uid: String): String =
        if (uid.length == LENGTH) uid.substring(0, 4) + "-" + uid.substring(4) else uid
}
