package ir.parentalcontrol.core

/** شناسه بسته‌های شناخته‌شده — مشترک بین رابط کاربری و سرویس پایش */
object KnownPackages {

    /** مرورگرهای شناخته‌شده (برای فعال‌سازی رهگیری شفاف دامنه‌ها) */
    val browsers: Set<String> = setOf(
        "com.android.chrome",
        "com.google.android.chrome",
        "com.google.android.apps.chrome",
        "org.mozilla.firefox",
        "org.mozilla.focus",
        "org.mozilla.fenix",
        "com.sec.android.app.sbrowser",
        "com.android.browser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.max",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.duckduckgo.mobile.android",
        "com.UCMobile",
        "com.uc.browser",
        "com.naver.whale",
        "net.oneplus.browser",
        "com.yandex.browser",
        "com.baidu.browser"
    )

    /** شبکه‌های اجتماعی پیش‌فرض (فهرست قابل ویرایش در تنظیمات) */
    val defaultSocial: Set<String> = setOf(
        "ir.eitaa.messenger",
        "com.mahdiyar.bale",
        "com.shad.child",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.whatsapp",
        "com.whatsapp.w4b"
    )

    /**
     * کاتالوگ شبکه‌های اجتماعی پرکاربرد برای «افزودن» در تنظیمات.
     * ترتیب نمایش در جدول افزودن: این موارد اولویت دارند؛ هر برنامه نصب‌شده‌ای هم قابل انتخاب است.
     * (بسته‌های ناموجود بی‌ضررند؛ فقط هنگامی که واقعاً نصب شده باشند نمایش داده می‌شوند)
     */
    val socialCatalog: LinkedHashMap<String, String> = linkedMapOf(
        // پیام‌رسان‌های ایرانی
        "ir.eitaa.messenger" to "ایتا",
        "com.mahdiyar.bale" to "بله",
        "com.shad.child" to "شاد",
        "ir.medu.shad" to "شاد",
        "com.soroush.app" to "سروش",
        "com.soroush.android" to "سروش",
        "com.rbika.app" to "روبیکا",
        "app.rbmain.a" to "روبیکا",
        "im.gap.android" to "گپ",
        "com.gap.ir" to "گپ",
        "com.gapafzar.messenger" to "گپ",
        "com.gapafzar.nasimrezvan" to "نسیم",
        "ir.nasim" to "نسیم",
        "org.telegram.messenger" to "تلگرام",
        "org.telegram.messenger.web" to "تلگرام (وب)",
        // پیام‌رسان‌های جهانی
        "com.whatsapp" to "واتساپ",
        "com.whatsapp.w4b" to "واتساپ بیزینس",
        "jp.naver.line.android" to "لاین",
        "org.thoughtcrime.securesignaldesktop" to "سیگنال",
        "org.thoughtcrime.securesms" to "سیگنال",
        "com.facebook.orca" to "مسنجر فیسبوک",
        // شبکه‌های اجتماعی
        "com.instagram.android" to "اینستاگرام",
        "com.twitter.android" to "توییتر / X",
        "com.zhiliaoapp.musically" to "تیک‌تاک",
        "com.facebook.katana" to "فیسبوک",
        "com.google.android.youtube" to "یوتیوب",
        "com.reddit.frontpage" to "ردیت",
        "com.pinterest" to "پینترست",
        "com.snapchat.android" to "اسنپ‌چت",
        "com.discord" to "دیسکورد"
    )

    fun isSocialCatalog(pkg: String): Boolean = socialCatalog.containsKey(pkg)

    fun socialLabel(pkg: String): String? = socialCatalog[pkg]

    /**
     * پیام‌رسان‌های شناخته‌شده برای ذخیرهٔ متن چت و متن جست‌وجو.
     * علاوه بر این فهرست، هر برنامه‌ای که اندروید با دسته APP_MESSAGING یا به‌عنوان
     * پیام‌رسان پیش‌فرض پیامک معرفی شود نیز در سرویس دسترسی‌پذیری پشتیبانی می‌شود.
     */
    val messengers: Set<String> = setOf(
        // پیام‌رسان‌های ایرانی
        "ir.eitaa.messenger",
        "com.mahdiyar.bale",
        "com.shad.child",
        "ir.medu.shad",
        "com.soroush.app",
        "com.soroush.android",
        "com.rbika.app",
        "app.rbmain.a",
        "im.gap.android",
        "com.gap.ir",
        "com.gapafzar.messenger",
        "com.gapafzar.nasimrezvan",
        "ir.nasim",
        // تلگرام
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.plus",
        "org.telegram.messenger.beta",
        "org.thunderdog.challegram",
        // پیام‌رسان‌های جهانی
        "com.whatsapp",
        "com.whatsapp.w4b",
        "jp.naver.line.android",
        "org.thoughtcrime.securesms",
        "org.thoughtcrime.securesignaldesktop",
        "com.facebook.orca",
        "com.viber.voip",
        "com.imo.android.imoim",
        "com.tencent.mm",
        "com.discord",
        "com.snapchat.android",
        "com.instagram.android",
        "com.skype.raider",
        "com.microsoft.teams",
        "com.Slack",
        "com.zalo",
        // پیامک/پیام‌رسان پیش‌فرض گوشی
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.android.messaging"
    )

    fun isMessenger(pkg: String): Boolean = pkg in messengers

    fun isBrowser(pkg: String): Boolean = pkg in browsers
}
