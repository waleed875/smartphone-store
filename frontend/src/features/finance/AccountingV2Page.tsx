import {useState} from 'react'
import {ErrorBox,Pager,useResource} from '../../components/ui'
import type {Page} from '../catalog/types'
import {AccountingManagementPanel} from './AccountingManagementPanel'
import {AccountingGuide, AccountingTermLabel} from './AccountingHelp'
import { formatMoneyUnits, parseMoneyUnits } from '../dashboard/moneyTotals'
import type {Account,Journal,JournalDetail,LedgerLine,TrialBalanceLine} from './types'

type Tab='overview'|'journals'|'trial'|'ledger'|'accounts'|'management'|'guide'
const sourceLabel:Record<string,string>={OPENING_STOCK:'رصيد افتتاحي مخزون',PURCHASE_RECEIPT:'استلام مشتريات',SUPPLIER_PAYMENT:'دفعة مورد',PURCHASE_RETURN:'مرتجع مشتريات',SALE:'بيع',CUSTOMER_PAYMENT:'تحصيل عميل',SALE_RETURN:'مرتجع بيع',EXPENSE:'مصروف',CASH_ADJUSTMENT:'حركة صندوق',CASH_VARIANCE:'فرق صندوق',MANUAL_JOURNAL:'قيد يدوي'}
const kindLabel:Record<string,string>={ASSET:'أصل',LIABILITY:'التزام',EQUITY:'حقوق ملكية',REVENUE:'إيراد',EXPENSE:'مصروف'}

export function AccountingV2Page({enabled,canManage=false,canPost=false}:{enabled:boolean;canManage?:boolean;canPost?:boolean}){
 const [tab,setTab]=useState<Tab>('overview')
 const [ledgerAccount,setLedgerAccount]=useState('')
 const accounts=useResource<Account[]>('/accounting/accounts')
 const trial=useResource<TrialBalanceLine[]>('/accounting/trial-balance')
 const journals=useResource<Page<Journal>>('/accounting/journals?page=0&size=10')
 if(!enabled)return null
 const refresh=()=>{accounts.reload();trial.reload();journals.reload()}
 return <section className="purchasing">
  <div className="purchase-heading"><div><h1>المحاسبة</h1><p className="muted">مركز موحّد لمراجعة القيود والأرصدة والحسابات.</p></div><button onClick={refresh}>تحديث</button></div>
  <ErrorBox text={accounts.error||trial.error||journals.error}/>
  <div className="form-actions" role="tablist" aria-label="أقسام المحاسبة">
   <TabButton active={tab==='overview'} onClick={()=>setTab('overview')}>لوحة المحاسبة</TabButton>
   <TabButton active={tab==='guide'} onClick={()=>setTab('guide')}>📖 شرح المحاسبة للمبتدئين</TabButton>
   <TabButton active={tab==='journals'} onClick={()=>setTab('journals')}>القيود اليومية</TabButton>
   <TabButton active={tab==='ledger'} onClick={()=>setTab('ledger')}>دفتر الأستاذ</TabButton>
   <TabButton active={tab==='trial'} onClick={()=>setTab('trial')}>ميزان المراجعة</TabButton>
   <TabButton active={tab==='accounts'} onClick={()=>setTab('accounts')}>دليل الحسابات</TabButton>
   {(canManage||canPost)&&<TabButton active={tab==='management'} onClick={()=>setTab('management')}>الإدارة والترحيل</TabButton>}
  </div>
  <p className="purchase-notice"><strong>توضيح:</strong> «مدين» و«دائن» جهتان في القيد المحاسبي، وليستا وصفًا لشخص عليه مبلغ. عندما تستلم 100 نقدًا من بيع هاتف: النقدية مدين 100 وإيراد المبيعات دائن 100. لمعرفة المزيد افتح «شرح المحاسبة للمبتدئين».</p>
  <p className="purchase-notice">العملة المحاسبية الأساسية وتحويلات العملات FX ليست مفعلة بعد؛ الأرقام الحالية تُعرض كما هي في دفتر الأستاذ.</p>
  {tab==='guide'&&<AccountingGuide/>}
  {tab==='overview'&&<Overview accounts={accounts.data??[]} trial={trial.data??[]} journals={journals.data}/>} 
  {tab==='journals'&&<JournalsTab/>}
  {tab==='ledger'&&<LedgerTab accounts={accounts.data??[]} account={ledgerAccount} onAccount={setLedgerAccount}/>} 
  {tab==='trial'&&<TrialTab rows={trial.data??[]} onLedger={code=>{setLedgerAccount(code);setTab('ledger')}}/>} 
  {tab==='accounts'&&<AccountsTab rows={accounts.data??[]}/>} 
  {tab==='management'&&(canManage||canPost)&&<AccountingManagementPanel canManage={canManage} canPost={canPost}/>} 
 </section>
}

