package ir.parentalcontrol.core.store

/**
 * پروفایل ذخیره‌شدهٔ یک فرزند برای «مشاهده زنده صفحه».
 * [uid] شناسهٔ اتصال یکتای گوشی فرزند و [username]/[password] حساب والدین
 * تعریف‌شده روی همان گوشی است. این اطلاعات در SecurePrefs رمزگذاری‌شده نگهداری می‌شود.
 */
data class ChildProfile(
    val id: String,
    val name: String,
    val uid: String,
    val username: String,
    val password: String
)
