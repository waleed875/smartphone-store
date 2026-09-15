# حالة المشروع — Smartphone Store 1.2

التاريخ: 2026-09-15

## الحالة الحالية

المسارات الأساسية للمتجر منفذة: الكتالوج والمخزون، الشراء والموردون، المبيعات والعملاء، المرتجعات والتحصيلات، الصندوق والمصروفات، المحاسبة والتقارير، الضمان/الصيانة، الأدوار والتدقيق، النسخ الاحتياطي، Windows Service والوصول الآمن من الهاتف عبر Tailscale HTTPS.

Flyway وصل إلى V10. المبيعات تحفظ Snapshot لمدة الضمان، والأجهزة المتسلسلة مرتبطة بالـIMEI/Serial وتاريخ البيع والمرتجعات.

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

Core GitHub Actions الخاصة بالـcheckout وJava وNode تستخدم إصدارات v5 المبنية على Node 24؛ تبقى artifact actions على v4 ضمن المسار المدعوم المستخدم حاليًا.

## ما لا يمكن اعتباره مثبتًا آليًا

- تشغيل واجهة Electron تفاعليًا واختبار التنقل والطباعة/الكاميرا على جلسة Windows مكتبية حقيقية.
- إعادة تشغيل جهاز Windows فعلي والتحقق من الخدمة بعد الإقلاع.
- التحقق من طابعة/ماسح USB وكاميرا هاتف حقيقية.
- شبكة Tailscale الفعلية وسياسة ACL/Grants الخاصة بالمتجر.
- توقيع Authenticode للمثبت والخادم؛ المثبت الحالي unsigned.
- تجربة Disaster Recovery على نسخة من بيانات المتجر الفعلية وعلى جهاز Windows فعلي قبل الإطلاق العام.

## قرار الإصدار

يمكن إنتاج حزمة Release Candidate من CI. مسار تثبيت/إزالة سطح المكتب ومسار Backup → Restore على PostgreSQL 18 أصبحا مغطّيين آليًا. لا تُسمى Public Production Release قبل نجاح تجربة جهاز Windows فعلية تشمل إعادة التشغيل والطباعة/الكاميرا، تجربة استعادة على نسخة من بيانات المتجر الحقيقية، اختبار الهاتف/Tailscale، وإضافة Code Signing موثوق للمثبت.