function TabButton({active,onClick,children}:{active:boolean;onClick:()=>void;children:React.ReactNode}){return <button type="button" className={active?'primary':''} aria-selected={active} onClick={onClick}>{children}</button>}
function Overview({accounts,trial,journals}:{accounts:Account[];trial:TrialBalanceLine[];journals?:Page<Journal>}){const debit=trial.reduce((s,x)=>s+parseMoneyUnits(x.totalDebit),0n),credit=trial.reduce((s,x)=>s+parseMoneyUnits(x.totalCredit),0n);return <><div className="purchase-grid"><Card label="عدد الحسابات" value={String(accounts.length)}/><Card label="إجمالي القيود" value={String(journals?.total??0)}/><Card label="إجمالي المدين" value={formatMoneyUnits(debit)}/><Card label="إجمالي الدائن" value={formatMoneyUnits(credit)}/></div><h2>أحدث القيود</h2><JournalTable rows={journals?.items??[]} compact/></>}
function JournalsTab(){const [page,setPage]=useState(0),[selected,setSelected]=useState<string|null>(null);const rows=useResource<Page<Journal>>(`/accounting/journals?page=${page}&size=25`);return <><div className="purchase-heading"><h2><AccountingTermLabel term="journal">القيود اليومية</AccountingTermLabel></h2><button onClick={rows.reload}>تحديث</button></div><ErrorBox text={rows.error}/><JournalTable rows={rows.data?.items??[]} onOpen={setSelected}/>{rows.data&&<Pager page={page} total={rows.data.total} size={25} onChange={setPage}/>} {selected&&<JournalDetailCard id={selected} onClose={()=>setSelected(null)}/>}</>}
function JournalTable({rows,onOpen,compact=false}:{rows:Journal[];onOpen?:(id:string)=>void;compact?:boolean}){return <div className="purchase-table"><table><thead><tr><th>التاريخ</th><th>المصدر</th><th>مرجع المصدر</th><th><AccountingTermLabel term="debit"/></th><th><AccountingTermLabel term="credit"/></th>{!compact&&<th>التفاصيل</th>}</tr></thead><tbody>{rows.map(x=><tr key={x.id}><td>{new Date(x.createdAt).toLocaleString('ar')}</td><td>{sourceLabel[x.sourceType]??x.sourceType}</td><td><bdi dir="ltr">{x.sourceId.slice(0,8)}</bdi></td><td><bdi>{x.debit}</bdi></td><td><bdi>{x.credit}</bdi></td>{!compact&&<td><button type="button" onClick={()=>onOpen?.(x.id)}>عرض القيد</button></td>}</tr>)}</tbody></table>{rows.length===0&&<p>لا توجد قيود.</p>}</div>}
function JournalDetailCard({id,onClose}:{id:string;onClose:()=>void}){const detail=useResource<JournalDetail>(`/accounting/journals/${id}`);return <div className="purchase-form"><div className="purchase-heading"><h3>تفاصيل القيد</h3><button type="button" onClick={onClose}>إغلاق</button></div><ErrorBox text={detail.error}/>{detail.loading?<p>جاري التحميل...</p>:detail.data&&<><p className="muted">{sourceLabel[detail.data.sourceType]??detail.data.sourceType} · {new Date(detail.data.createdAt).toLocaleString('ar')}</p><div className="purchase-table"><table><thead><tr><th>الحساب</th><th>مدين</th><th>دائن</th></tr></thead><tbody>{detail.data.lines.map((x,i)=><tr key={`${x.accountCode}-${i}`}><td><bdi>{x.accountCode}</bdi> — {x.accountName}</td><td><bdi>{x.debit}</bdi></td><td><bdi>{x.credit}</bdi></td></tr>)}</tbody><tfoot><tr><th>الإجمالي</th><th><bdi>{detail.data.debit}</bdi></th><th><bdi>{detail.data.credit}</bdi></th></tr></tfoot></table></div></>}</div>}
function LedgerTab({accounts,account,onAccount}:{accounts:Account[];account:string;onAccount:(code:string)=>void}){const [page,setPage]=useState(0);const selected=account||accounts[0]?.code||'';return <><div className="purchase-heading"><h2><AccountingTermLabel term="ledger"/></h2></div><div className="purchase-form"><label>الحساب<select value={selected} onChange={e=>{onAccount(e.target.value);setPage(0)}}>{accounts.map(a=><option key={a.code} value={a.code}>{a.code} — {a.name}</option>)}</select></label></div>{selected&&<LedgerRows account={selected} page={page} onPage={setPage}/>}</>}
function LedgerRows({account,page,onPage}:{account:string;page:number;onPage:(p:number)=>void}){const rows=useResource<Page<LedgerLine>>(`/accounting/ledger/${encodeURIComponent(account)}?page=${page}&size=50`);return <><ErrorBox text={rows.error}/><div className="purchase-table"><table><thead><tr><th>التاريخ</th><th>المصدر</th><th>مدين</th><th>دائن</th><th><AccountingTermLabel term="runningBalance"/></th></tr></thead><tbody>{rows.data?.items.map((x,i)=><tr key={`${x.entryId}-${i}`}><td>{new Date(x.createdAt).toLocaleString('ar')}</td><td>{sourceLabel[x.sourceType]??x.sourceType}</td><td><bdi>{x.debit}</bdi></td><td><bdi>{x.credit}</bdi></td><td><bdi>{x.runningBalance}</bdi></td></tr>)}</tbody></table></div>{rows.data&&<Pager page={page} total={rows.data.total} size={50} onChange={onPage}/>}</>}
function TrialTab({rows,onLedger}:{rows:TrialBalanceLine[];onLedger:(code:string)=>void}){return <><h2><AccountingTermLabel term="trial"/></h2><div className="purchase-table"><table><thead><tr><th>الحساب</th><th>النوع</th><th><AccountingTermLabel term="debit">إجمالي مدين</AccountingTermLabel></th><th><AccountingTermLabel term="credit">إجمالي دائن</AccountingTermLabel></th><th><AccountingTermLabel term="debitBalance"/></th><th><AccountingTermLabel term="creditBalance"/></th></tr></thead><tbody>{rows.map(x=><tr key={x.code}><td><button type="button" onClick={()=>onLedger(x.code)}><bdi>{x.code}</bdi> — {x.name}</button></td><td>{kindLabel[x.kind]??x.kind}</td><td><bdi>{x.totalDebit}</bdi></td><td><bdi>{x.totalCredit}</bdi></td><td><bdi>{x.debitBalance}</bdi></td><td><bdi>{x.creditBalance}</bdi></td></tr>)}</tbody></table></div></>}
function AccountsTab({rows}:{rows:Account[]}){return <><h2>دليل الحسابات</h2><p className="muted">عرض الحسابات المستخدمة في القيود الحالية. الإدارة متاحة من تبويب الإدارة والترحيل لمن يملك الصلاحية.</p><div className="purchase-table"><table><thead><tr><th>الكود</th><th>اسم الحساب</th><th>النوع</th></tr></thead><tbody>{rows.map(x=><tr key={x.code}><td><bdi>{x.code}</bdi></td><td>{x.name}</td><td>{kindLabel[x.kind]??x.kind}</td></tr>)}</tbody></table></div></>}
function Card({label,value}:{label:string;value:string}){return <div className="purchase-notice"><small>{label==='إجمالي المدين'?<AccountingTermLabel term="debit">{label}</AccountingTermLabel>:label==='إجمالي الدائن'?<AccountingTermLabel term="credit">{label}</AccountingTermLabel>:label}</small><strong style={{display:'block',marginTop:6}}><bdi>{value}</bdi></strong></div>}
