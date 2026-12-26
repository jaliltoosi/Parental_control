# معماری (ARCHITECTURE)

## نمای کلی ماژول‌ها

```
┌────────────────────────────────────────────────────────┐
│  :app  (ir.parentalcontrol.app)                       │
│  MainActivity · OnboardingActivity · ۴ Fragment       │
│  BarChartView · ParentalAuth/ParentalGate · Guide     │
└──────────────┬───────────────────────┬────────────────┘
               │                       │
┌──────────────▼───────────┐  ┌────────▼────────────────┐
│  :monitor                │  │  :core                  │
│  MonitorService (FGS)    │  │  Models · ReportCodec   │
│  BrowserAccessibility    │──►  ReportRepository        │
│  AlertManager            │  │  AesCipher (Keystore)   │
│  UsageCollector          │  │  SettingsStore · Jalali │
│  BootReceiver            │  │  DomainUtil · Exporter  │
└──────────────────────────┘  └─────────────────────────┘
```

قانون وابستگی: `app → monitor → core` و `app → core`؛ `core` هیچ وابستگی به UI یا سرویس ندارد.

## جریان داده (یک چرخه پایش)

```
هر ۱۵ دقیقه (MonitorService)
   │
   ├─ UsageCollector.collect(from=نیمه‌شب, to=الان)
   │     ├─ queryUsageStats(INTERVAL_DAILY) → مدت استفاده هر برنامه + جمع صفحه
   │     └─ queryEvents(MOVE_TO_FOREGROUND) → تعداد باز شدن + اولین/آخرین اجرا
   │
   ├─ ReportRepository.mutate(today) → به‌روزرسانی apps/screenTime
   │     └─ JSON فشرده → AES-256-GCM → filesDir/reports/r_yyyyMMdd.enc
   │
   ├─ AlertManager.compute(settings, report, accessibilityOn)
   │     ├─ SCREEN_LIMIT / APP_LIMIT / BLOCKED_SITE / ANON_MODE / SERVICE_OFF (فقط هشدار؛ بدون مسدودسازی یا بستن برنامه)
   │     └─ هر کلید فقط یک بار در روز → اعلان سیستمی (کانال alerts؛ در حالت مخفی کامل ارسال نمی‌شود و فقط در گزارش ثبت می‌گردد)
   │
   └─ به‌روزرسانی اعلان پایدار (کانال monitor؛ در حالت مخفی کامل MonitorService اجرا نمی‌شود، اعلانی وجود ندارد و همین همگام‌سازی هر ۱۵ دقیقه با MonitorJobService/JobScheduler انجام می‌شود)

BrowserAccessibilityService (همیشه؛ فیلتر بسته در کد: مرورگرهای شناخته‌شده و پیام‌رسان‌ها)
   │
   ├─ مرورگر: پیمایش سطح‌به‌سطح (BFS) گره‌های UI (حداکثر ۳۰۰ گره، عمق ۱۴)
   │     ├─ استخراج میزبان دامنه → DomainUtil.normalizeHost
   │     │     └─ رد هرچیزی شبیه ایمیل/رمز/آدرس غیرمرورگری
   │     ├─ ثبت عبارت جست‌وجوی استاندارد در SiteVisit.queries + SearchEntry
   │     └─ کلیدواژه‌های حالت ناشناس (Incognito/ناشناس/…)
   │
   ├─ پیام‌رسان‌ها (ایرانی/جهانی + دسته APP_MESSAGING و پیامک پیش‌فرض): پیمایش صفحه (حداکثر ۳۵۰ گره)
   │     ├─ شناسایی کادر ورود پیام (EditText غیرجست‌وجو) → صفحه گفت‌وگو
   │     │     └─ متن‌های ناحیه میانی صفحه → فیلتر نویز UI → ChatMessageEntry (با حذف تکراری)
   │     └─ کادر جست‌وجو (شناسه/توضیح/راهنما) → SearchEntry پس از ۰٫۶ ثانیه توقف تایپ و ذخیره فوری هنگام پاک‌شدن کادر/خروج از صفحه
   │
   └─ رشته پس‌زمینه:
         ├─ ثبت SiteVisit (بدون رد debounce ۴۵ ثانیه)
         ├─ بررسی فهرست مسدود → ثبت «تلاش» + هشدار
         ├─ شمارش anonSessions (حداکثر هر ۱۰ دقیقه) + هشدار
         └─ ذخیره پیام‌ها/جست‌وجوها در گزارش رمزگذاری‌شده روزانه (recordChatMessages/recordSearches)
```

