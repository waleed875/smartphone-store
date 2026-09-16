import { useState } from 'react'
import { AppShell, type View } from './layouts/AppShell'
import type { UserProfile } from './features/auth/types'

const previewUser: UserProfile = {
  id: 'preview-owner', username: 'preview', displayName: 'عرض تجريبي', roles: ['OWNER'],
  permissions: ['USER_MANAGE','ROLE_VIEW','SETTINGS_MANAGE','REMOTE_ACCESS','SALE_CREATE','SALE_VIEW','SALE_RETURN','CUSTOMER_VIEW','CUSTOMER_MANAGE','WARRANTY_VIEW','WARRANTY_MANAGE','CASH_SESSION','CASH_MANAGE','EXPENSE_CREATE','ACCOUNTING_VIEW','REPORT_VIEW','REPORT_PROFIT_VIEW','PRODUCT_VIEW','PRODUCT_CREATE','PRODUCT_EDIT','PRODUCT_VIEW_COST','INVENTORY_VIEW','INVENTORY_OPENING','SUPPLIER_VIEW','SUPPLIER_MANAGE','PURCHASE_VIEW','PURCHASE_CREATE','PURCHASE_APPROVE'],
}
const copy: Record<View,{title:string;description:string;stats:[string,string][]}>={
 home:{title:'لوحة التحكم',description:'نظرة سريعة على أداء المتجر اليوم.',stats:[['مبيعات اليوم','4,850'],['صافي الربح','820'],['عدد الفواتير','37'],['المخزون المنخفض','6']]},
 pos:{title:'نقطة البيع',description:'بيع سريع بالبحث أو الباركود مع دعم IMEI/Serial.',stats:[['إجمالي الفاتورة','950'],['عدد الأصناف','2'],['المدفوع','950'],['المتبقي','0']]},
 sales:{title:'المبيعات',description:'متابعة الفواتير وحالات الدفع والمرتجعات.',stats:[['اليوم','37 فاتورة'],['نقدي','2,900'],['بطاقة','1,450'],['آجل','500']]},
 customers:{title:'العملاء',description:'بيانات العملاء والأرصدة والتحصيلات.',stats:[['العملاء','284'],['مدينون','18'],['إجمالي الذمم','3,200'],['تحصيل اليوم','640']]},
 warranty:{title:'الضمان والصيانة',description:'متابعة الأجهزة المباعة وحالات الضمان والصيانة.',stats:[['ضمان نشط','126'],['حالات مفتوحة','5'],['قيد الصيانة','3'],['أغلقت اليوم','2']]},
 products:{title:'المنتجات',description:'إدارة الهواتف والملحقات والنسخ والأسعار والباركود.',stats:[['المنتجات','412'],['النسخ','695'],['العلامات','24'],['الفئات','31']]},
 inventory:{title:'المخزون',description:'الأرصدة الحالية وقيمة المخزون والتنبيهات.',stats:[['قيمة المخزون','86,400'],['أجهزة متاحة','143'],['ملحقات','1,284'],['منخفض','6']]},
 serials:{title:'IMEI / Serial',description:'تتبع كل جهاز متسلسل بصورة مستقلة.',stats:[['متاح','143'],['مباع','528'],['صيانة','3'],['مرتجع','4']]},
 movements:{title:'حركات المخزون',description:'سجل كامل لكل إدخال وإخراج وتعديل.',stats:[['اليوم','63 حركة'],['مبيعات','37'],['مشتريات','18'],['تعديلات','8']]},
 masters:{title:'البيانات الأساسية',description:'العلامات التجارية والفئات والمخازن وإعدادات الكتالوج.',stats:[['العلامات','24'],['الفئات','31'],['المخازن','1'],['طرق الدفع','5']]},
 suppliers:{title:'الموردون',description:'بيانات الموردين والأرصدة والمدفوعات.',stats:[['الموردون','36'],['لهم أرصدة','11'],['إجمالي المستحق','8,600'],['دفعات الشهر','12,400']]},
 'purchase-drafts':{title:'المشتريات',description:'مسودات الشراء والاستلام وربط الأجهزة بالـIMEI.',stats:[['هذا الشهر','41'],['قيد الاستلام','4'],['مستلمة','37'],['القيمة','32,800']]},
 cash:{title:'الصندوق',description:'جلسات الصندوق والحركات والفرق عند الإغلاق.',stats:[['الرصيد المتوقع','3,000'],['الرصيد الفعلي','2,980'],['الفرق','-20'],['الجلسة','مفتوحة']]},
 expenses:{title:'المصروفات',description:'تسجيل المصروفات وتصنيفها وربطها بالحسابات.',stats:[['اليوم','320'],['هذا الشهر','4,850'],['أكبر فئة','إيجار'],['عدد العمليات','19']]},
 accounting:{title:'المحاسبة',description:'قيود مزدوجة ودليل حسابات وأرصدة مالية.',stats:[['قيود اليوم','44'],['مدين','12,550'],['دائن','12,550'],['الحالة','متوازن']]},
 reports:{title:'التقارير',description:'مبيعات وربح ومخزون وذمم وتقارير تشغيلية.',stats:[['المبيعات','4,850'],['مجمل الربح','1,140'],['المصروفات','320'],['صافي الربح','820']]},
 admin:{title:'المستخدمون والصلاحيات',description:'إدارة حسابات الموظفين والأدوار والصلاحيات من واجهة واحدة.',stats:[['المستخدمون','8'],['الحسابات النشطة','7'],['الأدوار','6'],['الصلاحيات','33']]},
 settings:{title:'إعدادات المتجر',description:'بيانات المتجر والإيصال والبيع والنسخ الاحتياطي.',stats:[['العملة','USD'],['ورق الإيصال','80 mm'],['الضمان الافتراضي','365 يوم'],['النسخ الاحتياطي','30 يوم']]},
 'remote-access':{title:'ربط الهاتف',description:'ربط الهاتف بالمتجر عبر Tailscale HTTPS بخطوة واحدة.',stats:[['Tailscale','متصل'],['HTTPS','جاهز'],['الهاتف','مرتبط'],['قاعدة البيانات','محلية']]},
}
const rows:Record<View,[string,string,string,string][]>={
 home:[['S26-001257','بيع مكتمل','iPhone 17 Pro','950']],pos:[['iPhone 17 Pro','256GB / Black','IMEI …1234','930']],sales:[['S26-001257','مكتملة','عميل نقدي','950']],customers:[['أحمد خالد','رصيد مستحق','0770 000 0000','500']],warranty:[['iPhone 17 Pro','نشط','S26-001257','2027-09-15']],products:[['iPhone 17 Pro','هاتف / Serialized','SKU-IP17P','950']],inventory:[['iPhone 17 Pro 256GB','متوفر','المخزن الرئيسي','12']],serials:[['iPhone 17 Pro','AVAILABLE','IMEI …1234','850']],movements:[['SALE','S26-001257','iPhone 17 Pro','-1']],masters:[['Apple','علامة تجارية','نشط','24 منتج']],suppliers:[['شركة النور','نشط','SUP-0012','3,200']], 'purchase-drafts':[['P26-000121','مسودة','شركة النور','2,450']],cash:[['بيع نقدي','S26-001257','داخل','950']],expenses:[['إيجار','معتمد','EXP-0017','1,200']],accounting:[['JE-00421','متوازن','مبيعات نقدية','950']],reports:[['مبيعات اليوم','جاهز','16/09/2026','4,850']],admin:[['admin','صاحب المتجر / نشط','OWNER','كل الصلاحيات']],settings:[['متجر الهواتف الذكية','بيانات المتجر','USD','نشط'],['المخزن الرئيسي','المخزن الافتراضي','POS','محدد'],['نسخ احتياطي','احتفاظ','30 يوم','مفعل']], 'remote-access':[['الهاتف','HTTPS / Tailscale','store.tailnet.ts.net','جاهز']],
}
export function PreviewApp(){const[view,setView]=useState<View>('home');return <AppShell user={previewUser} onLogout={()=>setView('home')} view={view} onView={setView}><PreviewSurface view={view}/></AppShell>}
function PreviewSurface({view}:{view:View}){const meta=copy[view];return <><div className="page-heading"><div><p className="eyebrow">معاينة GitHub Pages · بيانات تجريبية</p><h1>{meta.title}</h1><p>{meta.description}</p></div><span className="pill">وضع العرض فقط</span></div><section className="stats-grid">{meta.stats.map(([label,value],index)=><article className={`stat-card${index===0?' accent':''}`} key={label}><span>{label}</span><strong>{value}</strong><small>بيانات للمعاينة</small></article>)}</section><section className="panel"><div className="table-scroll"><table><thead><tr><th>العنصر</th><th>الحالة / النوع</th><th>المرجع</th><th>القيمة</th></tr></thead><tbody>{rows[view].map(([a,b,c,d])=><tr key={`${a}-${c}`}><td><strong>{a}</strong></td><td><span className="pill muted">{b}</span></td><td><bdi>{c}</bdi></td><td><strong><bdi>{d}</bdi></strong></td></tr>)}</tbody></table></div></section></>}
