package ir.parentalcontrol.core.util

import ir.parentalcontrol.core.model.MAX_CHAT_TEXT_LEN

/**
 * پالایش متن‌های استخراج‌شده از صفحه پیام‌رسان‌ها و کادرهای جست‌وجو.
 *
 * هدف: نگه‌داشتن متن واقعی پیام‌ها/جست‌وجوها و حذف برچسب‌های رابط کاربری
 * (ساعت، تاریخ، دکمه‌ها، شمارنده‌ها و …). این کلاس خالص و قابل تست است.
 */
object ChatTextFilter {

    private val SEARCH_HINTS = listOf(
        "search", "جست", "جستجو", "جست‌وجو", "جست و جو", "یافتن", "find", "explore", "کاوش",
        "filter", "فیلتر"
    )

    /** عبارت‌های دقیقاً برابر با دکمه‌ها/برچسب‌های رابط کاربری (پس از نرمال‌سازی) */
    private val NOISE_EXACT: Set<String> = setOf(
        // فارسی
        "ارسال", "پیام", "پیام جدید", "پیام‌ها", "پیام ها", "گفتگو", "گفتگوها",
        "جستجو", "جست‌وجو", "جست و جو", "جستجو در پیام‌ها",
        "تنظیمات", "بازگشت", "لغو", "تأیید", "تایید", "بستن", "ذخیره", "حذف",
        "کپی", "پاسخ", "فوروارد", "هدایت", "ویرایش", "گزارش", "اطلاعات", "بیشتر",
        "تماس", "تماس تصویری", "تماس صوتی", "تماس جدید", "ویس", "پیام صوتی",
        "ضبط صدا", "دوربین", "گالری", "عکس", "تصویر", "فیلم", "ویدیو", "فایل",
        "مکان", "موقعیت", "مخاطب", "مخاطبین", "استیکر", "ایموجی", "گیف", "پیوست",
        "آنلاین", "آفلاین", "آخرین بازدید", "در حال نوشتن", "در حال ضبط", "امروز",
        "دیروز", "دوشنبه", "سه‌شنبه", "سه شنبه", "چهارشنبه", "پنجشنبه", "پنج‌شنبه",
        "جمعه", "شنبه", "یکشنبه", "یک‌شنبه", "هفته", "ماه", "سال",
        "خوانده نشده", "پیام خوانده نشده", "پیام‌های ذخیره‌شده", "ذخیره‌شده",
        "کانال", "کانال‌ها", "کانال ها", "گروه", "گروه‌ها", "گروه ها", "شخصی",
        "همه", "بدون پیام", "پیامی وجود ندارد", "شروع گفتگو", "برای جستجو تایپ کنید",
        "شبکه‌های اجتماعی", "بایگانی", "سنجاق‌شده", "سنجاق شده", "بی‌صدا", "بی صدا",
        "مسدود", "مسدود کردن", "حذف گفتگو", "پاک کردن", "انتخاب", "انتخاب همه",
        "پایان", "بعدی", "قبلی", "باز کردن", "اشتراک‌گذاری", "ارسال به",
        // انگلیسی
        "send", "message", "messages", "new message", "new chat", "chat", "chats",
        "search", "search messages", "settings", "back", "cancel", "done", "close",
        "delete", "copy", "reply", "forward", "edit", "report", "info", "more",
        "call", "video call", "voice call", "new call", "voice message", "voice",
        "record", "camera", "gallery", "photo", "photos", "video", "videos", "file",
        "files", "location", "contacts", "contact", "sticker", "stickers", "emoji",
        "gif", "attach", "attachment", "online", "offline", "last seen", "typing",
        "recording", "today", "yesterday", "monday", "tuesday", "wednesday",
        "thursday", "friday", "saturday", "sunday", "week", "month", "year",
        "unread", "unread messages", "saved messages", "saved", "channel", "channels",
        "group", "groups", "personal", "all", "no messages", "no messages yet",
        "start chat", "type to search", "type a message", "archive", "archived",
        "pinned", "mute", "unmute", "block", "unblock", "clear chat", "select",
        "select all", "next", "previous", "open", "share", "forwarded",
        "reply to", "read more", "show more", "see more", "view", "view all"
    )

