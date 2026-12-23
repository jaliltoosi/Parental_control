# کانتکس پروژه — پایش خانوادگی (Parental Control)

> این فایل خلاصهٔ کامل و به‌روزِ پروژه برای ادامهٔ کار در جلسات بعدی (بارگذاری در OpenCode یا هر ابزار هوش مصنوعی) است.
> آخرین به‌روزرسانی: ۲۰۲۶-۱۲-۲۳ — پس از اشتراک زندهٔ صفحه بدون پنجرهٔ MediaProjection (اسکرین‌شات از سرویس دسترسی‌پذیری) و تست دو‌دستگاهی Poco (والدین) + تبلت (فرزند).

## ۱) هدف و اصول محصول

- اپلیکیشن اندروید **فارسی و RTL** برای مدیریت و نظارت والدین بر استفادهٔ فرزند از گوشی.
- **فقط نظارتی و بدون مداخله**: برنامه هیچ برنامه یا سایتی را نمی‌بندد، مسدود/فیلتر نمی‌کند، برنامه‌ای را kill نمی‌کند، کلیک/ورودی تزریق نمی‌کند و تنظیمات گوشی را تغییر نمی‌دهد.
  - «سقف‌های مصرف» فقط **سقف هشدار** هستند (`SCREEN_LIMIT` / `APP_LIMIT`).
  - فهرست سایت‌ها فقط **فهرست نامناسب برای هشدار** است (`BLOCKED_SITE`) و هیچ مسدودسازی واقعی انجام نمی‌شود.
  - در متن‌های UI و مستندات این موضوع صریحاً ذکر شده است.
- **محلی و خصوصی**: همهٔ گزارش‌ها روی خود دستگاه و رمزگذاری‌شده (AES-256-GCM با کلید AndroidKeyStore) در `filesDir/reports/r_yyyyMMdd.enc` ذخیره می‌شوند؛ عکس‌ها/اسکرین‌شات‌های والدین در `filesDir/photos/` و پروفایل فرزندان/تنظیمات در SecurePrefs رمزگذاری‌شده‌اند؛ هیچ سروری در کار نیست.
  - تنها ارتباط شبکه‌ای: اتصال مستقیم P2P روی همان Wi-Fi مشترک (UDP discovery + HTTP با Basic Auth حساب والدین) برای نمایش زندهٔ صفحه (در اندروید ۱۱+ با سرویس دسترسی‌پذیری فعال بدون پنجرهٔ MediaProjection؛ در غیر این صورت با تأیید صریح پنجرهٔ MediaProjection)، انتقال رمزگذاری‌شدهٔ عکس/اسکرین‌شات و دریافت گزارش‌های روزانه؛ بدون سرور/Broker/Relay و بدون ارسال به اینترنت.
