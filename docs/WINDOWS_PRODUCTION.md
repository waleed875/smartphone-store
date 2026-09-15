# تشغيل Smartphone Store على Windows

هذه المرحلة تجهز تشغيل الـbackend محليًا على جهاز المتجر. لا تعتبر `Setup.exe` مكتملًا، ولا تختبر الوصول البعيد أو أجهزة الباركود فعليًا.

## المتطلبات

- Windows 10/11 حديث.
- Java 21 على `PATH`.
- PostgreSQL محلي مع أدوات `psql`, `pg_dump`, `pg_restore`.
- قاعدة `smartphone_store` ومستخدم قاعدة بيانات مخصص.
- ملف JAR مبني من CI أو `mvn verify/package`.
- نسخة WinSW موثوقة ومراجعة لتشغيل Java كخدمة Windows. لا يوجد WinSW binary داخل المستودع.

## حدود الشبكة

- production profile يثبت Spring Boot على `127.0.0.1`.
- PostgreSQL يجب أن يبقى على loopback/local only.
- لا تفتح منفذ PostgreSQL في Windows Firewall أو الراوتر.
- الوصول من الهاتف عبر Tailscale/HTTPS لم يجهز بعد في هذه المرحلة؛ لا تغيّر `server.address` إلى `0.0.0.0` كحل بديل.

## 1. التهيئة الأولى

افتح PowerShell كمسؤول وشغّل:

```powershell
.\scripts\windows\Initialize-Production.ps1 -JarPath .\backend\target\smartphone-store-backend-0.2.0-SNAPSHOT.jar
```

السكريبت:

- ينسخ الـJAR إلى `C:\ProgramData\SmartphoneStore\app.jar`.
- ينشئ مجلدات logs/backups/secrets/scripts.
- يطلب كلمة مرور PostgreSQL دون طباعتها.
- يكتب سر قاعدة البيانات فقط إلى `secrets\DB_PASSWORD` ويقيد ACL إلى SYSTEM وAdministrators.
- يطلب كلمة مرور OWNER للتهيئة الأولى ويستخدمها في ذاكرة العملية المؤقتة فقط؛ لا يكتبها إلى القرص.
- يشغل التطبيق مؤقتًا ويتحقق من `/actuator/health` ثم يوقفه.

لا يحتوي `application.yml` على كلمة مرور قاعدة بيانات افتراضية بعد الآن. production profile يتطلب `DB_PASSWORD` فعليًا.

## 2. خدمة Windows

نزّل WinSW من مصدره الرسمي وراجع checksum/release بنفسك، ثم:

```powershell
.\scripts\windows\Install-Service.ps1 -WinSwPath C:\Path\To\WinSW-x64.exe
```

السكريبت لا يضع كلمة المرور في XML. الخدمة تقرأ `DB_PASSWORD` من Spring Boot `configtree:` داخل المجلد المحمي.

## 3. فحص الجاهزية

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-ProductionReadiness.ps1
```

يفحص Java 21، ملفات التطبيق والسر، أدوات PostgreSQL، الاتصال بقاعدة البيانات، وحالة الخدمة/health إن كانت الخدمة مثبتة.

## 4. نسخة احتياطية يدوية

```powershell
C:\ProgramData\SmartphoneStore\scripts\Backup-Database.ps1
```

النسخة بصيغة PostgreSQL custom format، ويولد بجانبها SHA-256. الحذف التلقائي الافتراضي للنسخ الأقدم من 30 يومًا.

## 5. نسخة احتياطية يومية

```powershell
C:\ProgramData\SmartphoneStore\scripts\Install-BackupTask.ps1
```

ينشئ Scheduled Task يعمل كـSYSTEM يوميًا تقريبًا الساعة 02:00. يمكن تغيير الوقت عبر `-DailyAt`.

## 6. الاستعادة

```powershell
C:\ProgramData\SmartphoneStore\scripts\Restore-Database.ps1 -BackupPath C:\ProgramData\SmartphoneStore\backups\smartphone-store-YYYYMMDD-HHMMSS.dump
```

- يتحقق من SHA-256 إن وجد.
- يطلب كتابة `RESTORE` حرفيًا.
- ينشئ نسخة احتياطية قبل الاستعادة افتراضيًا.
- يوقف backend service إن كانت تعمل.
- يستخدم `pg_restore --clean --if-exists --single-transaction`.
- لا يعيد تشغيل الخدمة عند فشل الاستعادة، حتى يمكن فحص قاعدة البيانات أولًا.

## ما لم يتم التحقق منه بعد

- تنفيذ هذه السكربتات على جهاز Windows حقيقي خارج GitHub runner.
- تثبيت WinSW فعليًا وتشغيل الخدمة عدة أيام.
- فشل كهرباء/إعادة تشغيل أثناء الكتابة.
- restore drill على نسخة من بيانات متجر حقيقية.
- installer/Setup.exe موقع رقميًا.
- Windows Firewall hardening النهائي.
- Tailscale + HTTPS + هاتف فعلي.
- قارئ USB وكاميرا هاتف فعليان.

لا يعتبر الإصدار جاهزًا للنشر التشغيلي قبل هذه الاختبارات.
