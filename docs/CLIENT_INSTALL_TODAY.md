# تثبيت Smartphone Store 1.2.1 على جهاز العميل

هذه هي خطوات التثبيت المعتمدة للنسخة المحلية. التطبيق والخادم وقاعدة البيانات تعمل على نفس جهاز المتجر، ولا يحتاج التشغيل اليومي إلى الإنترنت.

## المتطلبات قبل البدء

- Windows 10/11 x64.
- Java 21 مضمن داخل حزمة Windows الكاملة في مجلد `runtime`، ولا يحتاج تثبيتًا منفصلًا.
- PostgreSQL 18 مثبت محليًا مع أدوات `psql`, `pg_dump`, `pg_restore`.
- افتح PowerShell كمسؤول.
- احتفظ بحزمة الإصدار كاملة، ولا تشغّل Setup.exe وحده لأن التطبيق يحتاج خدمة الـBackend المحلية.

## طريقة التثبيت المختصرة

بعد تثبيت **PostgreSQL 18 محليًا** وفك ضغط حزمة Windows كاملة، انقر بزر الفأرة الأيمن على `INSTALL-LOCAL.cmd` واختر **Run as administrator**. سيجمع فحص المتطلبات وتجهيز قاعدة البيانات والخدمة والنسخ الاحتياطي ومثبت الواجهة في تشغيل واحد. ستظل بحاجة لإدخال كلمات مرور PostgreSQL والمدير الأولى بصورة آمنة.

الخطوات التفصيلية أدناه بديل عند الحاجة للصيانة أو التشخيص. بعد أول تثبيت، يكفي فتح اختصار **Smartphone Store**؛ لا تحتاج اتصالًا بسيرفر بعيد ولا إلى Docker/Node/Maven في جهاز المتجر. لنقل بيانات سيرفر PostgreSQL قديم، راجع `MIGRATE_POSTGRES_LOCAL.md` قبل تشغيل البرنامج على قاعدة جديدة.

## 1. تجهيز قاعدة البيانات

من داخل مجلد الحزمة:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\Prepare-ClientDatabase.ps1
```

سيطلب:
1. كلمة مرور مستخدم PostgreSQL الإداري `postgres`.
2. كلمة مرور جديدة لمستخدم التطبيق `smartphone_store` (12 حرفًا على الأقل).

احتفظ بكلمة مرور مستخدم التطبيق لأن خطوة التثبيت التالية ستطلب نفس الكلمة.

## 2. تثبيت التطبيق كاملًا

```powershell
.\scripts\Install-Release.ps1
```

سيطلب:
- كلمة مرور PostgreSQL لمستخدم `smartphone_store` التي أنشأتها في الخطوة السابقة.
- كلمة مرور مدير النظام الأولى `admin` (12 حرفًا على الأقل).

ثم يقوم تلقائيًا بـ:
- تشغيل Flyway وإنشاء مخطط قاعدة البيانات.
- تثبيت Spring Boot كخدمة Windows باسم `SmartphoneStoreBackend`.
- ضبط الخدمة على Automatic.
- تثبيت النسخ الاحتياطي اليومي.
- إنشاء أول نسخة احتياطية مع SHA-256.
- تنفيذ فحص الجاهزية.
- تشغيل مثبت Electron وإنشاء اختصار سطح المكتب.

## 3. التشغيل الأول

افتح **Smartphone Store** من سطح المكتب، وسجل الدخول بالحساب:

```text
admin
```

واستخدم كلمة المرور التي أدخلتها أثناء التثبيت. أكمل معالج الإعداد الأول: اسم المتجر، العملة، المخزن، بيانات المالك والإيصال.

## 4. فحص الجهاز قبل التسليم

افتح PowerShell كمسؤول:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1
```

يجب ألا يظهر أي FAIL.

ثم اختبر يدويًا:
- تسجيل الدخول والتنقل.
- إنشاء منتج.
- قارئ USB للباركود إن وجد.
- بيع تجريبي وطباعة الإيصال إن وجدت طابعة.
- شراء تجريبي واستلامه.
- مستخدم محدود الصلاحيات.
- التأكد من وجود Backup داخل `C:\ProgramData\SmartphoneStore\backups`.

## 5. اختبار إعادة التشغيل

قبل إعادة تشغيل Windows:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1 -PrepareRestart
```

أعد تشغيل Windows، ثم:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1 -VerifyAfterRestart
```

يجب أن تعود خدمة `SmartphoneStoreBackend` تلقائيًا وأن يكون health = UP.

## ملاحظات مهمة

- لا تفتح منفذ PostgreSQL أو 8080 للإنترنت.
- هذه النسخة لا تعتمد على ربط الهاتف أو كاميرا الهاتف.
- المثبت قد يكون غير موقع رقميًا، لذلك قد يظهر Windows SmartScreen؛ تحقق من SHA-256 للحزمة قبل التثبيت.
- لا تحذف `C:\ProgramData\SmartphoneStore` لأنه يحتوي بيانات التشغيل والنسخ الاحتياطية.
