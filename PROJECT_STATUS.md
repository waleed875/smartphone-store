# حالة المشروع — Smartphone Store 1.2

التاريخ: 2026-09-16

## الحالة الحالية

المسارات الأساسية للمتجر منفذة: الكتالوج والمخزون، الشراء والموردون، المبيعات والعملاء، المرتجعات والتحصيلات، الصندوق والمصروفات، المحاسبة والتقارير، الضمان/الصيانة، الأدوار والتدقيق، النسخ الاحتياطي، Windows Service والوصول الآمن من الهاتف عبر Tailscale HTTPS.

Flyway وصل إلى V10. المبيعات تحفظ Snapshot لمدة الضمان، والأجهزة المتسلسلة مرتبطة بالـIMEI/Serial وتاريخ البيع والمرتجعات. أضيف إنشاء منتج من باركود غير معروف مباشرة من شاشة المنتجات، كما صُححت نقطة البيع لتستخدم مخزون المخزن المحدد بدل المخزون المجمع عبر جميع المخازن.

## بوابة التحقق الآلي

CI يتحقق من:
- React/TypeScript production build.
- Maven unit + PostgreSQL integration tests على PostgreSQL 18.
- ترقية Flyway من مخطط سابق إلى أحدث مخطط بدون حذف البيانات.
- تشغيل Spring production profile مع config-tree secret.
- PowerShell syntax/domain checks على Windows.
- Electron source syntax.
- بناء NSIS x64 installer على Windows.
- تثبيت NSIS فعليًا بصمت تحت Program Files والتحقق من `Smartphone Store.exe` وProductVersion و`resources/app.asar` ثم إزالة التثبيت بصمت.
- أخذ نسخة PostgreSQL 18 بصيغة custom بواسطة `Backup-Database.ps1` والتحقق من SHA-256، ثم تغيير البيانات واستعادتها بواسطة `Restore-Database.ps1` والتأكد من رجوع البيانات الأصلية.
- رفض الاستعادة عند وجود checksum غير صحيح قبل لمس قاعدة البيانات.
- تشغيل Spring production profile بعد الاستعادة للتأكد أن القاعدة المستعادة قابلة للإقلاع وFlyway سليم.
- تجميع release bundle كامل والتحقق من manifest وSHA-256 مع WinSW v2.12.0 المثبت الإصدار.
- release workflow ديناميكي الإصدار مع GitHub Release Draft وتوقيع Authenticode اختياري عند تهيئة شهادة موثوقة.

Core GitHub Actions الخاصة بالـcheckout وJava وNode تستخدم إصدارات v5 المبنية على Node 24؛ تبقى artifact actions على v4 ضمن المسار المدعوم المستخدم حاليًا.

## بوابة التحقق الميداني

أضيف `scripts/windows/Test-FieldValidation.ps1` لتشغيل فحوص جهاز المتجر وتوثيقها. السكربت يتحقق من readiness المحلي، تشغيل خدمة Windows بوضع Automatic، مهمة النسخ الاحتياطي اليومية، سلامة وحداثة أحدث backup عبر SHA-256، وTailscale/loopback اختياريًا.

يدعم السكربت مرحلتين لتوثيق إعادة تشغيل Windows:
- `-PrepareRestart` لحفظ baseline قبل إعادة التشغيل.
- `-VerifyAfterRestart` لإثبات أن الجهاز أعيد تشغيله وأن الخدمة وhealth عادا بنجاح.

ينتج JSON وMarkdown داخل مجلد validation مع نتائج PASS/FAIL/SKIP وقائمة الأدلة اليدوية المطلوبة.

## ما لا يمكن اعتباره مثبتًا آليًا

- تشغيل واجهة Electron تفاعليًا واختبار التنقل والطباعة/الكاميرا على جلسة Windows مكتبية حقيقية.
- التحقق من طابعة/ماسح USB وكاميرا هاتف حقيقية.
- شبكة Tailscale الفعلية وسياسة ACL/Grants الخاصة بالمتجر حتى يجتاز الفحص على الجهاز الحقيقي.
- توقيع Authenticode للمثبت؛ workflow يدعمه اختياريًا لكن لا توجد شهادة موثوقة مهيأة ضمن المستودع.
- تجربة Disaster Recovery على نسخة منفصلة من بيانات المتجر الفعلية وعلى جهاز Windows فعلي قبل الإطلاق العام.

## قرار الإصدار

يمكن إنتاج حزمة Release Candidate من CI. مسار تثبيت/إزالة سطح المكتب ومسار Backup → Restore على PostgreSQL 18 مغطّيان آليًا، وأصبح هناك سكربت موحد لتوثيق فحوص جهاز المتجر وإعادة التشغيل. لا تُسمى Public Production Release قبل نجاح `Test-FieldValidation.ps1` على جهاز المتجر، وتوثيق اختبار Electron والطباعة/الباركود والكاميرا والهاتف، وتجربة استعادة على نسخة من بيانات المتجر الحقيقية، وإضافة Code Signing موثوق للمثبت.
