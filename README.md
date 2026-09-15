# نظام متجر الهواتف - v0.2

**نسخة تطوير: المنتجات والمخزون. ليست جاهزة بعد للاعتماد المحاسبي الفعلي.**

أضيفت واجهات عربية للمنتجات والنسخ والباركود والمخازن و IMEI، مع رصيد افتتاحي وحركات مخزون وقيد متوازن.

لم يتم إنشاء مستودع GitHub أو رفع الملفات من هذه الجلسة. سكربت الرفع ينشئ مستودعًا خاصًا جديدًا من جهازك بعد مراجعتك وتأكيدك.

## الرفع على GitHub

بعد تثبيت Git و GitHub CLI، افتح PowerShell في مجلد المشروع:

```powershell
gh auth login
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Publish-GitHub.ps1
```

اقرأ `docs/GITHUB_SETUP.md` للتفاصيل. لا ترسل كلمات المرور أو Tokens في المحادثة.

## تشغيل التطوير

Java 21 + Maven 3.9+ + Node.js 24 + PostgreSQL 18.

```powershell
docker compose -f compose.dev.yml up -d
$env:DB_URL="jdbc:postgresql://127.0.0.1:5432/smartphone_store"
$env:DB_USERNAME="smartphone_store"
$env:DB_PASSWORD="smartphone_store"
$env:APP_BOOTSTRAP_ADMIN_PASSWORD="REPLACE-WITH-YOUR-STRONG-LOCAL-PASSWORD"
cd backend
mvn spring-boot:run
```

كلمة مرور قاعدة البيانات الأعلاه للتطوير المحلي فقط. لا تستخدها في بيئة فعلية. عند أول تشغيل ينشأ المستخدم `admin` بكلمة المرور التي تحددها.

في نافذة أخرى:

```powershell
cd frontend
npm install
npm run dev
```

افتح `http://127.0.0.1:5173`.

```powershell
cd desktop
npm install
npm run start:dev
```

## بناء ملف JAR يتضمن الواجهة

```powershell
cd frontend
npm install
npm run build
cd ../backend
mvn verify
java -jar target/smartphone-store-backend-0.2.0-SNAPSHOT.jar
```

يحتاج التشغيل إلى قاعدة بيانات وإعدادات البيئة السابقة. افتح `http://127.0.0.1:8080`.

لا يوجد مثبت Windows كامل حتى الآن. مسح الكاميرا متاح في الكود، لكن اختبار الهاتف وتهيئة HTTPS للدخول البعيد لم يتما بعد.

## الاختبارات

نجح 26 فحصًا محليًا لقواعد العمل. لم يجر بناء Maven/npm الكامل أو تشغيل PostgreSQL في بيئة الإعداد. التفاصيل في `docs/TESTING.md`.

- `docs/PHASE_2.md`: حدود التنفيذ والقيود.
- `docs/API_PHASE_2.md`: واجهات API.
- `docs/GITHUB_SETUP.md`: الرفع والبناء على GitHub.