- **شفافیت**: صفحهٔ آشناسازی، کارت‌های راهنما، مستندات `README.md` و `docs/` باید هر تغییر در دامنهٔ داده‌ها را منعکس کنند.
- **نقش گوشی (فقط بار اول)**: `SettingsStore.deviceRole` (`device_role`، مقادیر `ROLE_PARENT`/`ROLE_CHILD`)؛ `RoleSelectionActivity` در اولین اجرا می‌پرسد. نقش والدین → در صورت نبود PIN، `ParentalAuth.showSetPin` برای تعیین رمز والدین اجرا می‌شود، سپس `ParentHomeActivity` (هیچ پایش/دسترسی‌پذیری/جمع‌آوری روی گوشی والدین؛ فقط فرزندان ذخیره‌شده، نمایش زنده، عکس از راه دور و گالری)؛ نقش فرزند → آشناسازی/پایش. `MonitorScheduler.sync`/`MonitorService.onStartCommand`/`MonitorSync.run`/`BrowserAccessibilityService.onAccessibilityEvent` در نقش والدین متوقف/بی‌اثر می‌شوند و `OnboardingActivity` هم در نقش والدین به `ParentHomeActivity` هدایت می‌کند.
- **اسکرین‌شات خودکار در حین اشتراک زنده**: `SettingsStore.autoScreenshotIntervalMin` (کلید `auto_screenshot_interval_min`، ۰=خاموش، گزینه‌های ۱/۵/۱۵/۳۰/۶۰ دقیقه) با کنترل `AUTO_SCREENSHOT` (`ctrlAutoScreenshot`/`btnAutoShotInterval`/`txtAutoShotInterval`) در دستهٔ نمایش زنده. `ScreenShareService` ticker ۱۰ ثانیه‌ای + `PhotoMeta.KIND_AUTO_SCREENSHOT`؛ endpointهای `/auto-shots/list|get|ack` و `AutoShotSync.fetchPending` (از `ParentViewerActivity` هر ۱۵ ثانیه و `ParentReportsActivity`)؛ `PhotoGalleryActivity` در نقش فرزند `auto_screen`های در انتظار را فیلتر می‌کند.
- **تنظیمات اختصاصی هر فرزند + دکمه‌های فرزند**: `ChildConfig.kt` و `SettingsStore.currentConfig/applyConfig/childConfig/saveChildConfig/deleteChildConfig/hasChildConfig` (کلید `child_configs`)؛ `ChildConfigCodec`/`ChildConfigSync`/`P2PClient.postBytes`؛ endpointهای `GET /config/get` و `POST /config/apply` در `ScreenShareService` (رمزگذاری `PhotoCrypto`، اعمال با `applyConfig` + `MonitorScheduler.sync`). `ChildConfigActivity` (`activity_child_config.xml`) برای ویرایش سقف‌ها، دسته‌بندی خودکار، فعال بودن پایش، شبکه‌های اجتماعی (CheckBox از `KnownPackages.socialCatalog`) و سایت‌های نامناسب (هر خط یک دامنه با `DomainUtil.normalizeHost`). `ParentHomeActivity` از `item_child_profile_parent.xml` با دکمه‌های `btnChildViewScreen`، `btnChildReport` (باز کردن `ParentReportsActivity` با `EXTRA_CHILD_ID` و دریافت خودکار)، `btnChildSettings`، `btnChildEdit`، `btnChildDelete` استفاده می‌کند. `ParentReportsActivity`/`ParentViewerActivity` در اتصال P2P `ChildConfigSync.pushIfConfigured` را هم صدا می‌زنند.
- **دکمهٔ بازگشت در همهٔ صفحه‌ها**: `btnRoleBack` (RoleSelection)، `btnOnboardingBack` (Onboarding)، `btnParentHomeBack` (ParentHome)، `btnSettingsBack` (SettingsFragment)، `btnGuideBack` (Guide) و `btnConfigBack` (ChildConfig) علاوه بر دکمه‌های موجود در ScreenShare/ParentViewer/ParentReports/PhotoGallery/Recorder/ReportDetail.
- **شنیدن زندهٔ صدا (فقط حین اشتراک زنده، بدون ذخیره)**: `AudioCrypto` (`core/.../util/AudioCrypto.kt`: PBKDF2 key از `username:password`+UID، AES-GCM هر بستهٔ ۲۰۴۸ بایتی PCM با IV تازه، `AudioCryptoTest` دو تست). `ScreenShareService` مسیر `GET /audio/stream` (Basic Auth، بررسی مجوز `RECORD_AUDIO`، `AudioRecord` با ۱۶kHz mono، ارسال بسته‌های رمزگذاری‌شده، به‌روزرسانی اعلان با `screen_share_notif_active_audio`، آزادسازی در finally) و نوع FGS `mediaProjection|camera|microphone` (مجوز `FOREGROUND_SERVICE_MICROPHONE`). `ParentViewerActivity` دکمهٔ `btnLiveAudio` (`viewer_listen_audio`/`viewer_stop_audio`) + `streamAudio`/`stopLiveAudio` با `AudioTrack`؛ در `onStop` متوقف می‌شود. `ScreenShareActivity` هنگام شروع اشتراک، مجوز دوربین و میکروفون را زنجیره‌ای می‌گیرد (`awaitingCameraForShare`/`awaitingMicForShare`) و متن `audio_notice_child` را نشان می‌دهد.
- **درخواست والدین برای فعال‌سازی اشتراک زنده**: `ShareRequest` در core (`UDP_PORT=8091`, `PC_REQSHARE <UID> <username>`)؛ `ParentViewerActivity.btnRequestShare` نخست با `P2PClient.discover` آدرس گوشی فرزند را می‌یابد و با `P2PClient.sendShareRequest(uid, user, host)` به‌صورت Unicast UDP 8091 ارسال می‌کند؛ در صورت عدم کشف به Broadcast برمی‌گردد. `MonitorService.startShareRequestListener()` روی پورت 8091 گوش می‌دهد، UID و `parentUsername` را تطبیق می‌دهد و `AlertManager.notifyShareRequest` اعلان کانال `share_request` با PendingIntent به `ScreenShareActivity` نمایش می‌دهد. `ParentViewerActivity` پس از ارسال درخواست، جست‌وجوی اتصال را شروع می‌کند.
- **اشتراک زندهٔ صفحه بدون پنجرهٔ مجوز (اندروید ۱۱+)**: `AccessibilityScreenCapture` در `:monitor` از `BrowserAccessibilityService.takeScreenshot(Display.DEFAULT_DISPLAY, ...)` (نیازمند `android:canTakeScreenshot="true"` در `browser_accessibility_config.xml` و اتصال سرویس در `onServiceConnected`/قطع در `onDestroy`) تصویر را می‌گیرد، `HardwareBuffer` را به Bitmap نرم‌افزاری تبدیل و به JPEG (عرض حداکثر ۴۸۰) تبدیل و بلافاصله آزاد می‌کند؛ هیچ فایلی ذخیره نمی‌شود. `AccessibilityScreenCapture.lastErrorCode`/`isAvailable()` و پشتیبانی از fallback درجا در `ScreenShareService` (`handleClient` برای `/frame.jpg` و `handleCapture` برای `/capture/screen`) اضافه شد. `ScreenShareService.startAccessibility(context)` با اکشن `START_SCREEN_SHARE_ACCESSIBILITY`، نوع FGS `dataSync` (+`camera`/`microphone` در صورت داشتن مجوز) و حلقهٔ `pc-a11y-screen` با فاصلهٔ پایهٔ ۱۵۰۰ms (با افزایش خودکار تا ۳۵۰۰ms هنگام خطای `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT` = کد ۳؛ حداقل فاصلهٔ اندروید ~۱ ثانیه) `frameRef` را تازه نگه می‌دارد. `ScreenShareActivity.toggle` در صورت `AccessibilityScreenCapture.isAvailable()` مستقیم `startAccessibility` را صدا می‌زند و در غیر این صورت به `MediaProjection` برمی‌گردد. مجوز `FOREGROUND_SERVICE_DATA_SYNC` و نوع `dataSync` در `AndroidManifest.xml` افزوده شد. متن‌های `screen_share_starting_accessibility`/`screen_share_accessibility_required` اضافه و توضیحات آشناسازی/راهنما/مستندات به‌روزرسانی شدند.
- **انتقال خودکار اسکرین‌شات‌ها**: `PhotoGalleryActivity.syncAutoShotsFromChildren()` در `onCreate`/`onResume` (با throttle ۱۲ ثانیه) برای همهٔ فرزندان ذخیره‌شده `P2PClient.discover` + `AutoShotSync.fetchPending` را اجرا و در صورت دریافت، گالری را تازه‌سازی می‌کند؛ `ScreenShareActivity` هم وضعیت `auto_shot_status_on/off` را در `txtAutoShotStatus` نشان می‌دهد. در `ScreenShareService.startHttpServer` مقدار `lastAutoShotAt=0` است تا اولین اسکرین‌شات خودکار در اولین تیک (~۱۰ ثانیه پس از شروع اشتراک) گرفته شود و سپس طبق فاصلهٔ تنظیم‌شده تکرار شود؛ لاگ `auto screenshot saved interval=...` ثبت می‌شود. متن اعلان درخواست اشتراک و متن‌های صفحهٔ اشتراک زنده بدون عبارت «والدین» به‌روزرسانی شدند.
- **اعلان‌های خنثی در نسخهٔ فرزند (۲۰۲۶-۱۲-۲۳)**: در نقش فرزند اعلان دائمی `MonitorService` و اعلان `ScreenShareService` فقط عنوان نام نمایشی برنامه را دارند (بدون متن «سرویس پایش فعال است»، «اشتراک زنده صفحه فعال است»، «پخش زندهٔ صدا» یا UID)، بی‌صدا/کم‌اهمیت با `VISIBILITY_SECRET` و بدون اکشن توقف هستند. نام کانال‌های `monitor`، `monitor_hidden` و `screen_share` «وضعیت سرویس» و `alerts`/`share_request` «اعلان‌ها» است. اعلان‌های هشدار (`AlertManager.notify`) در نقش فرزند اصلاً ارسال نمی‌شوند (فقط در گزارش ثبت می‌شوند) و اعلان درخواست والدین متن خنثی «اعلان جدید / برای مشاهده، این اعلان را لمس کنید.» با همان PendingIntent دارد. تغییرات در `ScreenShareService.ensureChannel/buildNotification`، `MonitorService.buildNotification/statusText` و `AlertManager.ensureChannels/notify/notifyShareRequest`.
- **گزارش عملکرد از داخل صفحهٔ نمایش زنده**: `ParentViewerActivity.btnViewerReport` (`viewer_report`) با `openChildReport()` صفحهٔ `ParentReportsActivity` را با `EXTRA_HOST/EXTRA_PORT/EXTRA_UID/EXTRA_USER/EXTRA_PASS/EXTRA_CHILD_NAME` (و در صورت وجود `EXTRA_CHILD_ID`) باز می‌کند؛ `ParentReportsActivity` در صورت داشتن `EXTRA_HOST/PORT` بدون کشف دوباره از همان endpoint استفاده می‌کند و گزارش‌های همان فرزند را خودکار دریافت می‌کند. در `ScreenShareActivity` رد شدن مجوز دوربین/میکروفون دیگر مانع شروع اشتراک زنده و سرویس P2P نمی‌شود (فقط قابلیت عکس/صدای زنده غیرفعال می‌ماند). نکتهٔ عیب‌یابی: اگر پورت 8089 روی شبکه باز نباشد، یعنی «اشتراک زنده صفحه» روی گوشی فرزند فعال نیست و باید پس از هر نصب/به‌روزرسانی دوباره شروع شود.
- **کشف گوشی فرزند با fallback**: `P2PClient.discover(uid, user, pass, attempts)` ابتدا UDP (`discoverUdp`) و در صورت عدم پاسخ، `scanSubnet` روی `/24` رابط Wi-Fi پورت `8089` با ۴۸ نخ و تأیید UID از `GET /info` (Basic Auth، در `ScreenShareService`)؛ `ParentViewerActivity` از همین تابع استفاده می‌کند (حداکثر ۶ تلاش). `ChildConfigSync` و `ParentReportsActivity` هم credentials را به discover می‌دهند.
- **نمایش گزارش‌ها فقط در نقش والدین**: در `MainActivity` برای نقش فرزند `bottomNav` پنهان و فقط `SettingsFragment` بارگذاری می‌شود (داشبورد/گزارش‌ها/هشدارها در نقش فرزند حذف). در `ParentHomeActivity` دکمهٔ `btnParentHomeReports` به `ParentReportsActivity` (پشت `ParentalAuth.GateGuard`) می‌رود: بخش اول گزارش‌های محلی `ReportRepository` همان گوشی (`containerLocalReports`) و بخش دوم منابع فرزند (`containerChildSources` با `item_child_report_source.xml`) و دریافت P2P (`P2PClient.discover` + `getBytes`؛ `/reports/dates` و `/reports/day?date=...` در `ScreenShareService` با احراز هویت والدین و رمزنگاری `PhotoCrypto`) و نمایش کارت‌ها با `item_parent_report.xml` در `containerChildReports`. گزارش دریافتی روی گوشی والدین ذخیره نمی‌شود.
- **تغییر نقش با رمز**: `ParentalAuth.authenticateWithPin` (فقط رمز، بدون بیومتریک) برای تغییر نقش استفاده می‌شود؛ در تنظیمات گوشی فرزند کنترل `CHANGE_ROLE` (`ctrlChangeRole`/`btnChangeRole`، دستهٔ امنیت) و در `ParentHomeActivity` دکمهٔ `btnParentChangeRole`. پس از ورود رمز، دیالوگ تأیید (`role_change_confirm_parent/child`) نمایش داده می‌شود. تغییر به والدین: `deviceRole=ROLE_PARENT`، `launcherNameIndex=0` + `LauncherName.apply(0)`، `MonitorScheduler.stop`، `ScreenShareService.stop` و رفتن به `ParentHomeActivity` با پاک‌کردن تسک؛ تغییر به فرزند: `deviceRole=ROLE_CHILD` و رفتن به `OnboardingActivity` (اگر `onboardingDone=false`) یا `MainActivity`.
- **ارتباط P2P بدون واسط**: کشف UDP Broadcast (`ShareDiscovery`، پورت ۸۰۹۰) + HTTP مستقیم روی Wi-Fi مشترک بین `ScreenShareService` (فرزند) و `ParentViewerActivity` (والدین)؛ بدون سرور/Broker/Relay. تنظیمات و کنترل‌های گوشی فرزند محلی و روی خود دستگاه اجرا می‌شوند.
- **نام نمایشی دلخواه** والد باید در همه‌جای برنامه (عنوان، قفل/ورود، اعلان‌ها، تنظیمات، Recents و…)، به‌جای نام اصلی، نمایش داده شود.
- **اجرای مخفی کامل** (`launcher_name_index=5`، `SettingsStore.isHiddenMode`): با activity-aliasها آیکون از لانچر/فهرست برنامه‌ها پنهان می‌شود، `OpenAppTileService` غیرفعال می‌شود، کارت برنامه از «برنامه‌های اخیر» حذف می‌شود (`AppTask.setExcludeFromRecents`)، `MonitorService` (سرویس پیش‌زمینه) متوقف و اعلان دائمی آن حذف می‌شود و به‌جای آن همگام‌سازی ۱۵ دقیقه‌ای با `MonitorJobService`/`JobScheduler` و بدون هیچ اعلانی انجام می‌شود (`MonitorScheduler.sync`). اعلان هشدارها (`alerts`) هم ارسال نمی‌شود (هشدارها فقط در گزارش‌ها ثبت می‌شوند). کانال `monitor_hidden` فقط لایهٔ دفاعی است اگر سرویس به هر دلیلی در حالت مخفی شروع شود. بازگشایی فقط از این راه‌هاست:
  1. کد مخفی شماره‌گیر: ارقام `1363` — قالب استاندارد اندروید: `*#*#1363#*#*` — علاوه بر باز کردن برنامه، حالت مخفی را خاموش و آیکون را (با `launcherVisibleIndex`) نمایان می‌کند؛ برای مخفی‌کردن دوباره باید از تنظیمات «اجرای مخفی کامل» دوباره روشن شود (`SecretCodeReceiver`)
  2. تنظیمات اندروید ← برنامه‌ها ← controller
  - **تشخیص کد در شماره‌گیرهایی که Broadcast استاندارد را نمی‌فرستند (مثل سامسونگ):** `BrowserAccessibilityService.onAccessibilityEvent` برای بسته‌های شماره‌گیر (`com.samsung.android.dialer`، `com.google.android.dialer`، `com.android.dialer`، …) متن رویداد و در صورت نیاز پنجرهٔ فعال (`rootInActiveWindow`) را برای عبارت `*#*#1363#*#*` (با نرمال‌سازی ارقام فارسی) بررسی می‌کند و با یافتن آن `openAppRevealingIcon()` را صدا می‌زند (تنظیم `launcher_name_index` روی `launcherVisibleIndex`، فعال‌کردن alias انتخابی و `OpenAppTileService` در PackageManager، و باز کردن `MainActivity` با `reveal_icon=true`). روی گوشی سامسونگ تست شد و آیکون برگشت و برنامه باز شد.
  - **میان‌بر جایگزین:** سه بار سریع `KEYCODE_VOLUME_UP` در ۱۲۰۰ms (از طریق `BrowserAccessibilityService.onKeyEvent` با `FLAG_REQUEST_FILTER_KEY_EVENTS` و `canRequestFilterKeyEvents=true` در XML) نیز همین کار را انجام می‌دهد؛ کلید صدا همچنان عادی کار می‌کند (`onKeyEvent` مقدار false برمی‌گرداند). `SecretCodeReceiver` هم با priority=1000 همین extra را می‌فرستد.
  - همهٔ راه‌ها فقط صفحهٔ قفل والدین را باز می‌کنند (رمز/بیومتریک). نشانگرهای سیستمی (برنامه‌ها، سرویس دسترسی‌پذیری، برنامه‌های فعال) از کنترل برنامه خارج‌اند. در حالت عادی، اعلان دائمی با دکمهٔ «باز کردن برنامه» و کاشی «باز کردن برنامه» فعال است.