## ذخیره‌سازی

| مورد | پیاده‌سازی |
|------|-----------|
| فایل گزارش | یک فایل به‌ازای هر روز: `filesDir/reports/r_14051205.enc` (نام تاریخ میلادی فشرده → مرتب‌سازی طبیعی) |
| رمزنگاری | AES-256-GCM با کلید `AndroidKeyStore` (سخت‌افزاری)؛ ساختار: `۱۲ بایت IV + ciphertext` |
| همروندی | `ReentrantLock` در `ReportRepository` (سرویس و UI همزمان می‌نویسند) |
| مرتب‌سازی | apps بر اساس مصرف، sites/alerts/notes/messages/searches بر اساس زمان (الزام بخش ۷) |
| رمز والدین | PBKDF2-HMAC-SHA256 با نمک تصادفی و ۱۲۰٬۰۰۰ تکرار — هرگز رمز خام ذخیره نمی‌شود |
| حجم | JSON تک‌خطی + داده‌های تجمیعی؛ گزارش یک روز معمولاً ۱ تا ۵ کیلوبایت |

## سرویس‌ها و مجوزها

| جزء | مجوز | چرایی |
|-----|------|-------|
| `MonitorService` | `FOREGROUND_SERVICE_SPECIAL_USE` (+property) | اجرای قانونی پایش در پس‌زمینه اندروید ۱۴+ |
| `BrowserAccessibilityService` | `BIND_ACCESSIBILITY_SERVICE` (+`canTakeScreenshot`) (بدون `packageNames` در XML؛ فیلتر در کد) | مرورگرهای شناخته‌شده + پیام‌رسان‌های شناخته‌شده/دسته `APP_MESSAGING`؛ بدون `QUERY_ALL_PACKAGES`. در اندروید ۱۱+ تصویر صفحه را برای اشتراک زنده/عکس صریح والدین فقط در حافظه می‌گیرد (`AccessibilityScreenCapture`) |
| آمار استفاده | `PACKAGE_USAGE_STATS` (appops) | استانداردترین API برای مدت/تعداد باز شدن |
| اعلان | `POST_NOTIFICATIONS` (۳۳+) | هشدارهای عبور از محدودیت |
| راه‌اندازی مجدد | `RECEIVE_BOOT_COMPLETED` | پایش پس از ریبوت دستگاه |
| `ScreenShareService` | `FOREGROUND_SERVICE_MEDIA_PROJECTION` + `MediaProjection`، یا `FOREGROUND_SERVICE_DATA_SYNC` در حالت اسکرین‌شات دسترسی‌پذیری | اشتراک زنده صفحه: در اندروید ۱۱+ با سرویس دسترسی‌پذیری فعال، بدون پنجرهٔ MediaProjection از `AccessibilityService.takeScreenshot` هر ~۱٫۱ ثانیه؛ در غیر این صورت فقط با تأیید صریح پنجرهٔ سیستمی MediaProjection |
| `ScreenShareService` / `ParentViewerActivity` | `INTERNET` | فقط سرور/مشتری HTTP روی شبکه محلی (Wi-Fi مشترک) با Basic Auth حساب والدین (PBKDF2)؛ بدون سرور خارجی. `ParentViewerActivity` با `EXTRA_CHILD_ID` پروفایل ذخیره‌شده در `SettingsStore.childProfiles()` را می‌خواند و اتصال را خودکار آغاز می‌کند؛ پروفایل‌ها (نام، UID، نام کاربری، رمز) با AES-256-GCM در SecurePrefs ذخیره می‌شوند. مسیرهای `/capture/screen` و `/capture/camera?lens=front|back` خروجی JPEG را با `PhotoCrypto` (AES-256-GCM، کلید PBKDF2 از حساب والدین + UID) رمزگذاری و ارسال می‌کنند |
| دوربین / گالری خصوصی | `CAMERA` + `FOREGROUND_SERVICE_CAMERA` (و `WRITE_EXTERNAL_STORAGE`/`READ_EXTERNAL_STORAGE` فقط تا اندروید ۹ برای ذخیرهٔ صریح در گالری گوشی) | `CameraCapture` (Camera2 بدون پیش‌نمایش) فقط با درخواست صریح والدین عکس می‌گیرد؛ `PhotoStore` عکس‌ها را با AES-256-GCM در `filesDir/photos/` ذخیره می‌کند؛ `PhotoGalleryActivity` فقط پشت `ParentalAuth.GateGuard` نمایش می‌دهد و با `PhotoExporter` ذخیرهٔ صریح در `MediaStore` (`Pictures/ParentalControl` در اندروید ۱۰+) و حذف نسخهٔ گالری گوشی را فراهم می‌کند |
| `OpenAppTileService` | `BIND_QUICK_SETTINGS_TILE` | کاشی تنظیمات سریع برای باز کردن سریع برنامه در حالت عادی؛ فقط صفحه قفل والدین را باز می‌کند؛ افزودن آن با `requestAddTileService` (اندروید ۱۳+) یا راهنمای دستی. در «اجرای مخفی کامل» (`launcher_name_index=5`) کامپوننت کاشی غیرفعال می‌شود |
| ضبط صدا | `RECORD_AUDIO` | فقط ضبط دستی و آشکار در `RecorderActivity` |

