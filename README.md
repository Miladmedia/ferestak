# فرستک

«فرستک» (به معنای «فرستنده کوچک») یک اپلیکیشن اندرویدی متن‌باز و بدون نیاز به اینترنت برای انتقال فایل از گوشی اندرویدی به **اندروید، iOS/iPadOS، Windows و macOS** از طریق **شبکه محلی و مرورگر وب** است. گیرنده نیازی به نصب اپلیکیشن ندارد.

## ویژگی‌ها
- انتخاب فایل، عکس، ویدیو، سند، مخاطب (خروجی استاندارد `.vcf`) و فایل APK قابل‌دسترس از طریق Storage Access Framework.
- احراز هویت محلی پیش از شروع نشست با `BiometricPrompt` (اثر انگشت، چهره یا اعتبارنامه دستگاه) بدون ساخت PIN ناامن.
- تولید توکن تصادفی رمزنگارانه موقت در نشانی نشست و باطل‌سازی فوری پس از توقف نشست.
- پشتیبانی از `HTTP Range` برای ادامه دانلود پس از قطع موقت و دانلود دسته‌ای به شکل ZIP استریم‌شده.
- رابط کاربری راست‌چین فارسی با پشتیبانی از حالت روشن و تاریک و سبک شیشه مات کنترل‌شده.

## SDK و پیش‌نیازها
- `minSdk = 26` (Android 8.0) و `targetSdk = 35` (Android 15).
- JDK 17 و Android SDK Platform 35.

## ساخت محلی و GitHub Actions
- ساخت Debug APK محلی: `gradle assembleDebug`
- اجرای تست‌های واحد: `gradle testDebugUnitTest`
- Workflowهای `android-ci.yml` و `build-apk.yml` در `.github/workflows` قرار دارند؛ Artifact خروجی با دوره نگهداری ۱۴ روزه بارگذاری می‌شود.

## ساخت مخزن جدید و کار با Git
```bash
git init
git branch -M main
git add .
git commit -m "Initial commit: Ferestak Android app"
git remote add origin https://github.com/<USERNAME>/ferestak.git
git push -u origin main
```
