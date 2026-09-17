import {useState} from 'react'
import {ErrorBox,Field,Modal,Pager,useResource} from '../../components/ui'
import type {Page} from '../catalog/types'
import type {Account,Journal,JournalDetail,LedgerLine,TrialBalanceLine} from './types'

const sources=[
 ['','كل المصادر'],['SALE','مبيعات'],['SALE_RETURN','مرتجعات مبيعات'],['CUSTOMER_PAYMENT','تحصيل عميل'],
 ['PURCHASE_RECEIPT','استلام مشتريات'],['PURCHASE_RETURN','مرتجعات مشتريات'],['SUPPLIER_PAYMENT','دفعة مورد'],
 ['OPENING_STOCK','رصيد افتتاحي'],['EXPENSE','مصروف'],['CASH_ADJUSTMENT','تعديل صندوق'],['CASH_VARIANCE','فرق صندوق']
] as const

const sourceLabel=(v:string)=>sources.find(x=>x[0]===v)?.[1]??v

export function AccountingV2Page({enabled}:{enabled:boolean}){
 const [journalPage,setJournalPage]=useState(0),[account,setAccount]=useState(''),[source,setSource]=useState(''),[from,setFrom]=useState(''),[to,setTo]=useState(''),[detail,setDetail]=useState<string|null>(null)
 const accounts=useResource<Account[]>('/accounting/accounts')
 const trial=useResource<TrialBalanceLine[]>('/accounting/trial-balance')
 const query=new URLSearchParams({page:String(journalPage),size:'50'});if(source)query.set('sourceType',source);if(from)query.set('from',from);if(to)query.set('to',to)
 const journals=useResource<Page<Journal>>(`/accounting/journals?${query.toString()}`)
 if(!enabled)return null
 function refresh(){accounts.reload();trial.reload();journals.reload()}
 return <section className="purchasing">
  <div className="purchase-heading"><div><p className="eyebrow">المحاسبة V2</p><h1>المحاسبة</h1></div><button onClick={refresh}>تحديث</button></div>
  <ErrorBox text={accounts.error||trial.error||journals.error}/>
  <p className="purchase-notice">القيود الناتجة عن المبيعات والمشتريات والمخزون والمصروفات تبقى آلية وغير قابلة للتعديل من هذه الصفحة.</p>

  <h2>ميزان المراجعة</h2>
  <div className="purchase-table"><table><thead><tr><th>الحساب</th><th>إجمالي المدين</th><th>إجمالي الدائن</th><th>رصيد مدين</th><th>رصيد دائن</th></tr></thead><tbody>{trial.data?.map(x=><tr key={x.code}><td><button type="button" onClick={()=>setAccount(x.code)}><bdi>{x.code}</bdi> — {x.name}</button></td><td><bdi>{x.totalDebit}</bdi></td><td><bdi>{x.totalCredit}</bdi></td><td><bdi>{x.debitBalance}</bdi></td><td><bdi>{x.creditBalance}</bdi></td></tr>)}</tbody></table></div>
  {account&&<LedgerTable account={account} name={accounts.data?.find(x=>x.code===account)?.name} onClose={()=>setAccount('')}/>} 

  <div className="purchase-heading"><h2>القيود اليومية</h2></div>
  <div className="purchase-form">
   <div className="purchase-grid">
    <Field label="نوع العملية"><select value={source} onChange={e=>{setSource(e.target.value);setJournalPage(0)}}>{sources.map(([value,label])=><option key={value} value={value}>{label}</option>)}</select></Field>
    <Field label="من تاريخ"><input type="date" value={from} onChange={e=>{setFrom(e.target.value);setJournalPage(0)}}/></Field>
    <Field label="إلى تاريخ"><input type="date" value={to} min={from||undefined} onChange={e=>{setTo(e.target.value);setJournalPage(0)}}/></Field>
   </div>
   {(source||from||to)&&<button type="button" onClick={()=>{setSource('');setFrom('');setTo('');setJournalPage(0)}}>مسح الفلاتر</button>}
  </div>
  <div className="purchase-table"><table><thead><tr><th>التاريخ</th><th>المصدر</th><th>المرجع</th><th>مدين</th><th>دائن</th><th>التفاصيل</th></tr></thead><tbody>{journals.data?.items.map(x=><tr key={x.id}><td>{new Date(x.createdAt).toLocaleString('ar')}</td><td>{sourceLabel(x.sourceType)}</td><td><bdi>{x.sourceId}</bdi></td><td><bdi>{x.debit}</bdi></td><td><bdi>{x.credit}</bdi></td><td><button type="button" onClick={()=>setDetail(x.id)}>عرض القيد</button></td></tr>)}</tbody></table></div>
  {!journals.loading&&!journals.data?.items.length&&<p>لا توجد قيود مطابقة للفلاتر الحالية.</p>}
  {journals.data&&<Pager page={journalPage} total={journals.data.total} size={50} onChange={setJournalPage}/>} 
  {detail&&<JournalDetailModal id={detail} onClose={()=>setDetail(null)}/>} 
 </section>
}

