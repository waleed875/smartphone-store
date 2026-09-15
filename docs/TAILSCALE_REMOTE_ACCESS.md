# الوصول الآمن من الهاتف عبر Tailscale HTTPS

هذه المرحلة تستخدم **Tailscale Serve** كـ HTTPS reverse proxy أمام الخادم المحلي. يبقى Spring Boot مربوطًا بـ `127.0.0.1:8080` وتبقى PostgreSQL محلية فقط. لا نستخدم Tailscale Funnel لأن Funnel يجعل الخدمة متاحة من الإنترنت العام.

## البنية

```text
هاتف عليه Tailscale
        |
        | HTTPS / WireGuard داخل tailnet
        v
https://store-pc.<tailnet>.ts.net
        |
        | Tailscale Serve
        v
http://127.0.0.1:8080
        |
        v
PostgreSQL 127.0.0.1:5432
```

الواجهة والـAPI يعملان من نفس أصل HTTPS، لذلك لا يلزم فتح CORS لهاتف أو نطاق خارجي.

## المتطلبات

1. ثبّت Tailscale على كمبيوتر المتجر والهاتف وسجّل الجهازين في نفس الـtailnet.
2. فعّل MagicDNS وHTTPS Certificates في إعدادات DNS للـtailnet.
3. اختر اسم جهاز غير حساس قبل إصدار شهادة HTTPS. أسماء شهادات `*.ts.net` تظهر في سجلات الشهادات العامة.
4. ثبّت خدمة Smartphone Store وشغّل `Test-ProductionReadiness.ps1` أولًا.
5. لا تفتح المنفذ `5432` في الراوتر أو Windows Firewall ولا تغيّر `server.address` عن `127.0.0.1`.

## التفعيل

افتح PowerShell كمسؤول من مجلد المشروع/السكربتات وشغّل:

```powershell
.\scripts\windows\Enable-TailscaleHttps.ps1
```

السكربت:
- يتأكد أن backend المحلي `UP`.
- يرفض المتابعة إذا كان منفذ Spring يستمع خارج loopback.
- يتأكد أن Tailscale متصل وله MagicDNS name.
- ينفذ Serve في الخلفية على HTTPS ويعكسه إلى `http://127.0.0.1:8080`.
- يطبع رابط الهاتف النهائي مثل `https://store-pc.example.ts.net`.
- يتحقق من health عبر HTTPS.

Serve يعمل في الخلفية ويستأنف بعد إعادة التشغيل عند استخدام `--bg` وفق سلوك Tailscale الحالي.

## فحص الأمان

بعد التفعيل شغّل:

```powershell
.\scripts\windows\Test-TailscaleAccess.ps1
```

الفحص يفشل إذا:
- Spring أو PostgreSQL يستمعان على عنوان غير loopback.
- Tailscale غير متصل.
- Serve لا يشير إلى backend المحلي.
- رابط HTTPS لا يصل إلى health endpoint.

إذا ظهر أن PostgreSQL يستمع على `0.0.0.0` أو `::`، عدّل `listen_addresses` في `postgresql.conf` إلى `localhost` ثم أعد تشغيل PostgreSQL واختبر من جديد.

## تقييد الوصول في tailnet

يفضل تطبيق أقل صلاحية بدل السماح لكل أجهزة الـtailnet. مثال حديث باستخدام Tailscale Grants:

```json
{
  "groups": {
    "group:store-mobile": ["owner@example.com"]
  },
  "tagOwners": {
    "tag:smartphone-store": ["autogroup:admin"]
  },
  "grants": [
    {
      "src": ["group:store-mobile"],
      "dst": ["tag:smartphone-store"],
      "ip": ["tcp:443"]
    }
  ]
}
```

استبدل البريد بالقيمة الحقيقية وامنح كمبيوتر المتجر tag المناسب. تذكّر أن Grants تراكمية؛ وجود قاعدة أوسع مثل allow-all قد يبقي الوصول مفتوحًا لأجهزة أخرى، لذلك راجع policy كاملة قبل الاعتماد على هذا المثال.

## عنوان العميل وRate Limiting

Tailscale Serve يرسل عنوان المصدر في `X-Forwarded-For`. التطبيق يثق بهذا الهيدر فقط عندما يكون الاتصال المباشر إلى Spring من loopback. الاتصالات غير المحلية لا تستطيع فرض قيمة الهيدر على التطبيق، بينما كل هاتف يحتفظ بنطاق حظر منفصل في حماية تسجيل الدخول.

## التعطيل

```powershell
.\scripts\windows\Disable-TailscaleHttps.ps1
```

هذا يعطل HTTPS Serve على المنفذ المحدد ولا يعمل `serve reset`، لذلك لا يمس إعدادات Tailscale الأخرى.

## اختبار هاتف فعلي قبل الإنتاج

CI لا يستطيع إثبات عمل هاتف أو شبكة Tailscale فعلية. يجب تنفيذ هذه الاختبارات يدويًا:

1. أوقف Wi-Fi في الهاتف واستخدم شبكة الجوال مع Tailscale متصلًا.
2. افتح رابط `https://...ts.net` وسجّل الدخول.
3. تأكد أن الكاميرا تعمل في قارئ الباركود/IMEI؛ HTTPS يجعل الصفحة Secure Context.
4. اختبر البحث، إضافة صنف، واختيار IMEI بدون ترحيل عملية مالية غير مقصودة.
5. اقفل شاشة الهاتف ثم افتحها وتأكد من استعادة التطبيق والجلسة كما هو متوقع.
6. أعد تشغيل كمبيوتر المتجر وتأكد من عودة Windows service وTailscale Serve ثم أعد `Test-TailscaleAccess.ps1`.
7. من جهاز غير مصرح له في policy، تأكد أن الاتصال على 443 مرفوض.

لا تعتبر الوصول البعيد Production-ready قبل نجاح اختبار الهاتف الفعلي وخطة الوصول في الـtailnet.