- **قفل والدین**: رمز پیش‌فرض `123` (`SettingsStore.DEFAULT_PIN`) است؛ `SettingsStore.ensureDefaultPin()` در `App.onCreate` آن را برای نصب تازه و یک‌بار پس از به‌روزرسانی نسخه‌های قبلی اعمال می‌کند و `pinResetRequired=true` می‌گذارد. در اولین ورود (`ParentalAuth.authenticate`) بیومتریک غیرفعال است و پس از تأیید `123` دیالوگ `showSetPin` با پیام `pin_reset_required_message` اجباری می‌شود؛ `setPin` این پرچم را پاک می‌کند. هنگام باز شدن برنامه و برای عملیات حساس/تنظیمات/حذف گزارش‌ها رمز والدین لازم است؛ خروج از برنامه با کلید بازگشت بدون رمز انجام می‌شود و در باز شدن دوباره، ورود والدین (رمز یا بیومتریک) دوباره الزامی است. قفل موقت تصاعدی پس از ۵ تلاش ناموفق.
- **ذخیرهٔ متن پیام‌ها و جست‌وجوها**: با فعال بودن سرویس دسترسی‌پذیری، متن پیام‌های چت نمایش‌داده‌شده در پیام‌رسان‌ها (ایرانی/جهانی + دستهٔ سیستمی `APP_MESSAGING` و پیام‌رسان پیش‌فرض پیامک) و متن کادر جست‌وجوی آن‌ها + عبارت جست‌وجوی استاندارد مرورگرها ذخیره می‌شود.
- رمزهای عبور، تصاویر، فایل‌ها، آدرس کامل صفحات، پارامترهای حساس (توکن/رمز) هرگز به‌صورت خودکار یا مخفیانه ذخیره نمی‌شوند؛ استثناها فقط داده‌هایی هستند که خودِ والد صریحاً وارد/گرفته است: پروفایل فرزندان (نام، UID، نام کاربری و رمز حساب والدین همان گوشی) در SecurePrefs رمزگذاری‌شده، و عکس/اسکرین‌شات‌های صریح والدین در گالری خصوصی رمزگذاری‌شدهٔ گوشی والد (`filesDir/photos/`).

## ۲) وضعیت فعلی (در زمان نوشتن این فایل)

- مسیر پروژه: `H:\Projects\parental control` (ویندوز، PowerShell).
- مخزن Git محلی روی شاخهٔ `main`؛ push انجام نشده مگر درخواست شود.
- آخرین کامیت‌ها (جدیدترین در بالا):
  - `0608630` — نمایش گزارش‌ها فقط در نقش والدین با دریافت مستقیم P2P از گوشی فرزند
  - `32fd58d` — الزام رمز والدین برای تغییر نقش گوشی بین والدین و فرزند
  - `3a2c01a` — انتخاب نقش گوشی والدین یا فرزند در اولین اجرا و تأکید بر اتصال مستقیم P2P
  - `9ca3cb9` — افزودن عکس و اسکرین‌شات از گوشی فرزند با انتقال و ذخیرهٔ رمزگذاری‌شده در گالری والدین
  - `ce91982` — دسته‌بندی تنظیمات و مدیریت کنترل‌ها با درخواست خودکار دسترسی‌ها
  - `a896acc` — نمایش و کپی UID در تنظیمات و ذخیرهٔ اطلاعات چند فرزند برای مشاهدهٔ زندهٔ صفحه
  - `921ceda` — تکمیل حالت مخفی کامل (حذف اعلان دائمی، کارت برنامه‌های اخیر و کاشی تنظیمات سریع)
  - `6511474` — تغییر نام پیش‌فرض برنامه به `controller`
