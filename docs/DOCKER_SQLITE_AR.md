# تشغيل Smartphone Store داخل Docker

**حالتان منفصلتان:** المتجر الكامل لا يزال PostgreSQL. مختبر SQLite مستقل،
لا يفتح واجهة المتجر ولا يقبل بيانات عملاء للإنتاج. لا توجد قاعدة تحليلات مستقلة.
لا تستخدم رابط JDBC لـ SQLite مع الخادم الحالي، لأن تحويل المخطط والخدمات لم يكتمل.

## 1. تجربة SQLite دون PostgreSQL

بعد تثبيت Docker مع Compose v2، ومن جذر المشروع:

```powershell
docker compose -f compose.sqlite.yml run --build --rm sqlite-lab
docker compose -f compose.sqlite.yml run --rm sqlite-lab python docker_demo.py --create /data/demo.sqlite3
docker compose -f compose.sqlite.yml run --rm sqlite-lab python docker_demo.py --verify /data/demo.sqlite3
```

الأمر الأول يشغّل اختبارات SQLite. الثاني ينشئ قاعدة تجريبية دائمة تحتوي
عمليات بيع ومرتجع ومخزون وقيود من النموذج المعزول؛ الثالث يفحصها في حاوية
جديدة. الأرقام اصطناعية وليست بيانات المتجر. تمنع الأداة الكتابة فوق قاعدة
موجودة. الملف في Volume باسم `smartphone-store-sqlite-lab_sqlite_data`.
لا توجد خدمة ويب في المختبر، ولا اتصال بشبكة أو PostgreSQL أثناء التنفيذ.
يمكن تشغيل أدوات typed_stage وcatalog_inventory_projection داخل هذه الصورة
باستخدام ملفات فحص منسوخة إلى الـVolume على جهاز ترحيل مخصص.

## 2. تشغيل المتجر الكامل الآن (PostgreSQL مؤقتًا)

هذه بيئة محلية منفصلة عن أي قاعدة Windows موجودة وعن compose.dev.yml.
أنشئ ملف `.env` خاصًا بالمشروع ولا ترفعه إلى GitHub:

```dotenv
STORE_DB_PASSWORD=replace-with-unique-long-password
STORE_ADMIN_PASSWORD=replace-with-another-unique-long-password
STORE_HTTP_PORT=8080
```

استبدل القيم بكلمات مرور قوية مختلفة. ثم:

```powershell
docker compose -f compose.docker.yml up -d --build --wait
docker compose -f compose.docker.yml ps
docker compose -f compose.docker.yml logs --tail=100 app
```

افتح http://127.0.0.1:8080 وسجل الدخول باسم admin وكلمة مرور المدير
عند إنشاء قاعدة جديدة. إذا كان المنفذ مستخدمًا اختر 8081 في .env.
لا يُنشر منفذ PostgreSQL على المضيف. هذا إعداد محلي للتجربة وليس اعتمادًا
للإنتاج أو وصولًا عن بعد. تغيير كلمة المرور في .env بعد إنشاء البيانات
لا يغير تلقائيًا كلمة المرور داخل PostgreSQL أو حساب المدير.

لإيقاف البيئة مع الحفاظ على الـVolumes:

```powershell
docker compose -f compose.docker.yml down
```

لا تستخدم `down -v` ولا تحذف الـVolumes؛ سيؤدي ذلك إلى فقد البيانات.
حذف الحاويات العادية لا يحذف الـVolume. يلزم نسخ احتياطي مستقل دائمًا.

## 3. بوابة التحويل

ملف SQLite التجريبي ليس بديلًا عن قاعدة التطبيق. ما زال مطلوبًا مخطط
تشغيلي كامل وتحويل خدمات Java وFlyway والمعاملات والأقفال وتسلسل الفواتير،
ثم اختبارات التوافق والمطابقة والنسخ الاحتياطي والاستعادة. الهدف النهائي
حاوية تطبيق واحدة وVolume محلي لـ SQLite دون PostgreSQL، لكنه ليس متاحًا
للتشغيل الحقيقي بعد. مسار Docker التجريبي لا يغيّر قواعد بيانات المتجر.
