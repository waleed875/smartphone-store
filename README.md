# Smartphone Store 1.2.1

نظام محلي عربي RTL لإدارة متجر الهواتف الذكية وملحقاتها، مبني على Spring Boot + PostgreSQL + React + Electron.

## التشغيل الكامل على Windows من VS Code

المتطلبات: Docker Desktop، Java 21، Maven 3.9+، Node.js 24.

بعد فتح مجلد المشروع في VS Code، شغّل الملف الموجود في جذر المشروع:

```text
START-PROJECT.cmd
```

في أول تشغيل سيطلب منك كلمة مرور لحساب المدير المحلي `admin`، ثم يحفظها في ملف محلي باسم `.env.dev.local` وهو مستثنى من Git.

الملف يقوم تلقائيًا بـ:

- تشغيل PostgreSQL 18 عبر `compose.dev.yml`.
- انتظار جاهزية قاعدة البيانات.
- تثبيت حزم React وElectron في أول تشغيل عند الحاجة.
- تشغيل Spring Boot على `http://127.0.0.1:8080`.
- تشغيل React/Vite على `http://127.0.0.1:5173`.
- تشغيل تطبيق Electron وربطه بالواجهة المحلية.

لتشغيل نسخة المتصفح فقط بدون Electron:

```text
START-PROJECT.cmd web
```

لإيقاف الخدمات التي بدأها الملف مع إبقاء بيانات PostgreSQL محفوظة:

```text
START-PROJECT.cmd stop
```

## الوظائف المنفذة

- المنتجات والنسخ وSKU والباركود والمخازن والمخزون.
- تتبع IMEI/Serial عالميًا مع تكلفة فعلية لكل جهاز متسلسل.
- الموردون، مسودات الشراء، الاستلام، دفعات الموردين ومرتجعات الشراء.
- العملاء، نقطة البيع، الدفعات الآجلة والتحصيلات ومرتجعات المبيعات.
- الصندوق، المصروفات، القيود المحاسبية والتقارير الأساسية.
- الضمان والصيانة المرتبطان بالفاتورة وIMEI/Serial، مع سجل حالات append-only.
- المستخدمون والأدوار والصلاحيات، Audit، حماية تسجيل الدخول وSecurity Headers.
- نسخ احتياطي/استعادة وإعداد Windows Service.

## البناء والتحقق

المتطلبات للتطوير: Java 21، Maven 3.9+، Node.js 24، PostgreSQL 18.

```powershell
cd frontend
npm install
npm run build
cd ../backend
mvn verify
```

GitHub Actions يبني الواجهة والخادم، يشغل اختبارات PostgreSQL، يتحقق من production profile وPowerShell، ويبني NSIS x64 لواجهة Electron على Windows.

## التشغيل المحلي بدون سيرفر خارجي

الإصدار يعمل على **نفس جهاز Windows الخاص بالمتجر** دون رفع البيانات إلى الإنترنت. بناء النسخة يتم على جهاز المطور أو GitHub Actions؛ أما جهاز العميل فلا يحتاج Node.js أو Maven أو Docker لتشغيل نسخة الإنتاج، لكنه **يحتاج حاليًا PostgreSQL 18 المحلي (Java 21 مضمّن داخل حزمة الإصدار)**.

بعد فك حزمة Windows الكاملة، اضغط بزر الفأرة الأيمن على `INSTALL-LOCAL.cmd` واختر **Run as administrator**؛ تُفحص المتطلبات ويُجهّز PostgreSQL المحلي ويُثبّت الخادم كخدمة Windows مع النسخ الاحتياطي وواجهة Electron. بعد التثبيت يكفي فتح اختصار **Smartphone Store**. لا يكفي تثبيت `Desktop-Setup.exe` وحده.

لنقل قاعدة بيانات المتجر من PostgreSQL على سيرفر قديم إلى الجهاز المحلي، راجع [دليل النقل الآمن](docs/MIGRATE_POSTGRES_LOCAL.md). تشغيل النقل دون `-Import` ينشئ نسخة احتياطية فقط. يتطلب الاستيراد تأكيدين ويحافظ على نسخة من الوجهة ويتحقق من المجاميع المحاسبية.

**تحسين مستقبلي محتمل:** SQLite مع حزمة تشغيل مكتبية أخف، لكنه ليس خيارًا جاهزًا حاليًا؛ يلزم نقل كل مخطط SQL والقيود والاختبارات والتأكد من عدم فقدان أي سجل مالي، ولا يكفي تبديل برنامج تشغيل قاعدة البيانات.

## إصدار Windows 1.2.1

Workflow `Build Windows release` ينتج:

- `SmartphoneStore-1.2.1-Windows-x64.zip`: حزمة الخادم والسكربتات وWinSW والمثبت والتوثيق.
- `SmartphoneStore-Desktop-1.2.1-Setup.exe`: مثبت واجهة Electron x64.
- `SHA256SUMS-release.txt`: بصمات الملفات.

لبناء نسخة العميل محليًا عندما لا تتوفر GitHub Actions:

```powershell
.\scripts\windows\Build-ClientRelease.ps1
```

على جهاز العميل الجديد، فك ZIP ثم افتح PowerShell كمسؤول. جهّز قاعدة PostgreSQL أولًا ثم ثبّت النظام:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\Prepare-ClientDatabase.ps1
.\scripts\Install-Release.ps1
```

اتبع `docs/CLIENT_INSTALL_TODAY.md` خطوة بخطوة.

للترقية من تثبيت قائم:

```powershell
.\scripts\Update-Release.ps1
```

اقرأ `docs/WINDOWS_PRODUCTION.md` و`docs/SECURITY_RELEASE_GATE.md` قبل الاستخدام الفعلي.

## ملاحظات الإنتاج

قاعدة PostgreSQL وخادم Spring يبقيان على localhost فقط ولا يُفتحان للإنترنت. هذه النسخة لا تعتمد على ربط الهاتف. المثبت الحالي قد يكون غير موقّع Authenticode، لذلك قد يعرض Windows SmartScreen تحذيرًا؛ تحقق من SHA-256 قبل التثبيت.

لا ترسل كلمات مرور قاعدة البيانات أو Tokens إلى المستودع أو المحادثات.