- آخرین بیلد: `testDebugUnitTest assembleDebug` موفق؛ ۲۴ تست واحد در `:core` پاس (تست‌های `:app` و `:monitor` `NO-SOURCE` هستند).
- APK ساخته‌شده: `app\build\outputs\apk\debug\app-debug.apk` (نسخهٔ `1.0.0`، versionCode 1، debug).
- دستگاه متصل تست: Redmi مدل `21061110AG` (کد `chopin`)، Android 13، سریال `diuwovq8uo89dayp`.
  - نصب از ADB کار می‌کند (`adb install -r` → Success).
  - آخرین APK روی گوشی نصب شده و در حال حاضر نقش گوشی روی **والدین** انتخاب شده است (صفحهٔ `ParentHomeActivity`).
  - «اشکال‌زدایی USB (تنظیمات امنیتی)» روی گوشی روشن نیست؛ در نتیجه `adb shell input tap/keyevent` و `settings put secure` و `pm grant` از پوستهٔ ADB با SecurityException رد می‌شوند. برای تست‌های خودکار لمسی باید کاربر آن را هم روشن کند.

## ۳) ساختار ماژول‌ها

```
parental-control/
├── app/        رابط کاربری (Activity/Fragment، داشبورد، گزارش‌ها، هشدارها، تنظیمات، ضبط صدا، نمایش زنده صفحه)
├── core/       مدل‌ها، رمزنگاری، مخزن گزارش، تاریخ جلالی، خروجی CSV، فیلتر متن چت/جست‌وجو (بدون UI)
├── monitor/    سرویس پایش پس‌زمینه، سرویس دسترسی‌پذیری، موتور هشدار، UsageCollector
├── docs/       ARCHITECTURE.md، PRIVACY_POLICY.md، LEGAL_GUIDE.md، ROADMAP.md، VSCODE.md
├── README.md           معرفی و راهنمای کاربری
└── PROJECT_CONTEXT.md  همین فایل
```

- `app` به `monitor` و `core` وابسته است؛ `monitor` به `core`؛ `core` مستقل از UI.
- Kotlin، AGP 8.5.2، Gradle 8.9، compileSdk 34، targetSdk 34، minSdk 26، JDK 17.
- repositories دارای mirror علی‌بابا (Aliyun) + google/mavenCentral در `settings.gradle.kts`.

## ۴) فایل‌های کلیدی

### core
- `core/src/main/java/ir/parentalcontrol/core/model/Models.kt`
  - `DailyReport(date, updatedAt, screenTimeMs, apps, sites, alerts, notes, messages, searches, anonSessions)`
  - `AppUsage`, `SiteVisit(host, visits, firstAt, lastAt, blocked, times, links, queries)`
  - `AlertEntry(type, message, key)` و `AlertType` (`SCREEN_LIMIT`, `APP_LIMIT`, `BLOCKED_SITE`, `ANON_MODE`, `SERVICE_OFF`, `SUSPICIOUS`)
  - `NoteEntry`, `ChatMessageEntry(at, pkg, appLabel, text)`, `SearchEntry(at, pkg, appLabel, query)`
  - ثابت‌ها: `MAX_TIMELINE_POINTS=40`، `MAX_CHAT_MESSAGES_PER_DAY=2000`، `MAX_SEARCHES_PER_DAY=500`، `MAX_CHAT_TEXT_LEN=2000`.
- `core/.../store/Crypto.kt`: `AesCipher` (AES-256-GCM با AndroidKeyStore) و `SecurePrefs` (رشته‌ها/مجموعه‌رشته‌ها رمزگذاری‌شده؛ boolean/int/long ساده).
- `core/.../store/SettingsStore.kt`: کلیدهای تنظیمات:
  - `onboarding_done`، `monitoring_enabled`، `screen_limit_min` (پیش‌فرض 240)، `social_limit_min` (120)، `biometric_enabled`، `app_display_name`، `launcher_name_index` (۰..۴ و ۵=مخفی)، `launcher_visible_index`، `block_categories`، `social_packages`، `blocklist`، حساب والدین (نام کاربری + هش PBKDF2 ۱۲۰٬۰۰۰ تکراری)، `pin_hash`/`pin_salt` (PBKDF2)، شمارندهٔ قفل موقت، `share_uid` و اطلاعات بیننده.
- `core/.../store/ReportCodec.kt`: JSON فشرده؛ فیلدهای جدید `msgs` و `srch` با سازگاری عقب‌رو (فایل‌های قدیمی بدون این فیلدها خوانده می‌شوند؛ نسخه `v=1`).
- `core/.../store/ReportRepository.kt`: `attach`، `get`، `put`، `mutate`، `listDates`، `loadRange`، `delete`، `deleteAll`، `totalSizeBytes`، `recordSiteVisit`، `recordChatMessages`، `recordSearches`، `sort`.
  - حذف تکراری پیام: همان `pkg` + متن نرمال‌شده در بازهٔ ۱۰ دقیقه؛ سقف ۲۰۰۰ پیام در روز.
  - حذف تکراری جست‌وجو: همان `pkg` + متن نرمال‌شده در بازهٔ ۳۰ دقیقه؛ سقف ۵۰۰ در روز.
- `core/.../util/ChatTextFilter.kt`: نرمال‌سازی فارسی/عربی (`ي/ی`, `ك/ک`, `ة/ه`, فاصله‌ها)، `clean` (فشرده‌سازی فاصله + برش ۲۰۰۰)، `isNoise` (فیلتر برچسب‌های UI، ساعت، تاریخ، شمارنده، فقط نشانه‌گذاری؛ لیست `NOISE_EXACT` فارسی/انگلیسی)، `isMessageText`، `isSearchQuery` (۲ تا ۱۶۰ نویسه، رد URL/`www.`)، `isSearchField` (شناسه/توضیح/راهنما شامل search/جست/جستجو/فیلتر/find/explore…).
- `core/.../util/DomainUtil.kt`: `normalizeHost` (رد `chrome://`, `about:`, `localhost`, ایمیل/رمز `user:pass@`, `user@`)، `matchesList`، `isBlocked` (بر اساس دسته و فهرست دستی؛ فقط برچسب‌گذاری برای هشدار)، `extractSearchQuery` (فقط پارامترهای استاندارد q/query/search/text/p و مسیر search یا موتورهای شناخته‌شده).
- `core/.../KnownPackages.kt`: `browsers`، `socialCatalog` (برچسب فارسی)، `defaultSocial`، `messengers` (ایتا، بله، شاد `com.shad.child`/`ir.medu.shad`، سروش، روبیکا `com.rbika.app`/`app.rbmain.a`، گپ `im.gap.android`/`com.gap.ir`/`com.gapafzar.messenger`، نسیم `ir.nasim`/`com.gapafzar.nasimrezvan`، تلگرام/واتساپ/سیگنال/لاین/…، پیامک پیش‌فرض).
- `core/.../export/Exporter.kt`: خروجی CSV با BOM (شامل نوع‌های «متن چت» و «جست‌وجو»)، `shortSummary`.
- `core/.../time/` (`TimeUtil`, `JalaliDate`, `PersianDigits`).
- تست‌های core: `JalaliTest` (۵)، `ReportCodecTest` (۶)، `ShareUidTest` (۴)، `ChatTextFilterTest` (۴)، `PhotoCryptoTest` (۳)، `AudioCryptoTest` (۲) → در مجموع ۲۴ تست.

