import { useState } from 'react'
import { api } from '../../api/client'
import { ErrorBox,Field } from '../../components/ui'
import type { UserProfile } from '../auth/types'
import type { StoreSettings } from '../settings/types'

export type SetupStatus={
 required:boolean
 completedAt?:string|null
 settings:StoreSettings
 warehouses:Array<{id:string;name:string}>
}

type Props={status:SetupStatus;user:UserProfile;onComplete:(status:SetupStatus)=>Promise<void>|void}

export function SetupWizard({status,user,onComplete}:Props){
 const existing=status.settings
 const firstWarehouse=existing.defaultWarehouseId??status.warehouses[0]?.id??''
 const [step,setStep]=useState(0),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const [storeName,setStoreName]=useState(existing.storeName==='متجر الهواتف الذكية'?'':existing.storeName)
 const [storePhone,setStorePhone]=useState(existing.storePhone??'')
 const [storeAddress,setStoreAddress]=useState(existing.storeAddress??'')
 const [currency,setCurrency]=useState(existing.currency||'USD')
 const [receiptFooter,setReceiptFooter]=useState(existing.receiptFooter||'شكرًا لتسوقكم معنا')
 const [receiptPaperWidth,setReceiptPaperWidth]=useState(existing.receiptPaperWidth||80)
 const [autoPrintReceipt,setAutoPrintReceipt]=useState(existing.autoPrintReceipt)
 const [warehouseId,setWarehouseId]=useState(firstWarehouse)
 const [warehouseName,setWarehouseName]=useState(status.warehouses.length?'':'المخزن الرئيسي')
 const [defaultWarrantyDays,setDefaultWarrantyDays]=useState(existing.defaultWarrantyDays||365)
 const [allowCreditSales,setAllowCreditSales]=useState(existing.allowCreditSales)
 const [backupRetentionDays,setBackupRetentionDays]=useState(existing.backupRetentionDays||30)
 const [ownerDisplayName,setOwnerDisplayName]=useState(user.displayName)
 const [newOwnerPassword,setNewOwnerPassword]=useState('')

 function next(){
  setError('')
  if(step===0&&storeName.trim().length<2){setError('أدخل اسم المتجر.');return}
  if(step===1&&!warehouseId&&!warehouseName.trim()){setError('أدخل اسم المخزن الرئيسي.');return}
  if(step===2&&!ownerDisplayName.trim()){setError('أدخل اسم صاحب المتجر.');return}
  if(step===2&&newOwnerPassword&&newOwnerPassword.length<10){setError('كلمة المرور الجديدة يجب أن تكون 10 أحرف على الأقل.');return}
  setStep(s=>Math.min(3,s+1))
 }
 async function complete(){
  setBusy(true);setError('')
  try{
   const saved=await api<SetupStatus>('/setup/complete',{method:'POST',body:JSON.stringify({
    storeName:storeName.trim(),storePhone:storePhone.trim()||null,storeAddress:storeAddress.trim()||null,
    currency:currency.trim().toUpperCase(),receiptFooter:receiptFooter.trim(),receiptPaperWidth,autoPrintReceipt,
    defaultWarehouseId:warehouseId||null,warehouseName:warehouseId?null:warehouseName.trim(),defaultWarrantyDays,
    allowCreditSales,backupRetentionDays,ownerDisplayName:ownerDisplayName.trim(),newOwnerPassword:newOwnerPassword||null
   })})
   await onComplete(saved)
  }catch(e){setError(e instanceof Error?e.message:'تعذر إكمال إعداد المتجر.')}
  finally{setBusy(false)}
 }
 const titles=['بيانات المتجر','المخزن والتشغيل','حساب المالك','مراجعة وإكمال']
 return <main className="min-h-screen bg-slate-50 p-4 md:p-8" dir="rtl"><div className="mx-auto max-w-4xl">
  <div className="mb-6"><p className="text-sm font-bold text-blue-600">الإعداد الأول · الخطوة {step+1} من 4</p><h1 className="mt-1 text-3xl font-black text-slate-900">{titles[step]}</h1><p className="mt-2 text-slate-500">سنجهز المتجر مرة واحدة، وبعدها يفتح النظام مباشرة في كل تشغيل.</p></div>
  <div className="mb-5 grid grid-cols-4 gap-2">{titles.map((t,i)=><div key={t} className={`rounded-xl border p-2 text-center text-xs font-bold ${i<=step?'border-blue-300 bg-blue-50 text-blue-700':'border-slate-200 bg-white text-slate-400'}`}>{i+1}. {t}</div>)}</div>
  <ErrorBox text={error}/>
  <div className="panel form-stack">
   {step===0&&<><h2>هوية المتجر والإيصال</h2><div className="form-grid"><Field label="اسم المتجر"><input autoFocus maxLength={160} value={storeName} onChange={e=>setStoreName(e.target.value)}/></Field><Field label="الهاتف"><input dir="ltr" maxLength={40} value={storePhone} onChange={e=>setStorePhone(e.target.value)}/></Field><Field label="العنوان"><input maxLength={300} value={storeAddress} onChange={e=>setStoreAddress(e.target.value)}/></Field><Field label="العملة"><input dir="ltr" maxLength={3} value={currency} onChange={e=>setCurrency(e.target.value.toUpperCase())}/></Field><Field label="عرض ورق الإيصال"><select value={receiptPaperWidth} onChange={e=>setReceiptPaperWidth(Number(e.target.value))}><option value={80}>80 mm</option><option value={58}>58 mm</option></select></Field><Field label="تذييل الإيصال"><input maxLength={500} value={receiptFooter} onChange={e=>setReceiptFooter(e.target.value)}/></Field></div><label className="checkbox"><input type="checkbox" checked={autoPrintReceipt} onChange={e=>setAutoPrintReceipt(e.target.checked)}/>طباعة الإيصال تلقائيًا بعد البيع</label></>}
   {step===1&&<><h2>المخزن والتشغيل</h2>{status.warehouses.length>0&&<Field label="المخزن الافتراضي"><select value={warehouseId} onChange={e=>setWarehouseId(e.target.value)}>{status.warehouses.map(w=><option key={w.id} value={w.id}>{w.name}</option>)}<option value="">إنشاء مخزن جديد</option></select></Field>}{!warehouseId&&<Field label="اسم المخزن الرئيسي"><input maxLength={120} value={warehouseName} onChange={e=>setWarehouseName(e.target.value)}/></Field>}<div className="form-grid"><Field label="الضمان الافتراضي (يوم)"><input type="number" min={0} max={3650} value={defaultWarrantyDays} onChange={e=>setDefaultWarrantyDays(Math.max(0,Number(e.target.value)||0))}/></Field><Field label="الاحتفاظ بالنسخ الاحتياطية (يوم)"><input type="number" min={1} max={3650} value={backupRetentionDays} onChange={e=>setBackupRetentionDays(Math.max(1,Number(e.target.value)||1))}/></Field></div><label className="checkbox"><input type="checkbox" checked={allowCreditSales} onChange={e=>setAllowCreditSales(e.target.checked)}/>السماح بالمبيعات الآجلة</label><p className="muted">جدولة النسخ الاحتياطي واستعادته تبقيان ضمن أدوات Windows المحلية الآمنة.</p></>}
   {step===2&&<><h2>حساب صاحب المتجر</h2><div className="form-grid"><Field label="اسم صاحب المتجر"><input maxLength={160} value={ownerDisplayName} onChange={e=>setOwnerDisplayName(e.target.value)}/></Field><Field label="اسم الدخول الحالي"><input disabled value={user.username}/></Field><Field label="كلمة مرور جديدة (اختياري)"><input type="password" autoComplete="new-password" value={newOwnerPassword} onChange={e=>setNewOwnerPassword(e.target.value)} placeholder="اتركها فارغة للإبقاء على الحالية"/></Field></div><p className="muted">تغيير كلمة المرور هنا اختياري. بعد اكتمال الإعداد يمكنك إدارة المستخدمين والأدوار من لوحة الإدارة.</p></>}
   {step===3&&<><h2>المراجعة النهائية</h2><div className="grid gap-3 md:grid-cols-2"><div className="rounded-xl bg-slate-50 p-4"><b>المتجر</b><p>{storeName}</p><p className="muted">{storePhone||'بدون هاتف'} · {currency}</p></div><div className="rounded-xl bg-slate-50 p-4"><b>المخزن</b><p>{warehouseId?(status.warehouses.find(w=>w.id===warehouseId)?.name??'المخزن المحدد'):warehouseName}</p><p className="muted">ضمان افتراضي {defaultWarrantyDays} يوم</p></div><div className="rounded-xl bg-slate-50 p-4"><b>الإيصال</b><p>{receiptPaperWidth} mm</p><p className="muted">{autoPrintReceipt?'طباعة تلقائية':'طباعة يدوية'}</p></div><div className="rounded-xl bg-slate-50 p-4"><b>التشغيل</b><p>{allowCreditSales?'البيع الآجل مسموح':'البيع الآجل معطل'}</p><p className="muted">النسخ محفوظة {backupRetentionDays} يوم</p></div></div><p className="mt-4 text-sm font-bold text-slate-700">بعد الضغط على «إكمال الإعداد» لن يظهر هذا المعالج مرة أخرى.</p></>}
  </div>
  <div className="mt-5 flex items-center justify-between gap-3"><button className="secondary" disabled={step===0||busy} onClick={()=>setStep(s=>Math.max(0,s-1))}>السابق</button>{step<3?<button className="primary" onClick={next}>التالي</button>:<button className="primary" disabled={busy} onClick={()=>void complete()}>{busy?'جارٍ إعداد المتجر…':'إكمال الإعداد وفتح النظام'}</button>}</div>
 </div></main>
}