**طراحی کم‌مصرف باتری:** بدون WakeLock، همگام‌سازی هر ۱۵ دقیقه روی Executor جدا، کوئری‌های تجمیعی (نه رهگیری لحظه‌ای)، پیمایش محدود گره‌های UI.

## نقش گوشی و ارتباط P2P

- `SettingsStore.deviceRole` (`device_role` در SecurePrefs): `parent` یا `child`؛ فقط یک‌بار در اولین اجرا توسط `RoleSelectionActivity` انتخاب می‌شود. برای نقش والدین اگر رمز والدین تعیین نشده باشد، `ParentalAuth.showSetPin` اجرا می‌شود تا تغییر نقش در آینده فقط با رمز ممکن باشد.
- **کد مخفی و نمایش دوبارهٔ آیکون:** `SecretCodeReceiver` با دریافت `*#*#1363#*#*` (priority=1000) `MainActivity` را با `EXTRA_REVEAL_ICON=true` باز می‌کند و `MainActivity` اگر حالت مخفی فعال باشد `launcherNameIndex` را روی `launcherVisibleIndex` (۰..۴) برمی‌گرداند و `LauncherName.apply` را صدا می‌زند (فعال‌شدن alias، کاشی و حذف محدودیت Recents). برای مخفی‌کردن دوباره، والدین باید کلید «اجرای مخفی کامل» را در تنظیمات روشن کنند. چون شماره‌گیر برخی گوشی‌ها (مثل سامسونگ) کد مخفی را به برنامه‌ها نمی‌رساند، `BrowserAccessibilityService` در رویدادهای بسته‌های شماره‌گیر متن رویداد و پنجرهٔ فعال را برای عبارت `*#*#1363#*#*` بررسی می‌کند و در صورت تطابق، حالت مخفی را در PackageManager خاموش (alias و کاشی فعال) و `MainActivity` را با `EXTRA_REVEAL_ICON=true` باز می‌کند. علاوه بر آن با `FLAG_REQUEST_FILTER_KEY_EVENTS` (`canRequestFilterKeyEvents=true`) سه بار سریع `KEYCODE_VOLUME_UP` را تشخیص می‌دهد؛ رویداد کلید همیشه `false` برمی‌گرداند تا عملکرد عادی کلید صدا حفظ شود.
- **تغییر نقش با رمز:** در `SettingsFragment` (دستهٔ امنیت، کنترل `CHANGE_ROLE` / `btnChangeRole`) و در `ParentHomeActivity` (`btnParentChangeRole`)، تغییر نقش فقط پس از `ParentalAuth.authenticateWithPin` (رمز عبور والدین، بدون بیومتریک) و تأیید نهایی انجام می‌شود. تغییر به والدین: `deviceRole=parent`، توقف `MonitorScheduler`/`ScreenShareService`، خروج از حالت مخفی (`LauncherName.apply(ctx,0)`) و رفتن به `ParentHomeActivity`؛ تغییر به فرزند: `deviceRole=child` و رفتن به `OnboardingActivity`/`MainActivity`. `MonitorSync.run` و `BrowserAccessibilityService.onAccessibilityEvent` نیز در نقش والدین زودهنگام بازمی‌گردند.
- `MainActivity` نقش را بررسی می‌کند: بدون نقش → `RoleSelectionActivity`؛ نقش والدین → `ParentHomeActivity` (بدون داشبورد/گزارش محلی و بدون شروع پایش)؛ نقش فرزند → آشناسازی/صفحهٔ اصلی پایش.
- `ParentHomeActivity` فقط مدیریت فرزندان ذخیره‌شده، `ParentViewerActivity`، عکس/اسکرین‌شات از راه دور و `PhotoGalleryActivity` را ارائه می‌دهد و در `onCreate` هم `MonitorScheduler.stop` را صدا می‌زند. `MonitorScheduler.sync` و `MonitorService.onStartCommand` در نقش والدین هر پایشی را متوقف می‌کنند؛ `BootReceiver` نیز از همین مسیر استفاده می‌کند.
- **P2P بدون واسط:** `ShareDiscovery` (UDP Broadcast روی پورت ۸۰۹۰ با `PC_DISCOVER <UID>` / `PC_HERE <UID> <PORT>`) و سپس اتصال مستقیم HTTP بین دو گوشی روی Wi-Fi مشترک (`ScreenShareService` روی گوشی فرزند و `ParentViewerActivity`/`ParentReportsActivity` روی گوشی والدین). صفحه (`/frame.jpg`)، اسکرین‌شات/عکس (`/capture/...` با `PhotoCrypto`)، گزارش‌ها (`/reports/dates` و `/reports/day?date=...` با `PhotoCrypto` روی JSON گزارش) و تنظیمات/کنترل‌های محلی گوشی فرزند همه بدون سرور واسط یا Relay انجام می‌شوند. `P2PClient` کشف و HTTP مستقیم را برای صفحهٔ گزارش‌ها فراهم می‌کند.
- **شنیدن زندهٔ صدا:** `GET /audio/stream` در `ScreenShareService` (Basic Auth، فقط در حین اشتراک زنده و با مجوز `RECORD_AUDIO`) با `AudioRecord` (PCM 16kHz mono) در بسته‌های ۲۰۴۸ بایتی می‌خواند و هر بسته را با `AudioCrypto` (کلید PBKDF2 از حساب والدین + UID، AES-GCM با IV تازه) رمزگذاری و روی همان اتصال HTTP مستقیم ارسال می‌کند. اعلان سرویس در نسخهٔ فرزند کاملاً خنثی است (فقط نام نمایشی برنامه، بدون متن اشتراک زنده/صدا، بی‌صدا، visibility=SECRET و بدون اکشن) و نام کانال‌های اعلان هم خنثی («وضعیت سرویس»/«اعلان‌ها») است. `ParentViewerActivity` با `AudioTrack` پخش می‌کند؛ هیچ فایلی ذخیره نمی‌شود و با قطع اتصال/توقف اشتراک، پخش فوراً قطع می‌شود. نوع سرویس پیش‌زمینه شامل `microphone` است.
- **درخواست فعال‌سازی اشتراک زنده:** `ParentViewerActivity` با `P2PClient.discover` آدرس گوشی فرزند را پیدا می‌کند و `P2PClient.sendShareRequest(uid, username, targetHost)` بستهٔ `PC_REQSHARE <UID> <username>` را به‌صورت مستقیم (Unicast UDP 8091) به همان آی‌پی می‌فرستد؛ اگر کشف ممکن نباشد به Broadcast روی UDP 8091 برمی‌گردد (`P2PClient.sendShareRequest`). `MonitorService` (نقش فرزند) روی همان پورت گوش می‌دهد و در صورت تطبیق UID و نام کاربری والدین، با `AlertManager.notifyShareRequest` یک اعلان خنثی (عنوان نام نمایشی برنامه و متن «برای مشاهده، این اعلان را لمس کنید.») نمایش می‌دهد که با لمس آن `ScreenShareActivity` باز می‌شود؛ با زدن «شروع اشتراک زنده صفحه» در اندروید ۱۱+ و فعال بودن سرویس دسترسی‌پذیری، اشتراک بدون پنجرهٔ MediaProjection شروع می‌شود و در غیر این صورت تأیید صریح همان پنجره لازم است.
- **اشتراک زنده صفحه بدون پنجرهٔ تأیید (اندروید ۱۱+):** `AccessibilityScreenCapture` (در ماژول `:monitor`) با `BrowserAccessibilityService.takeScreenshot(Display.DEFAULT_DISPLAY, ...)` تصویر صفحه را می‌گیرد، `HardwareBuffer` را به Bitmap نرم‌افزاری تبدیل و به JPEG (عرض حداکثر ۴۸۰) تبدیل می‌کند و بلافاصله بافر/بیت‌مپ‌ها را آزاد می‌کند؛ هیچ فایلی ذخیره نمی‌شود. `ScreenShareService.startAccessibility` با اکشن `START_SCREEN_SHARE_ACCESSIBILITY` و نوع FGS `dataSync` (به‌همراه `camera`/`microphone` در صورت داشتن مجوز) سرور محلی HTTP/کشف UDP را بدون MediaProjection اجرا می‌کند و یک حلقهٔ پس‌زمینه با فاصلهٔ ~۱٫۱ ثانیه (محدودیت نرخ ~۱ ثانیه‌ای اندروید: `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT`) `frameRef` را تازه نگه می‌دارد. در نبود سرویس دسترسی‌پذیری یا API کمتر از ۳۰، `ScreenShareActivity` به مسیر قبلی `MediaProjection` برمی‌گردد. `ScreenShareService.handleClient`/`handleCapture` در صورت خالی بودن فریم، تصویر را درجا از همین مسیر می‌گیرند.
- **انتقال خودکار اسکرین‌شات‌ها در گالری:** `PhotoGalleryActivity` هنگام باز شدن، `syncAutoShotsFromChildren()` را اجرا می‌کند تا اسکرین‌شات‌های خودکار در انتظار را از فرزندان در دسترس دریافت و در گالری والدین نمایش دهد.
- **کشف مقاوم‌تر گوشی فرزند:** `P2PClient.discover` ابتدا UDP Broadcast (`ShareDiscovery`) را امتحان می‌کند؛ در صورت عدم پاسخ و وجود نام کاربری/رمز، زیرشبکهٔ `/24` رابط Wi-Fi را روی پورت `8089` اسکن و با `GET /info` (Basic Auth، پاسخ UID) گوشی را تأیید می‌کند. `ParentViewerActivity` و `ParentReportsActivity`/`ChildConfigSync` از همین مسیر استفاده می‌کنند.
- **اسکرین‌شات خودکار:** `ScreenShareService` یک ticker هر ۱۰ ثانیه بررسی می‌کند و در صورت فعال بودن اشتراک زنده (چه با MediaProjection و چه با اسکرین‌شات دسترسی‌پذیری) و `SettingsStore.autoScreenshotIntervalMin > 0`، آخرین فریم (`frameRef`) را با `PhotoStore.save(KIND_AUTO_SCREENSHOT, ...)` رمزگذاری‌شده ذخیره می‌کند. endpointهای `/auto-shots/list|get|ack` (با Basic Auth و `PhotoCrypto`) لیست/دریافت/حذف موقت را برای `AutoShotSync.fetchPending` روی گوشی والد فراهم می‌کنند؛ `ParentViewerActivity` (هر ۱۵ ثانیه) و `ParentReportsActivity` در اتصال P2P آن‌ها را به گالری والد منتقل می‌کنند. در `PhotoGalleryActivity` برای نقش فرزند، `auto_screen`های در انتظار فیلتر می‌شوند.
- **تنظیمات اختصاصی هر فرزند:** `ChildConfig(screenLimitMin, socialLimitMin, blockCategories, monitoringEnabled, socialPackages, blocklist)` در `SettingsStore.childConfig/saveChildConfig/deleteChildConfig` (کلید `child_configs` در SecurePrefs) ذخیره می‌شود. `ChildConfigActivity` (از دکمهٔ «تنظیمات فرزند» در `ParentHomeActivity`) آن را ویرایش و با `ChildConfigSync.push` از طریق `POST /config/apply` (رمزگذاری `PhotoCrypto`) روی گوشی فرزند اعمال می‌کند؛ `ScreenShareService` در `handleConfigApply` آن را با `SettingsStore.applyConfig` اعمال و `MonitorScheduler.sync` را صدا می‌زند. `ChildConfigSync.pushIfConfigured` در اتصال‌های `ParentViewerActivity`/`ParentReportsActivity` نیز تنظیمات ذخیره‌شده را دوباره اعمال می‌کند.
- **نمایش گزارش‌ها فقط در نقش والدین:** `MainActivity` در نقش فرزند فقط `SettingsFragment` را نشان می‌دهد و `bottomNav` (داشبورد/گزارش‌ها/هشدارها) پنهان است. در نقش والدین `ParentReportsActivity` (از `ParentHomeActivity`، پشت `ParentalAuth.GateGuard`) گزارش‌های محلی `ReportRepository` همان گوشی و گزارش‌های دریافتی از گوشی فرزند را با همان قالب کارت گزارش نمایش می‌دهد.