### monitor
- `monitor/.../MonitorService.kt`: Foreground Service با `START_STICKY`، همگام‌سازی اولیه و هر ۱۵ دقیقه (بدون WakeLock) در حالت عادی؛ اعلان پایدار کانال `monitor` با عنوان نام نمایشی، محتوای «سرویس پایش فعال است» و اکشن «باز کردن برنامه» (`AlertManager.openAppIntent`). در حالت مخفی کامل یا خاموش بودن پایش در `onStartCommand` خود را متوقف می‌کند.
- `monitor/.../MonitorSync.kt`: منطق مشترک همگام‌سازی (`UsageCollector` + `AlertManager.compute` + `AlertManager.notify`) برای سرویس و جاب.
- `monitor/.../MonitorScheduler.kt`: انتخاب روش اجرا: خاموش → توقف هر دو؛ عادی → `MonitorService`؛ مخفی کامل → توقف سرویس + `JobScheduler` دوره‌ای ۱۵ دقیقه‌ای (`JOB_ID=0x50434D4F`، `setPersisted(true)`). همهٔ نقاط شروع/توقف (Onboarding، MainActivity، SettingsFragment، BootReceiver) از این استفاده می‌کنند.
- `monitor/.../MonitorJobService.kt`: `JobService` با مجوز `BIND_JOB_SERVICE` برای اجرای `MonitorSync.run` در حالت مخفی کامل، بدون اعلان؛ `onStartJob` روی Executor و `onStopJob` → true.
- `App.kt` / `LauncherName.kt`: `LauncherName.apply` علاوه بر aliasها، `OpenAppTileService` را فعال/غیرفعال و `AppTask.setExcludeFromRecents` را برای همهٔ تسک‌ها اعمال می‌کند؛ `MainActivity.onResume` هم `syncRecents` را صدا می‌زند.
- `monitor/.../UsageCollector.kt`: UsageStatsManager برای `INTERVAL_DAILY` + رویدادهای `MOVE_TO_FOREGROUND` (بدون داده خصوصی).
- `monitor/.../AlertManager.kt`: ساخت/ثبت هشدار، کانال‌های اعلان (`alerts`، `monitor`، `monitor_hidden`)، `displayName`، `openAppIntent`، پیام‌های هشدار (سقف هشدار زمان صفحه/برنامه، سایت نامناسب، حالت ناشناس، سرویس غیرفعال). متن پیام‌ها با ادبیات «فقط هشدار» به‌روز شده است. در حالت مخفی کامل `notify` اعلان سیستمی ارسال نمی‌کند (ثبت در گزارش همچنان انجام می‌شود).
- `monitor/src/main/AndroidManifest.xml`: افزون بر `MonitorService` و `BrowserAccessibilityService` و `BootReceiver`، سرویس `MonitorJobService` با `android:permission="android.permission.BIND_JOB_SERVICE"` ثبت شده است.
- `monitor/.../BrowserAccessibilityService.kt`:
  - فقط رویدادهای مرورگرها و پیام‌رسان‌ها را پردازش می‌کند؛ `packageNames = null` در `onServiceConnected` تا کش پیکربندی قدیمی از بین برود؛ `flags` شامل `FLAG_REPORT_VIEW_IDS | FLAG_INCLUDE_NOT_IMPORTANT_VIEWS | FLAG_RETRIEVE_INTERACTIVE_WINDOWS`، `eventTypes` شامل `WINDOW_STATE_CHANGED | WINDOW_CONTENT_CHANGED | VIEW_TEXT_CHANGED`، `notificationTimeout = 250`.
  - **مرورگر:** پیمایش BFS در `scanBrowserNow` (throttle 300ms، حداکثر ۳۰۰ گره در هر پنجره، عمق ۱۴)؛ نوار نشانی بر اساس `viewIdResourceName` شامل url/omnibox/address/location اولویت دارد؛ `extractUrl` روی `node.text` و `node.contentDescription` جداگانه؛ در صورت نبود، پنجره‌های دیگر همان بسته و در نهایت متن رویدادها بررسی می‌شوند؛ صفحه‌های ناشناس و ثبت `SiteVisit` به‌علاوهٔ `recordSearches` برای query مرورگر (لاگ فقط `browser search saved pkg`). BFS قبلاً با DFS/۸۰ گره مشکل داشت و رفع شد.
  - **پیام‌رسان‌ها:** `processMessengerScan` با throttle ۱۸۰ms (و زمان‌بندی رویداد آخر)؛ `scanMessenger` حداکثر ۳۵۰ گره/عمق ۲۵:
    - کادرهای `EditText`: فقط اگر `isVisibleToUser` و bounds معتبر باشد؛ اگر `isSearchField` → ثبت جست‌وجو؛ در غیر این صورت اگر `centerY > 0.55*height` و `!isPassword` → `hasMessageInput = true` (کادر ورودی گفت‌وگو).
    - متن‌های غیرقابل‌ویرایش قابل‌مشاهده با `centerY` در بازهٔ `0.11..0.90` ارتفاع صفحه = کاندیدهای پیام؛ با `ChatTextFilter.isMessageText` فیلتر می‌شوند.
    - پیام‌ها فقط وقتی `hasMessageInput` باشد ذخیره می‌شوند (در بازهٔ ۱۵ دقیقه تکرار نمی‌شوند).
    - جست‌وجو: `scheduleSearchCommit` با تأخیر ۶۰۰ms؛ با پاک شدن کادر یا نبودن کادر جست‌وجو، `flushPendingSearch` فوراً عبارت را ذخیره می‌کند (قبلاً لغو می‌شد و مشکل ذخیره‌نشدن داشت).
    - `isMessengerPackage`: `KnownPackages.isMessenger(pkg)` یا عضویت در `categoryMessengerPackages()` (کوئری `Intent(ACTION_MAIN).addCategory(CATEGORY_APP_MESSAGING)` + پیام‌رسان پیش‌فرض پیامک).
    - لاگ‌های `Chat saved`/`search saved` فقط شمارش/طول دارند و محتوای پیام/جست‌وجو را لاگ نمی‌کنند.
- `monitor/src/main/res/xml/browser_accessibility_config.xml`: بدون `packageNames` (فیلتر در کد)، `accessibilityEventTypes` شامل سه نوع رویداد، `accessibilityFlags` شامل `flagReportViewIds|flagIncludeNotImportantViews|flagRetrieveInteractiveWindows`.
- `monitor/src/main/AndroidManifest.xml`: permissionهای FGS/اعلان/Usage/PACKAGE_USAGE_STATS؛ `<queries>` برای `CATEGORY_APP_MESSAGING`؛ سرویس‌های `BrowserAccessibilityService`، `MonitorService`، `MonitorJobService` (`BIND_JOB_SERVICE`) و `BootReceiver`.