function LedgerTable({account,name,onClose}:{account:string;name?:string;onClose:()=>void}){
 const [page,setPage]=useState(0);const ledger=useResource<Page<LedgerLine>>(`/accounting/ledger/${encodeURIComponent(account)}?page=${page}&size=50`)
 return <div className="purchase-form"><div className="purchase-heading"><h2>دفتر الأستاذ: {name} <bdi>{account}</bdi></h2><button type="button" onClick={onClose}>إغلاق</button></div><ErrorBox text={ledger.error}/><div className="purchase-table"><table><thead><tr><th>التاريخ</th><th>المصدر</th><th>المرجع</th><th>مدين</th><th>دائن</th><th>الرصيد الجاري</th></tr></thead><tbody>{ledger.data?.items.map((x,i)=><tr key={`${x.entryId}-${i}`}><td>{new Date(x.createdAt).toLocaleString('ar')}</td><td>{sourceLabel(x.sourceType)}</td><td><bdi>{x.sourceId}</bdi></td><td><bdi>{x.debit}</bdi></td><td><bdi>{x.credit}</bdi></td><td><bdi>{x.runningBalance}</bdi></td></tr>)}</tbody></table></div>{ledger.data&&<Pager page={page} total={ledger.data.total} size={50} onChange={setPage}/>}</div>
}

function JournalDetailModal({id,onClose}:{id:string;onClose:()=>void}){
 const detail=useResource<JournalDetail>(`/accounting/journals/${id}`)
 return <Modal title="تفاصيل القيد" onClose={onClose}><div className="form-stack"><ErrorBox text={detail.error}/>{detail.loading?<p>جارٍ التحميل…</p>:detail.data&&<><div className="purchase-grid"><Info label="المصدر" value={sourceLabel(detail.data.sourceType)}/><Info label="التاريخ" value={new Date(detail.data.createdAt).toLocaleString('ar')}/><Info label="أنشأه" value={detail.data.createdBy}/><Info label="المرجع" value={detail.data.sourceId}/><Info label="إجمالي المدين" value={detail.data.debit}/><Info label="إجمالي الدائن" value={detail.data.credit}/></div><div className="purchase-table"><table><thead><tr><th>الحساب</th><th>مدين</th><th>دائن</th></tr></thead><tbody>{detail.data.lines.map((line,i)=><tr key={`${line.accountCode}-${i}`}><td><bdi>{line.accountCode}</bdi> — {line.accountName}</td><td><bdi>{line.debit}</bdi></td><td><bdi>{line.credit}</bdi></td></tr>)}</tbody></table></div></>}</div></Modal>
}
function Info({label,value}:{label:string;value:string}){return <div className="purchase-notice"><small>{label}</small><strong style={{display:'block',marginTop:6}}><bdi>{value}</bdi></strong></div>}
