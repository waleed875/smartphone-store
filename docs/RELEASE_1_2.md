# إصدار Windows 1.2.0

## مكونات الحزمة

الحزمة `SmartphoneStore-1.2.0-Windows-x64.zip` تحتوي الخادم `app.jar`، مثبت Electron، WinSW x64، سكربتات Windows، وثائق التشغيل وبصمات SHA-256.

WinSW مثبت في workflow على الإصدار الرسمي المستقر `v2.12.0` بدل تنزيل latest وقت البناء. مثبت Electron يُبنى بـ NSIS x64.

## تثبيت جديد

المتطلبات على كمبيوتر المتجر:
- Windows 10/11 x64.
- Java 21 على PATH.
- PostgreSQL 18 محلي، مع قاعدة/مستخدم تم إعدادهما وفق `WINDOWS_PRODUCTION.md`.

بعد فك الحزمة افتح PowerShell كمسؤول وشغّل:

```powershell
.\scripts\Install-Release.ps1
```

السكربت يهيئ أسرار قاعدة البيانات، يشغل migration/bootstrap مؤقتًا، يثبت Spring Boot كخدمة Windows عبر WinSW، يتحقق من health، ثم يبدأ مثبت سطح المكتب.

## ترقية

```powershell
.\scripts\Update-Release.ps1
```

قبل نسخ JAR الجديد ينشئ السكربت نسخة PostgreSQL احتياطية. إذا لم يصبح الخادم الجديد Healthy فإنه يعيد JAR السابق ويعيد تشغيل الخدمة. Flyway مسؤول عن ترقية المخطط عند التشغيل.

## النزاهة

تحقق من `SHA256SUMS-release.txt` قبل نقل الحزمة إلى جهاز المتجر، خصوصًا إذا نُقلت بواسطة USB.

## حدود RC

المثبت Electron غير موقّع Authenticode حاليًا. بناء NSIS في CI يثبت أن الحزمة قابلة للبناء، لكنه لا يثبت تجربة UAC/SmartScreen أو نجاح تثبيت فعلي على جهاز متجر. قبل Public Production Release نفّذ قائمة `SECURITY_RELEASE_GATE.md` واختبار جهاز نظيف ونسخ/استعادة وهاتف فعلي.