### app
- `app/src/main/AndroidManifest.xml`:
  - permissionها: `PACKAGE_USAGE_STATS`، `POST_NOTIFICATIONS`، `FOREGROUND_SERVICE`، `FOREGROUND_SERVICE_SPECIAL_USE`، `RECEIVE_BOOT_COMPLETED`، `USE_BIOMETRIC`، `VIBRATE`، `RECORD_AUDIO`، `CAMERA`، `FOREGROUND_SERVICE_CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `FOREGROUND_SERVICE_MEDIA_PROJECTION`.
  - Activityهای غیرexport جدید: `RoleSelectionActivity`، `ParentHomeActivity`.
  - `MainActivity` بدون intent-filter لانچر؛ aliasها: `AliasDefault`، `AliasWeather`، `AliasCalc`، `AliasNotes`، `AliasCalendar`؛ حالت مخفی = همه غیرفعال.
  - `OpenAppTileService` (TileService با `BIND_QUICK_SETTINGS_TILE`) برای کاشی تنظیمات سریع.
  - `SecretCodeReceiver` با `SECRET_CODE` host=`1363`، scheme=`android_secret_code` → فقط `MainActivity` را باز می‌کند.
  - Activityهای غیرexport: Onboarding, Guide, Recorder, ReportDetail, ScreenShare, ParentViewer؛ `ScreenShareService`؛ `FileProvider`.
- `app/.../MainActivity.kt`: ناوبری پایین (داشبورد/گزارش‌ها/هشدارها/تنظیمات)؛ در `onCreate` اگر `onboardingDone=false` به `OnboardingActivity` می‌رود؛ قفل/پوشش روی محتوا؛ خروج با کلید بازگشت بدون رمز؛ `refreshDisplayName` با نام نمایشی.
- `app/.../util/DisplayName.kt`: `Context.displayAppName()` و `Activity.applyDisplayNameToRecents()`.
- `app/.../util/LauncherName.kt`: `HIDDEN_INDEX=5`، `apply(context,index)` فعال/غیرفعال‌کردن aliasها.
- `app/.../util/SecretEntry.kt`: `HOST="1363"`، `DIAL_CODE="*#*#1363#*#*"`.
- `app/.../SecretCodeReceiver.kt`: بررسی host و باز کردن `MainActivity` با `NEW_TASK|CLEAR_TOP`.
- `app/.../OpenAppTileService.kt`: `onStartListening`/`onClick`؛ برچسب کاشی = `displayAppName()`؛ آیکون `ic_tile_open`؛ در اندروید ۱۴+ `startActivityAndCollapse(PendingIntent)` و در پایین‌تر Intent؛ اگر قفل باشد `unlockAndRun`؛ فقط `MainActivity` را باز می‌کند. (لاگ‌های دیباگ موقت حذف شدند.)
- `app/.../QuickAccess.kt`: `requestTile(activity, onResult)` با `StatusBarManager.requestAddTileService` در API 33+؛ در غیر این صورت/خطا `RESULT_MANUAL=-1`؛ `RESULT_*`های StatusBarManager در SettingsFragment تفسیر می‌شوند.
- `app/.../ui/ParentalAuth.kt`: `ParentalGate` (۲۰ دقیقه اعتبار)، `GateGuard.enforce` در `onResume` فعالیت‌ها، `authenticate` (بیومتریک + رمز)، `showSetPin`/`showPin` با عنوان نام نمایشی.
- `app/.../ui/SectionHelp.kt` + `res/layout/view_section_help.xml`:
  - کارت «راهنمای این بخش» با `txtHelpTitle`، `txtHelpBody`، `txtHelpToggle`، `helpHeader`؛ باز/بسته شدن با لمس هدر و ذخیرهٔ وضعیت در SharedPreferences `ui_help_prefs` با کلیدهای `dashboard`/`reports`/`alerts`/`settings` (پیش‌فرض باز).
  - در `DashboardFragment.onViewCreated`، `ReportsFragment.onViewCreated`، `AlertsFragment.onViewCreated` و `SettingsFragment.bind` فراخوانی می‌شود.
  - متن‌های `help_*_title/body` و `section_help_*` در `app/src/main/res/values/strings.xml`.
- `app/.../ui/dashboard/DashboardFragment.kt` + `fragment_dashboard.xml`: تاریخ، کارت مصرف امروز + نوار پیشرفت + سقف هشدار، نمودار هفتگی، پرمصرف‌ترین برنامه‌ها، شبکه‌های اجتماعی، سایت‌ها، خلاصهٔ روز.
- `app/.../ui/reports/ReportsFragment.kt` + `fragment_reports.xml`:
  - `ReportKind`: `SCREEN, APP, SITE, BLOCKED_SITE, ALERT, NOTE, MESSAGE, SEARCH, ANON`.
  - `ReportRow(id, dateKey, typeLabel, title, subtitle, time, sortTs, kind, removable)`.
  - ردیف‌ها: `screen|<date>`، `app|<date>|<pkg>`، `site|<date>|<host>|<blocked>`، `alert|<date>|<key>`، `note|<date>|<at>`، `msg|<date>|<at>|<pkg>`، `srch|<date>|<at>|<pkg>`، `anon|<date>`.
  - فیلتر بازه (امروز/۷/۳۰/همه)، جست‌وجوی نرمال‌شده، چیپ‌های نوع، خروجی CSV، یادداشت جدید، حذف انتخابی (نیازمند احراز هویت؛ حذف `app/site/alert/note/msg/srch/anon` پشتیبانی می‌شود)، لمس سطر → `ReportDetailActivity`.
  - کارت راهنما در بالای صفحه.
- `app/.../ui/reports/ReportDetailActivity.kt`: جزئیات `screen` (خلاصه روز)، `anon`، `app` (آمار استفاده/باز شدن‌ها/زمان‌ها و سایت‌ها برای مرورگر)، `site` (آمار بازدید، لینک‌ها، عبارت‌های جست‌وجو)، `alert`، `note`، `msg` (متن پیام + پیام‌رسان + زمان + شناسه بسته)، `srch` (عبارت جست‌وجو + برنامه + زمان).
- `app/.../ui/alerts/AlertsFragment.kt` + `fragment_alerts.xml`: هشدارهای ۳۰ روز گذشته و برچسب‌های فارسی `alertTypeLabel`.
- `app/.../ui/settings/SettingsFragment.kt` + `fragment_settings.xml`:
  - **دسته‌بندی تنظیمات**: شش دستهٔ کارت‌مانند `catMonitoring` (پایش و محدودیت‌ها)، `catAppearance` (نام و ظاهر برنامه)، `catSecurity` (امنیت و ورود)، `catPermissions` (دسترسی‌ها و مجوزها)، `catLive` (نمایش زندهٔ صفحه)، `catTools` (ابزارها، داده‌ها و راهنما)؛ هر کنترل داخل wrapper با شناسهٔ `ctrl*` قرار دارد.
  - **مدیریت کنترل‌ها**: دکمهٔ همیشه‌نمایان `btnManageControls` + خلاصهٔ `txtControlsSummary`؛ دیالوگ `dialog_manage_controls.xml` (`containerControls`) با CheckBox به‌ازای هر کنترل از `SettingsControls.kt` (`SettingsControl` با `id/category/labelRes/accesses`، `SettingsCategory`، `SettingsAccess`). انتخاب‌ها در `SettingsStore.enabledControls`/`hasSavedControls` (کلیدهای `settings_controls`/`settings_controls_saved` در SecurePrefs) ذخیره می‌شوند؛ پیش‌فرض همه فعال. `applyControlsVisibility()` کنترل‌ها و دسته‌های خالی را پنهان/نمایان می‌کند.
  - **دریافت دسترسی بر اساس کنترل‌های افزوده‌شده**: `requestAccessForControls(newlyAdded)` دسترسی‌های لازم را در `pendingAccess` صف می‌کند و `processNextAccess()` به‌ترتیب: آمار استفاده/دسترسی‌پذیری/بهینه‌سازی باتری → باز کردن صفحهٔ تنظیمات اندروید (با `awaitingSettingsReturn` و ادامه در `onResume`)، اعلان/میکروفون → `ActivityResultContracts.RequestPermission` (ادامه در callback). نقشهٔ دسترسی‌ها: `MONITORING`→USAGE+NOTIFICATION، `PERM_USAGE`→USAGE، `PERM_NOTIFICATION`→NOTIFICATION، `PERM_ACCESSIBILITY`→ACCESSIBILITY، `PERM_MIC`/`RECORDER`→MIC، `PERM_BATTERY`→BATTERY.
  - کلید `switchMonitoring`، متن `txtMonitorOnly` («حالت فقط نظارتی…»)، کارت `helpSettings`.
  - نام نمایشی (`btnChangeAppName`، `txtAppNameCurrent`)، انتخاب نام آیکون (`btnLauncherName`)، کلید «اجرای مخفی» (`switchHiddenApp`) + `txtHiddenAppHint`، دکمه‌های `btnAddQuickTile` و `btnHiddenGuide`.
  - دیالوگ مخفی‌شدن (`showHiddenAppDialog`) فقط پیام دو راه بازیابی (کد شماره‌گیر و تنظیمات ← برنامه‌ها ← controller) را نشان می‌دهد؛ در حالت مخفی کامل دکمهٔ افزودن کاشی پنهان و `MonitorScheduler.sync` صدا زده می‌شود. `requestQuickTile()`/`showQuickTileGuide()`/`showHiddenGuideDialog()` (راهنمای به‌روزشده) در حالت عادی.
  - سقف‌های هشدار (`inputScreenLimit`/`inputSocialLimit`/`btnSaveLimits`)، برنامه‌های اجتماعی (`btnSocialPackages`)، فهرست سایت‌های نامناسب (`btnBlocklist`), دسته‌بندی خودکار (`switchBlockCategories`)، بیومتریک (`switchBiometric`)، مجوزها (Usage/اعلان/دسترسی‌پذیری/میکروفون/باتری)، تغییر رمز (`btnChangePin`)، راهنما (`btnGuide`)، ضبط صدا (`btnRecorder`).
  - بخش نمایش زنده: حساب والدین (`btnParentAccount`)، نمایش UID یکتای همین گوشی (`txtShareUid` با `share_uid_current`) + کپی (`btnCopyShareUid`)، اشتراک صفحه (`btnScreenShare`)، مشاهده دستی (`btnParentViewer`)، و بخش «فرزندان ذخیره‌شده»: `btnAddChild`، `containerChildren`؛ هر ردیف با `item_child_profile.xml` (نام قابل لمس برای باز کردن `ParentViewerActivity` با `EXTRA_CHILD_ID`، شناسه/نام کاربری، دکمه‌های ویرایش/حذف). دیالوگ افزودن/ویرایش `dialog_child_profile.xml` (نام، UID، نام کاربری، رمز با اعتبارسنجی `ShareUid.isValid` و قواعد حساب والدین).
  - ذخیره‌سازی: `SettingsStore.childProfiles()`/`upsertChildProfile()`/`deleteChildProfile()` با `ChildProfile(id,name,uid,username,password)`؛ کلید `child_profiles` در SecurePrefs به‌صورت یک رشتهٔ رمزگذاری‌شده AES-256-GCM (فیلدها با Base64 URL-safe و جداکننده‌های `:` و newline).
  - `bind()` هنگام باز شدن قفل صدا زده می‌شود و listenerها/کارت راهنما را ست می‌کند.
- `app/.../OnboardingActivity.kt` + `activity_onboarding.xml`: متن معرفی + `txtMonitoringOnly` + دو کارت «چه چیزی ثبت می‌شود / هرگز ثبت نمی‌شود» + ۴ مرحله (Usage، اعلان، دسترسی‌پذیری، رمز) + `switchHideIcon` (پیش‌فرض خاموش؛ مخفی‌سازی فقط با درخواست کاربر) + دکمهٔ شروع (`btnStart`). در `startMonitoring`: `onboardingDone=true`، `monitoringEnabled=true`، `ParentalGate.unlock()`، اعمال LauncherName (قبل از شروع پایش) و سپس `MonitorScheduler.sync()`؛ در صورت مخفی‌بودن دیالوگ `launcher_hidden_message` با دو پارامتر (`DIAL_CODE`, `app_name`).
- `app/.../RoleSelectionActivity.kt` + `activity_role_selection.xml`: انتخاب یک‌بارهٔ نقش گوشی (فرزند/والدین) و ذخیره در `SettingsStore.deviceRole`؛ والدین → `ParentHomeActivity`، فرزند → `OnboardingActivity`/`MainActivity`.
- `app/.../screen/ParentHomeActivity.kt` + `activity_parent_home.xml`: صفحهٔ اصلی گوشی والدین (بدون پایش) شامل هشدار «هیچ پایشی روی این گوشی نیست»، مدیریت فرزندان ذخیره‌شده (همان `dialog_child_profile`/`item_child_profile`)، دکمه‌های `btnParentHomeReports` (گزارش‌ها)، `btnParentHomeGallery` و راهنمای اتصال P2P؛ در `onCreate` `MonitorScheduler.stop(this)`.
- `app/.../screen/ParentReportsActivity.kt` + `activity_parent_reports.xml` + `item_parent_report.xml` + `item_child_report_source.xml` + `P2PClient.kt`: نمایش گزارش‌های محلی و دریافت مستقیم گزارش‌های گوشی فرزند (کشف UDP، Basic Auth، `/reports/dates` و `/reports/day`، رمزگشایی `PhotoCrypto`، پارس با `ReportCodec.fromJson`)؛ گزارش‌ها شامل خلاصهٔ مصرف صفحه، برنامه‌ها، هشدارها، سایت‌ها، پیام‌ها و جست‌وجوها هستند.
- `app/.../screen/`: `ScreenShareActivity` (شروع اشتراک + درخواست مجوز CAMERA + عکس محلی اسکرین‌شات/دوربین + باز کردن گالری)، `ScreenShareService` (MediaProjection + LocalServer/HTTP روی Wi‑Fi، UID discovery UDP 8090، Basic Auth؛ مسیرهای `/capture/screen` و `/capture/camera?lens=front|back` با `PhotoCrypto` رمزگذاری می‌شوند؛ FGS نوع `mediaProjection|camera`؛ `latestFrame()` برای اسکرین‌شات محلی)، `ParentViewerActivity` (پیش‌پر کردن و اتصال خودکار با `EXTRA_CHILD_ID`؛ دکمه‌های اسکرین‌شات/دوربین جلو/عقب که عکس رمزگشایی‌شده را در `PhotoStore` ذخیره می‌کنند؛ `fetchBytes`)، `CameraCapture` (Camera2 بدون پیش‌نمایش، خروجی JPEG، فقط با مجوز CAMERA)، `PhotoGalleryActivity` (گالری خصوصی والدین پشت `ParentalAuth.GateGuard` با حذف تک/همه).
- `core/.../util/PhotoCrypto.kt`: رمزنگاری انتقال عکس با AES-256-GCM و کلید PBKDF2-HMAC-SHA256 (۲۰٬۰۰۰ تکرار) از `username:password` + UID؛ `encrypt`/`decrypt`.
- `core/.../store/PhotoStore.kt`: `PhotoMeta(id,kind,takenAt,childName)` با نوع‌های `screen`/`camera_front`/`camera_back`؛ ذخیرهٔ رمزگذاری‌شده AES-256-GCM در `filesDir/photos/p_<ts>_<rand>.enc` (سرآیند MAGIC/kind/takenAt/childNameBase64 + JPEG داخل همان فایل رمزشده)؛ `save/list/loadJpeg/delete/deleteAll/totalSizeBytes`؛ در `App.onCreate` با `PhotoStore.attach(this)` راه‌اندازی می‌شود.
- تست‌های core اکنون شامل `PhotoCryptoTest` (۳ تست: رفت‌وبرگشت، رد رمز/UID اشتباه، IV تازه) و `AudioCryptoTest` (۲ تست) هستند → مجموع ۲۴ تست.
- `app/src/main/AndroidManifest.xml`: مجوز `CAMERA`، `FOREGROUND_SERVICE_CAMERA`، `FOREGROUND_SERVICE_DATA_SYNC`، `uses-feature camera/front (required=false)`، `ScreenShareService` با `foregroundServiceType="mediaProjection|dataSync|camera|microphone"` و `PhotoGalleryActivity` غیرexport.
- `app/src/main/java/ir/parentalcontrol/app/ui/AuthShield.kt` + `ParentalAuth.authenticate/authenticateWithPin`: هنگام نمایش هر پنجرهٔ قفل/احراز هویت یک Dialog تمام‌صفحهٔ مات روی محتوای زیرین قرار می‌گیرد و تا پایان احراز هویت هیچ محتوایی از زیر آن دیده نمی‌شود.
- **ابزار تست فقط debug**: `app/src/debug/AndroidManifest.xml`، `app/src/debug/java/.../DebugDriverReceiver.kt` و `DebugLauncherActivity.kt` فقط در APK دیباگ هستند و در release وجود ندارند. دستورهای broadcast (`dump_state`, `setup_parent`, `setup_child`, `add_child`, `start_share`, `stop_share`, `set_auto_shot`, `unlock_gate`/`lock_gate`, `parent_home`, `viewer`, `reports`, `config`, `gallery`, `send_request`, `set_child_config`, `auto_sync`, `probe [--ez audio true --ez camera true]`) نتیجه را با تگ `PCDebug` در logcat ثبت می‌کنند؛ `DebugLauncherActivity` (exported در debug) برای باز کردن صفحه‌های داخلی روی گوشی‌هایی که تزریق ورودی ADB در آن‌ها محدود است به‌کار می‌رود.
- کنترل جدید تنظیمات: `PHOTO_GALLERY` (`photos`) در دستهٔ نمایش زنده با `btnPhotoGallery` در `ctrlPhotoGallery`.
- `app/.../recorder/RecorderActivity.kt`: ضبط دستی و آشکار صدا در فضای خصوصی برنامه.
- `app/.../ui/guide/GuideActivity.kt`: راهنمای حریم خصوصی/قانونی.

## ۵) مدل UI و رشته‌ها

- همهٔ رشته‌های فارسی در `app/src/main/res/values/strings.xml` (و چند رشتهٔ ماژول `monitor` در `monitor/src/main/res/values/strings.xml`).
- ناوبری پایین: `R.menu.menu_bottom` با `nav_dashboard`, `nav_reports`, `nav_alerts`, `nav_settings`.
- رنگ‌ها (`colors.xml`): primary `#0F766E`, primary_container `#CCFBF1`, surface_variant `#EEF5F3`, stroke `#DCE7E4`, muted `#6B7280`, danger `#DC2626`, bg `#F4F7F6`.
- layoutهای مهم: `fragment_dashboard.xml`، `fragment_reports.xml`، `fragment_alerts.xml`، `fragment_settings.xml`، `view_section_help.xml`، `activity_onboarding.xml`، `activity_main.xml` (toolbar + container + bottomNav + lockOverlay).
- کارت راهنمای بخش‌ها با `<include layout="@layout/view_section_help"/>` در هر چهار صفحه اضافه شده و در کد با `SectionHelp.bind(...)` مقداردهی می‌شود.

