# تشغيل Smartphone Store 1.2.1 على Windows

الإصدار مخصص لتشغيل المتجر محليًا على Windows: Electron -> Spring Boot Windows Service -> PostgreSQL محلي.

## المتطلبات

- Windows 10/11 x64.
- Java 21 مضمّن في حزمة الإصدار؛ لا يتطلب التثبيت على PATH.
- PostgreSQL 18 محليًا، مع psql وpg_dump وpg_restore.
- حزمة SmartphoneStore-1.2.1-Windows-x64.zip كاملة.

Spring Boot وPostgreSQL يجب أن يبقيا على loopback. لا تفتح المنفذين 8080 أو 5432 للإنترنت.

## تثبيت جهاز جديد

افتح PowerShell كمسؤول من جذر الحزمة:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\Prepare-ClientDatabase.ps1
.\scripts\Install-Release.ps1
```

Prepare-ClientDatabase ينشئ/يضبط مستخدم `smartphone_store` وقاعدة `smartphone_store` على PostgreSQL المحلي.

Install-Release يقوم بـ:
- تهيئة app.jar وتشغيل Flyway.
- حفظ DB_PASSWORD في `C:\ProgramData\SmartphoneStore\secrets` مع ACL مقيد.
- تثبيت `SmartphoneStoreBackend` كخدمة Windows Automatic.
- تثبيت مهمة `SmartphoneStore-DailyBackup`.
- إنشاء أول Backup والتحقق منه.
- تشغيل فحص Production readiness.
- تشغيل مثبت Electron.

## فحص بعد التثبيت

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1
```

قبل إعادة التشغيل:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1 -PrepareRestart
```

بعد إعادة تشغيل Windows:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Test-FieldValidation.ps1 -VerifyAfterRestart
```

## النسخ الاحتياطي

نسخة يدوية:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Backup-Database.ps1
```

النسخ تحفظ في `C:\ProgramData\SmartphoneStore\backups` بصيغة PostgreSQL custom format وبجانبها SHA-256.

## الاستعادة

نفذ الاستعادة على نسخة اختبارية أولًا متى كان ذلك ممكنًا:

```powershell
C:\ProgramData\SmartphoneStore\scripts\Restore-Database.ps1 -BackupPath C:\ProgramData\SmartphoneStore\backups\smartphone-store-YYYYMMDD-HHMMSS.dump
```

## الترقية

استخدم حزمة إصدار أحدث وشغّل كمسؤول:

```powershell
.\scripts\Update-Release.ps1
```

الترقية تأخذ Backup قبل استبدال JAR وتحافظ على نسخة rollback من الخادم السابق.

## حدود نسخة العميل

- لا يوجد ربط هاتف أو كاميرا هاتف.
- قارئ الباركود المدعوم في التشغيل هو USB keyboard-wedge/الإدخال اليدوي.
- إذا لم يكن المثبت موقعًا رقميًا فقد يظهر SmartScreen؛ تحقق من SHA-256.
- لا تحذف مجلد `C:\ProgramData\SmartphoneStore` عند صيانة واجهة Electron لأنه يحتوي بيانات التشغيل والنسخ الاحتياطية.
