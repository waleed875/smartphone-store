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

## ما لا يمكن اعتباره مثبتًا آليًا

- تشغيل المثبت كاملًا يدويًا على جهاز Windows نظيف ثم إعادة التشغيل.
- التحقق من طابعة/ماسح USB وكاميرا هاتف حقيقية.
- شبكة Tailscale الفعلية وسياسة ACL/Grants الخاصة بالمتجر.
- توقيع Authenticode للمثبت والخادم؛ المثبت الحالي unsigned.
- اختبار استعادة نسخة احتياطية على بيانات المتجر الحقيقية قبل الإطلاق.

## قرار الإصدار

يمكن إنتاج حزمة Release Candidate من CI. لا تُسمى Public Production Release قبل نجاح اختبار جهاز Windows فعلي، اختبار النسخ/الاستعادة، اختبار الهاتف، وإضافة Code Signing موثوق للمثبت.