## ۶) دستورهای ساخت و نصب

```powershell
# بیلد + تست واحد
$env:JAVA_HOME='C:\dev\jdk\jdk-17.0.21.1+2'
$env:ANDROID_HOME='C:\dev\android-sdk'
$env:ANDROID_SDK_ROOT='C:\dev\android-sdk'
.\gradlew.bat --console=plain --no-daemon testDebugUnitTest assembleDebug

# خروجی
# app\build\outputs\apk\debug\app-debug.apk

# نصب روی گوشی متصل (اکنون مجاز است)
C:\dev\android-sdk\platform-tools\adb.exe install -r "H:\Projects\parental control\app\build\outputs\apk\debug\app-debug.apk"

# کپی برای نصب دستی در صورت نیاز
C:\dev\android-sdk\platform-tools\adb.exe push "H:\Projects\parental control\app\build\outputs\apk\debug\app-debug.apk" /sdcard/Download/pc-app-debug.apk
```

- Git (احراز هویت محلی):
  `C:\dev\git\cmd\git.exe -c safe.directory='H:/Projects/parental control' -c user.name='jaliltoosi' -c user.email='jaliltoosi@gmail.com' -C 'H:\Projects\parental control' ...`
- تست‌های دستی مفید روی گوشی:
  - `adb shell cmd package query-receivers --brief -a android.provider.Telephony.SECRET_CODE -d android_secret_code://1363` → باید `ir.parentalcontrol.app/.SecretCodeReceiver` را برگرداند.
  - `adb shell cmd package query-receivers --brief -a android.provider.Telephony.SECRET_CODE -d android_secret_code://727368` → نباید گیرندهٔ برنامه را برگرداند.
  - `adb shell cmd statusbar add-tile 'ir.parentalcontrol.app/.OpenAppTileService'`؛ برای فعال شدن bind کاشی، پنل تنظیمات سریع را باز کنید (`cmd statusbar expand-settings`) سپس `cmd statusbar click-tile ...` (تست شد و OnboardingActivity باز شد).
  - `adb shell cmd statusbar collapse` (روی MIUI ممکن است نیاز به باز کردن دستی پنل باشد).
  - لاگ‌های مفید: `adb logcat -s BrowserA11y:*`.