    private val TIME_ONLY = Regex(
        "^[\\s]*[0-9۰-۹]{1,2}[:：][0-9۰-۹]{2}([:：][0-9۰-۹]{2})?" +
            "(\\s*([ap]m|ق\\.?ظ|ب\\.?ظ|ق|ب))?[\\s]*$",
        RegexOption.IGNORE_CASE
    )
    private val DATE_ONLY = Regex(
        "^[\\s]*[0-9۰-۹]{1,4}([\\/\\-.]|[ ]?[/][ ]?)[0-9۰-۹]{1,2}([\\/\\-.]|[ ]?[/][ ]?)[0-9۰-۹]{1,4}[\\s]*$"
    )
    private val COUNTER_ONLY = Regex("^[\\s]*[+＋]?[0-9۰-۹]{1,4}[\\s]*$")
    private val PUNCT_ONLY = Regex("^[\\s\\p{Punct}•·…۔،؛]+$")

    /** فشرده‌سازی فاصله‌های اضافه و محدودکردن طول متن برای ذخیره */
    fun clean(raw: String): String =
        raw.trim()
            .replace(Regex("[ \\t\\u00A0]+"), " ")
            .take(MAX_CHAT_TEXT_LEN)

    /** نرمال‌سازی برای مقایسه/حذف تکراری (حروف عربی/فارسی و فاصله‌های اضافه) */
    fun normalize(raw: String): String {
        val cleaned = raw.trim().lowercase()
        val sb = StringBuilder(cleaned.length)
        var lastWasSpace = false
        for (c in cleaned) {
            val mapped = when (c) {
                'ي' -> 'ی'
                'ك' -> 'ک'
                'ة' -> 'ه'
                else -> c
            }
            if (mapped.isWhitespace()) {
                if (!lastWasSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(mapped)
                lastWasSpace = false
            }
        }
        return sb.toString().trimEnd()
    }

    /** آیا متن، فقط برچسب/عنصر رابط کاربری است و نباید به‌عنوان پیام ذخیره شود؟ */
    fun isNoise(raw: String): Boolean {
        val cleaned = clean(raw)
        if (cleaned.isEmpty()) return true
        val norm = normalize(cleaned)
        if (norm.isEmpty()) return true
        if (norm in NOISE_EXACT) return true
        if (PUNCT_ONLY.matches(cleaned)) return true
        if (TIME_ONLY.matches(cleaned)) return true
        if (DATE_ONLY.matches(cleaned)) return true
        if (COUNTER_ONLY.matches(cleaned)) return true
        return false
    }

    /** متن معتبر برای ذخیره به‌عنوان پیام چت */
    fun isMessageText(raw: String): Boolean = !isNoise(raw)

    /** متن معتبر برای ذخیره به‌عنوان عبارت جست‌وجو */
    fun isSearchQuery(raw: String): Boolean {
        val cleaned = clean(raw)
        if (cleaned.length < 2 || cleaned.length > 160) return false
        // نشانی وب یا شناسه‌ای که شبیه آدرس است، عبارت جست‌وجو نیست
        if (cleaned.contains("://") || cleaned.startsWith("www.", ignoreCase = true)) return false
        return !isNoise(cleaned)
    }

    /** آیا این گره (کادر متنی) یک کادر جست‌وجوست؟ بر اساس شناسه/توضیح/راهنمای کادر */
    fun isSearchField(viewId: String?, contentDesc: String?, hint: String?): Boolean {
        val all = buildString {
            if (!viewId.isNullOrBlank()) append(viewId.lowercase()).append(' ')
            if (!contentDesc.isNullOrBlank()) append(contentDesc.lowercase()).append(' ')
            if (!hint.isNullOrBlank()) append(hint.lowercase()).append(' ')
        }
        if (all.isBlank()) return false
        return SEARCH_HINTS.any { all.contains(it) }
    }
}