## تصمیم‌های کلیدی

1. **بدون کتابخانه چارت سنگین** → `BarChartView` اختصاصی با Canvas (کم‌حجم و بدون وابستگی).
2. **بدون security-crypto** → رمزنگاری مستقیم با `javax.crypto` + Keystore (کنترل کامل، حذف وابستگی).
3. **بدون QueryAllPackages** → فهرست برنامه‌ها با intent `MAIN/LAUNCHER` (سازگار با سیاست Play).
4. **JSON دستی (org.json)** → بدون افزونه سریال‌ساز، باینری کوچک‌تر.
5. **ارجاع رمزگاری به نام فایل** → نوشتن مستقیم (بدون rename) چون نام فایل بخشی از AAD است.
6. **کنترل‌های تنظیمات به‌صورت داده‌محور** → `SettingsControls.kt` (دسته‌ها، برچسب‌ها و دسترسی‌های لازم هر کنترل) + شناسه‌های `ctrl*` در `fragment_settings.xml`؛ `SettingsFragment` فقط بر اساس `SettingsStore.enabledControls` نمایش می‌دهد و با افزودن کنترل، دسترسی‌های تعریف‌شده در `accesses` را به‌ترتیب درخواست می‌کند.

## نقطه‌های توسعه (پروژه‌های پیشنهادی)

- `UsageCollector` → افزودن دسته «بازی/آموزش» با برچسب‌گذاری بسته‌ها
- `AlertManager` → کانال اعلان جدا برای هر نوع هشدار + اقدام سریع (Actions)
- `ReportRepository` → لایه `DataSource` برای آینده (پشتیبان‌گیری رمزگذاری‌شده اختیاری)