## ۷) محدودیت‌ها و کارهای باقی‌مانده

- **تست دو‌دستگاهی انجام شد (۲۰۲۶-۱۲-۲۳)**: گوشی Poco `21061110AG` (سریال `diuwovq8uo89dayp`، IP `192.168.1.5`، نقش والدین با رمز `13631363`، حساب والدین `tablet:13631363`، پروفایل فرزند «تبلت» با UID `CZMQ-H38J` مربوط به گوشی فعلی) + تبلت Samsung `SM-P205` (سریال `RR2N5009BLR`، IP `192.168.1.3`، نقش فرزند با رمز `13631363`، حساب والدین `tablet:13631363`، سرویس دسترسی‌پذیری فعال). موارد تأییدشده: شروع اشتراک زندهٔ صفحه بدون پنجرهٔ MediaProjection از طریق سرویس دسترسی‌پذیری (`running=true` روی `192.168.1.3:8089`)، تازه‌شدن تصویر فریم (`/frame.jpg` با هدر JPEG و تغییر هش پس از تغییر صفحه)، `GET /info` با تطبیق UID و رد رمز اشتباه (401)، `/capture/screen` و `/capture/camera?lens=front` رمزگذاری‌شده و قابل رمزگشایی، `/reports/dates` و `/reports/day`، `/config/get`، `/audio/stream` (پاسخ ۲۰۰ و خواندن ۲۰۴۸ بایت اول)، `GET /auto-shots/list` و همگام‌سازی ۱۱ اسکرین‌شات خودکار روی Poco (با حذف از تبلت پس از `ack`)، باز شدن `ParentHomeActivity` روی Poco با نمایش فرزند «تبلت»، اتصال خودکار `ParentViewerActivity` و نمایش «در حال مشاهده زنده صفحه فرزند»، باز شدن `ParentReportsActivity` با گزارش‌های محلی Poco و بارگذاری صفحه‌ها، باز شدن تنظیمات قفل‌شدهٔ تبلت با رمز `13631363` (و نمایش ۲۵ کنترل از ۲۵ در `SettingsFragment`)، ارسال «درخواست مشاهدهٔ صفحه» به‌صورت Unicast UDP 8091 و نمایش اعلان کانال `share_request` روی تبلت (پس از تأیید مشکل Broadcast در Poco و افزودن مسیر Unicast به `P2PClient.sendShareRequest`/`ParentViewerActivity`)، و اعمال/بازگردانی تنظیمات فرزند از طریق `POST /config/apply` (تغییر به ۹۰۰/۶۰۰ دقیقه + `example.com` و سپس بازگردانی دقیق به ۲۴۰/۱۲۰ و فهرست خالی؛ `pushed=true` و تأیید با `/config/get`). همچنین نسخهٔ release (R8) روی تبلت نصب و تأیید شد: باز شدن `MainActivity`، ورود با رمز `13631363`، نمایش `SettingsFragment`، باز کردن `ScreenShareActivity` از دکمهٔ تنظیمات و شروع اشتراک با `START_SCREEN_SHARE_ACCESSIBILITY` بدون پنجرهٔ MediaProjection (پس از فعال بودن سرویس دسترسی‌پذیری؛ پیش از فعال‌شدن سرویس، طبق طراحی به پنجرهٔ MediaProjection برمی‌گردد) و پاسخ `GET /frame.jpg` با JPEG معتبر روی `192.168.1.3:8089`. گوشی Poco در میانهٔ تست از USB جدا شد؛ نسخهٔ release پیش از جدا شدن روی آن نصب و باز شدن `ParentHomeActivity`/`ParentViewerActivity` تأیید شده بود. کامیت محلی با نویسندهٔ `jaliltoosi` انجام می‌شود؛ push/release گیت‌هاب فقط در صورت درخواست.
- **تست‌های دستی روی Poco محدود است**: چون «اشکال‌زدایی USB (تنظیمات امنیتی)» روی Poco روشن نیست، تزریق لمس/کلید و `settings put secure` از ADB ممکن نیست؛ تست UI روی Poco با ابزارهای فقط-debug (`DebugDriverReceiver`/`DebugLauncherActivity`) و `am start` انجام شد و در release این ابزارها وجود ندارند. تست لمسی روی تبلت (Samsung) انجام شد (باز کردن قفل با رمز و نمایش تنظیمات).
- تست نمایش زنده/عکس/گزارش P2P و دوربین بدون پیش‌نمایش (`CameraCapture`) روی دو گوشی واقعی در Wi-Fi مشترک انجام شد.
- مستندات `docs/PRIVACY_POLICY.md` و `docs/LEGAL_GUIDE.md` باید پیش از انتشار عمومی توسط وکیل/مرجع قانونی بازبینی شوند.
- مستندات `docs/PRIVACY_POLICY.md` و `docs/LEGAL_GUIDE.md` باید پیش از انتشار عمومی توسط وکیل/مرجع قانونی بازبینی شوند.
- `README.md` و `docs/ARCHITECTURE.md` باید با هر تغییر جدید هم‌گام بمانند.
- نقشهٔ راه آیندهٔ ثبت‌شده در `docs/ROADMAP.md` (از جمله قالب‌های آمادهٔ فهرست هشدار و اقدام‌های اعلان) هنوز پیاده نشده و باید با اصل «فقط نظارتی» سازگار بماند.

## ۸) قواعد ادامهٔ کار

1. پاسخ‌ها به کاربر فارسی و خلاصه باشد؛ کد/UI فارسی و RTL بماند.
2. هیچ قابلیت مسدودسازی، بستن اجباری برنامه، فیلتر شبکه یا تزریق ورودی اضافه نشود مگر با درخواست صریح و شفاف؛ «فقط نظارتی» اصل ثابت است.
3. هر تغییر در داده‌های جمع‌آوری‌شده باید در `strings.xml` (آشناسازی/راهنماها)، `README.md`، `docs/PRIVACY_POLICY.md`، `docs/LEGAL_GUIDE.md` و `docs/ARCHITECTURE.md` منعکس شود.
4. تغییرات را با بیلد و تست‌های واحد بررسی و با پیام فارسی و نویسندهٔ `jaliltoosi <jaliltoosi@gmail.com>` کامیت کنید؛ push فقط در صورت درخواست.
5. برای تغییر کد شماره‌گیر، هم `SecretEntry.kt` و هم `AndroidManifest.xml` (host) و هم متن‌های مستندات/راهنما باید به‌روزرسانی شوند؛ قالب استاندارد `*#*#<کد>#*#*` است.
6. در صورت تغییر چیدمان یا افزودن بخش جدید، کارت راهنمای آن بخش (`SectionHelp`) و رشته‌های توضیحی را اضافه کنید.
