# بوابة الأمن والجودة لإصدار العميل

## قبل بناء الحزمة

- Frontend production build ينجح.
- Maven verify ينجح.
- Flyway يعمل من V1 إلى أحدث migration دون حذف البيانات.
- production profile يعمل مع DB_PASSWORD من config-tree.
- Electron main/preload يمران بفحص syntax.
- جميع سكربتات PowerShell قابلة للـparse.

## على جهاز العميل

يجب نجاح:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1
```

ويشمل ذلك:
- Java 21.
- اتصال PostgreSQL المحلي.
- بقاء PostgreSQL على loopback.
- خدمة SmartphoneStoreBackend تعمل وAutomatic.
- health = UP على 127.0.0.1.
- مهمة النسخ الاحتياطي اليومية موجودة.
- أحدث Backup حديث وله SHA-256 صحيح.

## تحقق يدوي قبل التسليم

- تسجيل الدخول والتنقل داخل Electron.
- إنشاء/تعديل منتج.
- قارئ USB للباركود وIMEI/Serial إن كان موجودًا.
- بيع تجريبي ومرتجع عند الحاجة.
- مسودة شراء ثم استلام شراء.
- طابعة الإيصال عند وجودها.
- مستخدم محدود الصلاحيات لا يرى/ينفذ ما ليس مسموحًا له.
- إعادة تشغيل Windows والتأكد من عودة الخدمة تلقائيًا.

## الشبكة

- Spring Boot: 127.0.0.1 فقط.
- PostgreSQL: محلي فقط.
- لا تفتح 5432 أو 8080 في Firewall/Router.
- نسخة العميل الحالية لا تستخدم ربط الهاتف أو Tailscale.

## النسخ الاحتياطي والاستعادة

قبل أي ترقية أو صيانة مهمة خذ Backup. يفضل تنفيذ Restore drill على نسخة اختبارية قبل الاعتماد النهائي على بيانات حقيقية كبيرة.

## التوقيع

إذا لم تتوفر شهادة Authenticode موثوقة، يبقى المثبت unsigned وقد يظهر SmartScreen. تحقق من SHA-256 للحزمة والمثبت قبل الاستخدام.
