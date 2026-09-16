import { useState } from 'react'
import { AppShell, type View } from './layouts/AppShell'
import type { UserProfile } from './features/auth/types'

const previewUser: UserProfile = {
  id: 'preview-owner',
  username: 'preview',
  displayName: 'عرض تجريبي',
  roles: ['OWNER'],
  permissions: [
    'USER_MANAGE','ROLE_VIEW','SALE_CREATE','SALE_VIEW','SALE_RETURN','CUSTOMER_VIEW','CUSTOMER_MANAGE',
    'WARRANTY_VIEW','WARRANTY_MANAGE','CASH_SESSION','CASH_MANAGE','EXPENSE_CREATE',
    'ACCOUNTING_VIEW','REPORT_VIEW','REPORT_PROFIT_VIEW','PRODUCT_VIEW','PRODUCT_CREATE',
    'PRODUCT_EDIT','PRODUCT_VIEW_COST','INVENTORY_VIEW','INVENTORY_OPENING','SUPPLIER_VIEW',
    'SUPPLIER_MANAGE','PURCHASE_VIEW','PURCHASE_CREATE','PURCHASE_APPROVE',
  ],
}

const copy: Record<View, { title: string; description: string; stats: [string, string][] }> = {
  home: { title: 'لوحة التحكم', description: 'نظرة سريعة على أداء المتجر اليوم.', stats: [['مبيعات اليوم','4,850'],['صافي الربح','820'],['عدد الفواتير','37'],['المخزون المنخفض','6']] },
  pos: { title: 'نقطة البيع', description: 'بيع سريع بالبحث أو الباركود مع دعم IMEI/Serial.', stats: [['إجمالي الفاتورة','950'],['عدد الأصناف','2'],['المدفوع','950'],['المتبقي','0']] },
  sales: { title: 'المبيعات', description: 'متابعة الفواتير وحالات الدفع والمرتجعات.', stats: [['اليوم','37 فاتورة'],['نقدي','2,900'],['بطاقة','1,450'],['آجل','500']] },
  customers: { title: 'العملاء', description: 'بيانات العملاء والأرصدة والتحصيلات.', stats: [['العملاء','284'],['مدينون','18'],['إجمالي الذمم','3,200'],['تحصيل اليوم','640']] },
  warranty: { title: 'الضمان والصيانة', description: 'متابعة الأجهزة المباعة وحالات الضمان والصيانة.', stats: [['ضمان نشط','126'],['حالات مفتوحة','5'],['قيد الصيانة','3'],['أغلقت اليوم','2']] },
  products: { title: 'المنتجات', description: 'إدارة الهواتف والملحقات والنسخ والأسعار والباركود.', stats: [['المنتجات','412'],['النسخ','695'],['العلامات','24'],['الفئات','31']] },
  inventory: { title: 'المخزون', description: 'الأرصدة الحالية وقيمة المخزون والتنبيهات.', stats: [['قيمة المخزون','86,400'],['أجهزة متاحة','143'],['ملحقات','1,284'],['منخفض','6']] },
  serials: { title: 'IMEI / Serial', description: 'تتبع كل جهاز متسلسل بصورة مستقلة.', stats: [['متاح','143'],['مباع','528'],['صيانة','3'],['مرتجع','4']] },
  movements: { title: 'حركات المخزون', description: 'سجل كامل لكل إدخال وإخراج وتعديل.', stats: [['اليوم','63 حركة'],['مبيعات','37'],['مشتريات','18'],['تعديلات','8']] },
  masters: { title: 'البيانات الأساسية', description: 'العلامات التجارية والفئات والمخازن وإعدادات الكتالوج.', stats: [['العلامات','24'],['الفئات','31'],['المخازن','1'],['طرق الدفع','5']] },
  suppliers: { title: 'الموردون', description: 'بيانات الموردين والأرصدة والمدفوعات.', stats: [['الموردون','36'],['لهم أرصدة','11'],['إجمالي المستحق','8,600'],['دفعات الشهر','12,400']] },
  'purchase-drafts': { title: 'المشتريات', description: 'مسودات الشراء والاستلام وربط الأجهزة بالـIMEI.', stats: [['هذا الشهر','41'],['قيد الاستلام','4'],['مستلمة','37'],['القيمة','32,800']] },
  cash: { title: 'الصندوق', description: 'جلسات الصندوق والحركات والفرق عند الإغلاق.', stats: [['الرصيد المتوقع','3,000'],['الرصيد الفعلي','2,980'],['الفرق','-20'],['الجلسة','مفتوحة']] },
  expenses: { title: 'المصروفات', description: 'تسجيل المصروفات وتصنيفها وربطها بالحسابات.', stats: [['اليوم','320'],['هذا الشهر','4,850'],['أكبر فئة','إيجار'],['عدد العمليات','19']] },
  accounting: { title: 'المحاسبة', description: 'قيود مزدوجة ودليل حسابات وأرصدة مالية.', stats: [['قيود اليوم','44'],['مدين','12,550'],['دائن','12,550'],['الحالة','متوازن']] },
  reports: { title: 'التقارير', description: 'مبيعات وربح ومخزون وذمم وتقارير تشغيلية.', stats: [['المبيعات','4,850'],['مجمل الربح','1,140'],['المصروفات','320'],['صافي الربح','820']] },
  admin: { title: 'المستخدمون والصلاحيات', description: 'إدارة حسابات الموظفين والأدوار والصلاحيات من واجهة واحدة.', stats: [['المستخدمون','8'],['الحسابات النشطة','7'],['الأدوار','6'],['الصلاحيات','33']] },
}

