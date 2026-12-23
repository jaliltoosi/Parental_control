package ir.parentalcontrol.core.util

/**
 * پیام UDP درخواست والدین برای فعال‌سازی «اشتراک زندهٔ صفحه» روی گوشی فرزند.
 * فقط یک درخواست/اعلان است؛ شروع ضبط صفحه همچنان نیاز به تأیید صریح کاربر در
 * پنجرهٔ سیستمی MediaProjection دارد (محدودیت امنیتی اندروید).
 */
object ShareRequest {

    const val UDP_PORT = 8091
    const val PREFIX = "PC_REQSHARE"
    const val MAX_PACKET = 160
    /** اکشن داخلی برای تلاش خودکار در شروع اشتراک زنده هنگام درخواست والدین */
    const val ACTION_RESUME_SHARE = "ir.parentalcontrol.app.action.RESUME_SHARE"

    fun packet(uid: String, username: String): ByteArray =
        "$PREFIX ${ShareUid.normalize(uid)} ${username.trim()}".toByteArray(Charsets.UTF_8)

    /** خروجی: (uid نرمال‌شده، نام کاربری والدین) */
    fun parse(text: String): Pair<String, String>? {
        val parts = text.trim().split(Regex("\\s+"), limit = 3)
        if (parts.size != 3 || parts[0] != PREFIX) return null
        val uid = ShareUid.normalize(parts[1])
        val user = parts[2].trim()
        if (!ShareUid.isValid(uid) || user.isEmpty()) return null
        return uid to user
    }
}
