import {useState,type FormEvent} from 'react'
import {api} from '../../api/client'
import {ErrorBox,message,useResource} from '../../components/ui'
import type {FiscalPeriod,ManagedAccount,ManualJournal} from './types'

const kindLabel:Record<string,string>={ASSET:'أصل',LIABILITY:'التزام',EQUITY:'حقوق ملكية',REVENUE:'إيراد',EXPENSE:'مصروف'}
type DraftLine={accountCode:string;debit:string;credit:string}

export function AccountingManagementPanel({canManage,canPost}:{canManage:boolean;canPost:boolean}){
 const accounts=useResource<ManagedAccount[]>('/accounting/managed-accounts'),periods=useResource<FiscalPeriod[]>('/accounting/periods')
 const [error,setError]=useState(''),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false)
 const [code,setCode]=useState(''),[name,setName]=useState(''),[kind,setKind]=useState('ASSET')
 const [periodName,setPeriodName]=useState(''),[startDate,setStartDate]=useState(''),[endDate,setEndDate]=useState('')
 const [entryDate,setEntryDate]=useState(new Date().toISOString().slice(0,10)),[description,setDescription]=useState(''),[lines,setLines]=useState<DraftLine[]>([{accountCode:'',debit:'',credit:''},{accountCode:'',debit:'',credit:''}])
 const refresh=()=>{accounts.reload();periods.reload()}
 async function run<T>(work:()=>Promise<T>,ok:string){setBusy(true);setError('');setNotice('');try{await work();setNotice(ok);refresh()}catch(e){setError(message(e))}finally{setBusy(false)}}
 function addAccount(e:FormEvent){e.preventDefault();void run(()=>api('/accounting/managed-accounts',{method:'POST',body:JSON.stringify({code,name,kind})}),'تمت إضافة الحساب.').then(()=>{setCode('');setName('')})}
 function toggleAccount(a:ManagedAccount){void run(()=>api(`/accounting/managed-accounts/${encodeURIComponent(a.code)}/status`,{method:'PUT',body:JSON.stringify({active:!a.active})}),a.active?'تم تعطيل الحساب.':'تم تفعيل الحساب.')}
 function addPeriod(e:FormEvent){e.preventDefault();void run(()=>api('/accounting/periods',{method:'POST',body:JSON.stringify({name:periodName,startDate,endDate})}),'تم إنشاء الفترة المالية.').then(()=>{setPeriodName('');setStartDate('');setEndDate('')})}
 function closePeriod(p:FiscalPeriod){if(!confirm(`إغلاق الفترة ${p.name}؟ لا يمكن إعادة فتحها بعد ذلك.`))return;void run(()=>api(`/accounting/periods/${p.id}/close`,{method:'POST'}),'تم إغلاق الفترة المالية.')}
 function line(i:number,patch:Partial<DraftLine>){setLines(old=>old.map((x,n)=>n===i?{...x,...patch}:x))}
 function postJournal(e:FormEvent){e.preventDefault();const payload={entryDate,description,lines:lines.map(x=>({accountCode:x.accountCode,debit:x.debit||'0',credit:x.credit||'0'}))};void run(()=>api<ManualJournal>('/accounting/manual-journals',{method:'POST',headers:{'Idempotency-Key':crypto.randomUUID()},body:JSON.stringify(payload)}),'تم ترحيل القيد اليدوي.').then(()=>{setDescription('');setLines([{accountCode:'',debit:'',credit:''},{accountCode:'',debit:'',credit:''}])})}
 return <div>
  <ErrorBox text={error||accounts.error||periods.error}/><p className="purchase-success">{notice}</p>
  <section className="purchase-form"><div className="purchase-heading"><h2>دليل الحسابات</h2><button type="button" onClick={accounts.reload}>تحديث</button></div>
   {canManage&&<form onSubmit={addAccount}><div className="purchase-grid"><label>الكود<input required dir="ltr" maxLength={20} value={code} onChange={e=>setCode(e.target.value.toUpperCase())}/></label><label>اسم الحساب<input required maxLength={160} value={name} onChange={e=>setName(e.target.value)}/></label><label>النوع<select value={kind} onChange={e=>setKind(e.target.value)}>{Object.entries(kindLabel).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label></div><button className="primary" disabled={busy}>إضافة حساب</button></form>}
   <div className="purchase-table"><table><thead><tr><th>الكود</th><th>الاسم</th><th>النوع</th><th>الحالة</th>{canManage&&<th>إجراء</th>}</tr></thead><tbody>{accounts.data?.map(a=><tr key={a.code}><td><bdi>{a.code}</bdi></td><td>{a.name}{a.systemAccount?' — حساب نظام':''}</td><td>{kindLabel[a.kind]??a.kind}</td><td>{a.active?'نشط':'غير نشط'}</td>{canManage&&<td><button type="button" disabled={busy||a.systemAccount&&a.active} onClick={()=>toggleAccount(a)}>{a.active?'تعطيل':'تفعيل'}</button></td>}</tr>)}</tbody></table></div>
  </section>
  <section className="purchase-form"><h2>الفترات المالية</h2>{canManage&&<form onSubmit={addPeriod}><div className="purchase-grid"><label>اسم الفترة<input required maxLength={120} value={periodName} onChange={e=>setPeriodName(e.target.value)}/></label><label>من<input required type="date" value={startDate} onChange={e=>setStartDate(e.target.value)}/></label><label>إلى<input required type="date" value={endDate} onChange={e=>setEndDate(e.target.value)}/></label></div><button className="primary" disabled={busy}>إنشاء فترة</button></form>}
   <div className="purchase-table"><table><thead><tr><th>الفترة</th><th>من</th><th>إلى</th><th>الحالة</th>{canManage&&<th>إجراء</th>}</tr></thead><tbody>{periods.data?.map(p=><tr key={p.id}><td>{p.name}</td><td>{p.startDate}</td><td>{p.endDate}</td><td>{p.status==='OPEN'?'مفتوحة':'مغلقة'}</td>{canManage&&<td>{p.status==='OPEN'&&<button type="button" disabled={busy} onClick={()=>closePeriod(p)}>إغلاق نهائي</button>}</td>}</tr>)}</tbody></table></div>
  </section>
  {canPost&&<section className="purchase-form"><h2>قيد يدوي جديد</h2><p className="muted">القيد لا يُحذف أو يُعدّل بعد الترحيل. لتصحيح قيد لاحقًا يُستخدم قيد عكسي.</p><form onSubmit={postJournal}><div className="purchase-grid"><label>التاريخ المحاسبي<input required type="date" value={entryDate} onChange={e=>setEntryDate(e.target.value)}/></label><label>البيان<input required maxLength={500} value={description} onChange={e=>setDescription(e.target.value)}/></label></div>{lines.map((x,i)=><div className="purchase-grid" key={i}><label>الحساب<select required value={x.accountCode} onChange={e=>line(i,{accountCode:e.target.value})}><option value="">اختر الحساب</option>{accounts.data?.filter(a=>a.active).map(a=><option key={a.code} value={a.code}>{a.code} — {a.name}</option>)}</select></label><label>مدين<input type="number" min="0" step="0.0001" value={x.debit} onChange={e=>line(i,{debit:e.target.value})}/></label><label>دائن<input type="number" min="0" step="0.0001" value={x.credit} onChange={e=>line(i,{credit:e.target.value})}/></label>{lines.length>2&&<button type="button" onClick={()=>setLines(old=>old.filter((_,n)=>n!==i))}>حذف السطر</button>}</div>)}<div className="form-actions"><button type="button" onClick={()=>setLines(old=>[...old,{accountCode:'',debit:'',credit:''}])}>إضافة سطر</button><button className="primary" disabled={busy}>ترحيل القيد</button></div></form></section>}
 </div>
}
