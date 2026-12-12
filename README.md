# AppLock — قفل برنامه‌ها 🔒

اپلیکیشن اندرویدی برای قفل‌کردن برنامه‌های گوشی با **رمز عددی**، **اثر انگشت** یا **هر دو**.
دوزبانه (فارسی پیش‌فرض + انگلیسی)، تم خودکار روشن/تیره، پشتیبانی از اندروید ۸ به بالا.

An Android app locker: lock any app on your phone with a **numeric PIN**, **fingerprint**, or **both**.
Bilingual (Persian default + English), automatic light/dark theme, Android 8+.

---

## ✨ امکانات / Features

- 📱 فهرست همه‌ی برنامه‌های نصب‌شده با آیکون، جستجو و قفل تک‌تک یا گروهی برنامه‌ها
  *(List all installed apps with icons; lock apps one-by-one, all at once, or via search)*
- 🔑 سه روش بازکردن قفل: رمز عددی (۴ تا ۶ رقم) / اثر انگشت / هر دو
  *(Three unlock methods: 4–6 digit PIN / fingerprint / both)*
- 🔐 صفحه‌ی قفل روی هر برنامه‌ی قفل‌شده: رمز غلط → خطا + لرزش؛ ۵ تلاش ناموفق → قفل موقت ۳۰ ثانیه
  *(Lock screen over every locked app: wrong PIN → error + vibration; 5 failures → 30s lockout)*
- ⏱️ بازکردن موقت: ورود تا ۵ دقیقه / ۳۰ دقیقه / ۱ ساعت / تا پایان امروز؛ خروج از برنامه → قفل مجدد فوری
  *(Temporary unlock: 5 min / 30 min / 1 hour / until end of day; leaving the app re-locks it immediately)*
- 🗑️ حذف کامل قفل هر برنامه، هم از صفحه‌ی قفل و هم از لیست اصلی
  *(Remove a lock entirely, either from the lock screen itself or from the main list)*
- 🛡️ رمز به‌صورت hash با نمک تصادفی (SHA-256 × 3000) ذخیره می‌شود — بازیابی رمز وجود ندارد
  *(PIN stored as salted SHA-256 (×3000 rounds) — there is no recovery by design)*
- 🚫 صفحه‌ی قفل ضد اسکرین‌شات (FLAG_SECURE)، بدون ماندگاری در Recents
  *(Lock screen is screenshot-protected and excluded from Recents)*
- 🌐 بدون اینترنت، بدون تبلیغات؛ فقط از سرویس دسترسی‌پذیری برای تشخیص برنامه‌ی جاری استفاده می‌کند
  *(No internet, no ads; accessibility service is only used to detect the foreground app)*

## 📥 نصب / Install

فایل [AppLock-1.0.0.apk](https://github.com/zuser-demo/AppLock/releases/latest) را از Releases دانلود کنید،
در گوشی باز کنید و نصب را تأیید کنید (ممکن است لازم شود «نصب از منابع ناشناس» فعال شود).

Download `AppLock-1.0.0.apk` from the [Releases](../../releases/latest) page, open it on your phone and confirm (enable "install unknown apps" if asked).

## 🚀 راه‌اندازی اولیه / First-run setup

1. برنامه را باز کنید؛ کارت «سرویس دسترسی‌پذیری» را با دکمه‌ی **فعال‌سازی در تنظیمات** روشن کنید و در لیست، سرویس **AppLock** را اجازه دهید.
   *(Enable the AppLock accessibility service — it is required and only detects which app opened.)*
2. **روش باز کردن قفل** را انتخاب کنید: رمز عددی / اثر انگشت / هر دو.
3. اگر روش شامل رمز است، **تنظیم رمز عددی** را بزنید و رمز ۴ تا ۶ رقمی را دو بار وارد کنید.
4. در لیست، چک‌باکس **قفل** هر برنامه‌ی دلخواه را بزنید. تمام!

## 🧪 امضای نسخه / Release signing

کلید امضا در ریپو نیست (امنیتی)؛ اگر APK را خودتان می‌سازید، یک keystore بسازید:

```bash
keytool -genkeypair -keystore applock.keystore -alias applock \
  -keyalg RSA -keysize 2048 -validity 10000
```

## 🔨 ساخت از سورس / Build from source

بدون Gradle — فقط JDK 17 و Android SDK (platform 34 + build-tools 34.0.0):

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-17
./build.sh
# → AppLock-1.0.0.apk
```

خط لوله‌ی ساخت: `aapt2 compile/link` → `javac` → `d8` → `zipalign` → `apksigner` (امضای v2+v3).

## 🏗️ معماری / Architecture

| کامپوننت | نقش |
|---|---|
| `AppLockService` | سرویس دسترسی‌پذیری؛ تشخیص بازشدن برنامه‌های قفل‌شده (فقط `TYPE_WINDOW_STATE_CHANGED`) |
| `LockActivity` | صفحه‌ی قفل: کیبورد عددی، اثر انگشت (BiometricPrompt در API 28+، FingerprintManager در 26–27)، بازکردن موقت |
| `SetupPinActivity` | تنظیم/تغییر رمز با تأیید دومرحله‌ای |
| `MainActivity` | لیست برنامه‌ها + وضعیت سرویس + انتخاب روش قفل |
| `LockStore` | ذخیره‌ی امن وضعیت: hash رمز، برنامه‌های قفل‌شده، زمان‌های بازکردن موقت، قفل تلاش‌های ناموفق |

## ⚠️ نکات امنیتی / Security notes

- رمز عددی قابل بازیابی نیست؛ اگر فراموش شود باید داده‌ی برنامه پاک شود (همه‌ی قفل‌ها حذف می‌شوند).
  *(The PIN cannot be recovered; if forgotten you must clear the app's data.)*
- سرویس دسترسی‌پذیری محتوای صفحه را نمی‌خواند (`canRetrieveWindowContent=false`) و هیچ داده‌ای ارسال نمی‌کند.
- برخی لانچرها ممکن است رویداد پنجره را با تأخیر بفرستند؛ در چنین حالتی صفحه‌ی قفل با تأخیر کوتاه ظاهر می‌شود.

## 📄 License

MIT — see [LICENSE](LICENSE).
