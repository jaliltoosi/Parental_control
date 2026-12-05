# توسعه و دیباگ در VS Code

## ۱. پیش‌نیازهای یک‌بار مقدماتی

1. **JDK 17** — نصب موجود: `C:\Program Files\Eclipse Adoptium\jdk-17.0.4.101-hotspot`
   - `build.bat` خودکار `JAVA_HOME` را تنظیم می‌کند؛ برای اجرای دستی Gradle:
     ```bat
     set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.4.101-hotspot"
     ```
2. **Android SDK** — مسیر در `local.properties` (`sdk.dir=C:\Sdk`)
3. **افزونه‌های پیشنهادی VS Code**:
   - `vscjava.vscode-android-pack` (یا دستی: Kotlin، Android iOS Emulator، Gradle)
   - `naco-siren.language-kotlin-syntax` (هایلایت Kotlin)
   - `redhat.java` (JDK 17 را انتخاب کنید)
   - `mikestead.dotenv` — اختیاری

## ۲. دستورهای کلیدی (Terminal داخل VS Code)

```bat
:: بیلد کامل + تست
build.bat testDebugUnitTest assembleDebug

:: فقط تست‌ها
build.bat testDebugUnitTest

:: نصب روی گوشی متصل
C:\Sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk

:: اجرای برنامه
C:\Sdk\platform-tools\adb.exe shell am start -n ir.parentalcontrol.app/ir.parentalcontrol.app.MainActivity

:: لاگ‌های زنده برنامه
C:\Sdk\platform-tools\adb.exe logcat -s MonitorService:V BrowserA11y:V AndroidRuntime:E
```

> در بار اول، دانلود Gradle 8.9 و وابستگی‌ها انجام می‌شود (بسته به شبکه چند دقیقه).

## ۳. اجرای تست‌ها در VS Code

- پنل «Test» → اجرای تک‌تک تست‌های `core` (JalaliTest, ReportCodecTest)
- یا از ترمینال: `build.bat testDebugUnitTest --tests "ir.parentalcontrol.core.*"`
- گزارش HTML: `core/build/reports/tests/testDebugUnitTest/index.html`

## ۴. دیباگ برنامه (روش‌ها)

### الف) دیباگ با خطایاب (Java/Android Debugger) — ساده‌ترین روش
1. `C:\Sdk\platform-tools\adb.exe` باید گوشی را ببیند (`adb devices`)
2. در VS Code: پنل Run → «Java: Attach Remote Process» یا پیکربندی زیر را بسازید:

```jsonc
// .vscode/launch.json
{
  "version": "0.2.0",
  "configurations": [
    {
      "type": "java",
      "name": "Debug: attach to device",
      "request": "attach",
      "hostName": "localhost",
      "port": 5005
    }
  ]
}
```

3. بیلد debug با دیباگ‌پذیری و نصب:
   ```bat
   build.bat assembleDebug
   C:\Sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
   ```
4. اجرای با debug-agent در گوشی:
   ```bat
   C:\Sdk\platform-tools\adb.exe shell am start -D -n ir.parentalcontrol.app/ir.parentalcontrol.app.MainActivity
   ```
5. سپس پیکربندی بالا را اجرا کنید و breakpointها را بگذارید.

### ب) دیباگ با `adb logcat` (بدون breakpoint)
```bat
C:\Sdk\platform-tools\adb.exe logcat -c
C:\Sdk\platform-tools\adb.exe logcat -s MonitorService:V BrowserA11y:V System.out:V
```

### ج) بازسازی سریع (Edit → Save → Install)
```bat
build.bat assembleDebug && C:\Sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

## ۵. بررسی سلامت پس از تغییرات

```bat
:: ۱) تست‌ها
build.bat testDebugUnitTest
:: ۲) بیلد release با R8 (مطمئن شوید خرابی ProGuard ندارد)
build.bat assembleRelease
```

## ۶. عیب‌یابی رایج

| مشکل | راه‌حل |
|------|--------|
| `JAVA_HOME is set to an invalid directory` | از `build.bat` استفاده کنید یا `JAVA_HOME` را به JDK 17 اشاره دهید |
| `PKIX path building failed` هنگام دانلود Gradle | در این شبکه `distributionUrl` روی فایل محلی است (`gradle/wrapper/gradle-wrapper.properties`)؛ برای بار اول فایل `gradle-8.9-bin.zip` را دانلود و مسیر را تنظیم کنید |
| `resource attr/... not found` | فایل لی‌اوت را از نظر `?android:attr/...` در برابر `?attr/...` بررسی کنید |
| تست‌ها `NullPointerException` روی JSON | وابستگی `testImplementation("org.json:json:...")` نباید حذف شود |
| مجوزهای MIUI با adb داده نمی‌شود | از صفحه آشناسازیِ خود برنامه استفاده کنید (تنظیمات ← مجوزهای ویژه) |
| گزارش‌ها خالی است | اول `Usage Access` را فعال کنید و چند دقیقه با گوشی کار کنید، سپس داشبورد را باز کنید |

## ۷. قراردادهای کدنویسی

- زبان: Kotlin با `kotlin.code.style=official`
- نام‌گذاری فارسی برای رشته‌های UI در `res/values/strings.xml` (بدون متن hardcode در لی‌اوت)
- هر ماژول فقط به ماژول‌های بالاتر در زنجیره وابستگی مجاز است: `app → monitor → core`
- منطق داده فقط در `core` (بدون Android UI) تا تست‌پذیر بماند
- تغییر مدل داده = به‌روزرسانی `ReportCodec` + تست `ReportCodecTest`