const rows: Record<View, [string, string, string, string][]> = {
  home: [['S26-001257','بيع مكتمل','iPhone 17 Pro','950'],['S26-001256','بيع مكتمل','Galaxy S26','780'],['P26-000118','استلام شراء','USB-C Charger','420']],
  pos: [['iPhone 17 Pro','256GB / Black','IMEI …1234','930'],['شاحن USB-C','كمية 1','BAR-88921','20']],
  sales: [['S26-001257','مكتملة','عميل نقدي','950'],['S26-001256','مدفوعة جزئيًا','أحمد خالد','780'],['S26-001255','مكتملة','سارة علي','1,120']],
  customers: [['أحمد خالد','رصيد مستحق','0770 000 0000','500'],['سارة علي','نشط','0780 000 0000','0'],['عميل نقدي','افتراضي','—','0']],
  warranty: [['iPhone 17 Pro','نشط','S26-001257','2027-09-15'],['Galaxy S26','قيد الصيانة','S26-001231','CASE-0041'],['Pixel Pro','مغلق','S26-001112','CASE-0038']],
  products: [['iPhone 17 Pro','هاتف / Serialized','SKU-IP17P','950'],['Galaxy S26 Ultra','هاتف / Serialized','SKU-GS26U','880'],['USB-C Charger','ملحق / Quantity','SKU-CH20','20']],
  inventory: [['iPhone 17 Pro 256GB','متوفر','المخزن الرئيسي','12'],['Galaxy S26 Ultra','متوفر','المخزن الرئيسي','8'],['USB-C Charger','مخزون منخفض','المخزن الرئيسي','4']],
  serials: [['iPhone 17 Pro','AVAILABLE','IMEI …1234','850'],['Galaxy S26 Ultra','SOLD','IMEI …8821','760'],['Pixel Pro','IN_REPAIR','SERIAL PX-992','690']],
  movements: [['SALE','S26-001257','iPhone 17 Pro','-1'],['PURCHASE','P26-000118','USB-C Charger','+20'],['ADJUSTMENT_OUT','ADJ-0009','Screen Protector','-2']],
  masters: [['Apple','علامة تجارية','نشط','24 منتج'],['هواتف','فئة','نشط','128 منتج'],['المخزن الرئيسي','مخزن','نشط','1 فرع']],
  suppliers: [['شركة النور','نشط','SUP-0012','3,200'],['تقنية المستقبل','نشط','SUP-0018','5,400'],['مورد محلي','مسدد','SUP-0024','0']],
  'purchase-drafts': [['P26-000121','مسودة','شركة النور','2,450'],['P26-000120','بانتظار الاستلام','تقنية المستقبل','1,840'],['P26-000119','مستلمة','مورد محلي','760']],
  cash: [['بيع نقدي','S26-001257','داخل','950'],['مصروف نقل','EXP-0018','خارج','45'],['تحصيل عميل','CP-0034','داخل','200']],
  expenses: [['إيجار','معتمد','EXP-0017','1,200'],['كهرباء','معتمد','EXP-0018','180'],['نقل','معتمد','EXP-0019','45']],
  accounting: [['JE-00421','متوازن','مبيعات نقدية','950'],['JE-00420','متوازن','تكلفة بضاعة مباعة','850'],['JE-00419','متوازن','مصروف نقل','45']],
  reports: [['مبيعات اليوم','جاهز','16/09/2026','4,850'],['تقييم المخزون','جاهز','16/09/2026','86,400'],['الذمم المدينة','جاهز','16/09/2026','3,200']],
  admin: [['admin','صاحب المتجر / نشط','OWNER','كل الصلاحيات'],['cashier1','كاشير / نشط','CASHIER','بيع ومخزون'],['accountant','محاسب / نشط','ACCOUNTANT','محاسبة وتقارير']],
}

export function PreviewApp() {
  const [view, setView] = useState<View>('home')
  return <AppShell user={previewUser} onLogout={() => setView('home')} view={view} onView={setView}>
    <PreviewSurface view={view} />
  </AppShell>
}

function PreviewSurface({ view }: { view: View }) {
  const meta = copy[view]
  return <>
    <div className="page-heading">
      <div><p className="eyebrow">معاينة GitHub Pages · بيانات تجريبية</p><h1>{meta.title}</h1><p>{meta.description}</p></div>
      <span className="pill">وضع العرض فقط</span>
    </div>
    <section className="stats-grid">
      {meta.stats.map(([label,value], index) => <article className={`stat-card${index === 0 ? ' accent' : ''}`} key={label}><span>{label}</span><strong>{value}</strong><small>بيانات للمعاينة</small></article>)}
    </section>
    <section className="panel">
      <div className="search-row"><input aria-label="بحث تجريبي" placeholder="ابحث بالاسم أو الرقم أو الباركود…" /><button className="primary">بحث</button></div>
      <div className="table-scroll"><table><thead><tr><th>العنصر</th><th>الحالة / النوع</th><th>المرجع</th><th>القيمة</th></tr></thead><tbody>
        {rows[view].map(([a,b,c,d]) => <tr key={`${a}-${c}`}><td><strong>{a}</strong><small>سجل تجريبي</small></td><td><span className="pill muted">{b}</span></td><td><bdi>{c}</bdi></td><td><strong><bdi>{d}</bdi></strong></td></tr>)}
      </tbody></table></div>
    </section>
  </>
}
