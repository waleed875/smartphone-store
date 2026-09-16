# بوابة الأمن والجودة قبل الإصدار

هذه البوابة تمنع وصف التطبيق بأنه جاهز للإنتاج قبل اكتمال التحقق الآتي.

## تحقق آلي يجب أن يكون أخضر

- جميع migrations من V1 حتى أحدث إصدار على PostgreSQL 18.
- ترقية schema قائم من V8 إلى V9 دون إعادة إنشاء قاعدة البيانات.
- اختبارات تسجيل الدخول والحظر المؤقت بعد المحاولات الفاشلة.
- عدم تخزين اسم المستخدم أو IP الخام في جدول الحظر؛ يخزن SHA-256 فقط.
- Security headers على الاستجابات، ورفض API المحمي للطلبات المجهولة.
- React/TypeScript production build.
- Spring Boot/PostgreSQL integration tests.
- production profile مع config-tree secret.
- Windows PowerShell parse وdomain source checks.

## تحقق أجهزة/تشغيل يجب إجراؤه على جهاز المتجر

- تثبيت WinSW ثم إعادة تشغيل Windows والتأكد من بدء الخدمة تلقائيا.
- فصل الكهرباء/إعادة التشغيل والتحقق من سلامة PostgreSQL والخدمة.
- تنفيذ backup ثم restore drill على نسخة اختبارية والتحقق من البيانات بعد الاستعادة.
- قارئ USB فعلي: barcode وIMEI/Serial، مع تكرار سريع للمسح.
- هاتف فعلي عبر HTTPS/Tailscale: تسجيل الدخول، الكاميرا، POS، انتهاء/تجديد الجلسة.
- طابعة الفواتير إن كانت ضمن تجهيز المتجر.
- اختبار مستخدم محدود الصلاحيات للتأكد من عدم ظهور التكلفة/الربح أو العمليات غير المصرح بها.

## سكربت التحقق الميداني

بعد تثبيت نسخة Windows على جهاز المتجر، افتح PowerShell كمسؤول من مجلد الحزمة وشغّل:

```powershell
.\scripts\Test-FieldValidation.ps1 -IncludeTailscale
```

السكربت يتحقق من:
- `Test-ProductionReadiness.ps1` وحالة Java/PostgreSQL والخدمة وhealth.
- أن خدمة `SmartphoneStoreBackend` تعمل وأن StartMode هو Automatic.
- وجود Scheduled Task للنسخ الاحتياطي اليومي وعدم تعطيله.
- وجود نسخة PostgreSQL حديثة والتحقق من SHA-256 الخاص بها.
- Tailscale HTTPS وبقاء Spring/PostgreSQL على loopback فقط عند استخدام `-IncludeTailscale`.
- إنشاء تقريري JSON وMarkdown داخل `ProgramData\SmartphoneStore\validation` لتوثيق النتيجة.

### إثبات العودة بعد إعادة تشغيل Windows

قبل إعادة التشغيل:

```powershell
.\scripts\Test-FieldValidation.ps1 -IncludeTailscale -PrepareRestart
```

بعد إعادة تشغيل Windows افتح PowerShell كمسؤول وشغّل:

```powershell
.\scripts\Test-FieldValidation.ps1 -IncludeTailscale -VerifyAfterRestart
```

يفشل الفحص إذا لم يحدث reboot بعد baseline، أو إذا لم تعد خدمة الـBackend إلى Running، أو لم يعد health إلى `UP`.

## أدلة يدوية تبقى مطلوبة

حتى بعد نجاح السكربت يجب توثيق هذه الاختبارات يدويًا:
- تشغيل Electron وتسجيل الدخول والتنقل على كمبيوتر المتجر الحقيقي.
- قارئ USB فعلي للباركود وIMEI/Serial مع تكرار سريع للمسح.
- كاميرا هاتف حقيقية وPOS وتجديد/انتهاء الجلسة عبر Tailscale HTTPS.
- طابعة 80mm عند استخدامها في المتجر.
- مستخدم محدود الصلاحيات للتأكد من حجب التكلفة/الربح والعمليات غير المسموح بها.
- Restore drill على نسخة منفصلة من بيانات متجر حقيقية، وليس على قاعدة الإنتاج مباشرة.

## بوابة الإصدار

لا يطلق وصف `production-release verified` ولا ينشر Release نهائي للتوزيع حتى تكون الاختبارات الآلية خضراء، ويمر `Test-FieldValidation.ps1` على جهاز المتجر، وتوثق نتائج Windows والهاتف والنسخ الاحتياطي والطباعة/قارئ الباركود الفعلية.
