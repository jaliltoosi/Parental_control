package ir.parentalcontrol.app.screen

import ir.parentalcontrol.core.util.ShareUid

/**
 * پروتکل سادهٔ کشف گوشی فرزند در شبکهٔ محلی بر اساس «شناسه اتصال (UID)».
 *
 * والدین UID را وارد می‌کنند؛ برنامه یک بستهٔ UDP روی شبکهٔ محلی می‌فرستد
 * (`PC_DISCOVER <UID>`) و گوشی فرزند در صورت فعال بودن اشتراک زنده با
 * `PC_HERE <UID> <HTTP_PORT>` پاسخ می‌دهد. سپس اتصال تصویری روی HTTP و با
 * احراز هویت والدین برقرار می‌شود. هیچ سرور خارجی در میان نیست.
 */
object ShareDiscovery {

    const val UDP_PORT = 8090
    const val DISCOVER_PREFIX = "PC_DISCOVER"
    const val REPLY_PREFIX = "PC_HERE"
    const val MAX_PACKET = 128

    data class Reply(val uid: String, val httpPort: Int)

    fun discoverPacket(uid: String): ByteArray =
        "$DISCOVER_PREFIX ${ShareUid.normalize(uid)}".toByteArray(Charsets.US_ASCII)

    fun replyPacket(uid: String, httpPort: Int): ByteArray =
        "$REPLY_PREFIX ${ShareUid.normalize(uid)} $httpPort".toByteArray(Charsets.US_ASCII)

    /** استخراج UID از بستهٔ درخواست کشف */
    fun parseDiscover(text: String): String? {
        val parts = text.trim().split(Regex("\\s+"))
        if (parts.size != 2 || parts[0] != DISCOVER_PREFIX) return null
        val uid = ShareUid.normalize(parts[1])
        return if (ShareUid.isValid(uid)) uid else null
    }

    /** استخراج UID و پورت HTTP از بستهٔ پاسخ کشف */
    fun parseReply(text: String): Reply? {
        val parts = text.trim().split(Regex("\\s+"))
        if (parts.size != 3 || parts[0] != REPLY_PREFIX) return null
        val uid = ShareUid.normalize(parts[1])
        val port = parts[2].toIntOrNull() ?: return null
        if (!ShareUid.isValid(uid) || port !in 1..65535) return null
        return Reply(uid, port)
    }
}
