package ir.parentalcontrol.app.screen

import ir.parentalcontrol.core.store.ChildConfig
import ir.parentalcontrol.core.store.ChildProfile
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.PhotoCrypto

/**
 * ارسال تنظیمات اختصاصی هر فرزند (سایت‌ها، شبکه‌های اجتماعی و تنظیمات عمومی)
 * از گوشی والدین به گوشی فرزند از طریق اتصال مستقیم P2P و به‌صورت رمزگذاری‌شده.
 */
object ChildConfigSync {

    fun push(
        child: ChildProfile,
        config: ChildConfig,
        attempts: Int = 2
    ): Boolean {
        val endpoint = P2PClient.discover(
            child.uid, child.username, child.password, attempts
        ) ?: return false
        val auth = P2PClient.authHeader(child.username, child.password)
        val encrypted = PhotoCrypto.encrypt(
            ChildConfigCodec.toJson(config).toByteArray(Charsets.UTF_8),
            child.username,
            child.password,
            child.uid
        ) ?: return false
        return P2PClient.postBytes(endpoint, "/config/apply", auth, encrypted, 8000)
    }

    /** اگر والدین تنظیماتی برای این فرزند ذخیره کرده‌اند، در اتصال P2P روی گوشی فرزند اعمال شود */
    fun pushIfConfigured(settings: SettingsStore, child: ChildProfile, attempts: Int = 1): Boolean {
        if (!settings.hasChildConfig(child.id)) return false
        return push(child, settings.childConfig(child.id), attempts)
    }
}
