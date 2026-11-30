import { useMemo, useState, type ReactNode } from 'react'
import { api } from '../../api/client'
import './profit-report.css'
import { ErrorBox, Money, Pager, useResource } from '../../components/ui'
import { AccountingTermLabel, AccountingGuide } from '../finance/AccountingHelp'

type Sales={currency:string;invoices:number;grossSales:string;returns:string;netSales:string;paid:string;receivables:string}
type Profit={currency:string;netRevenue:string;netCogs:string;grossProfit:string;operatingExpenses:string;profitAfterExpenses:string}
type ProfitSale={saleId:string;documentNumber:string;completedAt:string;currency:string;sales:string;returns:string;netRevenue:string;netCogs:string;grossProfit:string}
type Paged<T>={items:T[];total:number;page:number;size:number}
type Inventory={warehouseId:string;warehouseName:string;quantity:number;value:string|null}
type Party={id:string;code:string;name:string;currency:string;balance:string}
type Expense={categoryId:string;categoryName:string;currency:string;amount:string}
type Cash={currency:string;sessions:number;opening:string;expected:string;counted:string;variance:string}
type Snapshot={sales:Sales[];inventory:Inventory[];receivables:Party[];payables:Party[];expenses:Expense[];cash:Cash[]}

function isoStart(date:string){return new Date(`${date}T00:00:00`).toISOString()}
function isoEnd(date:string){const d=new Date(`${date}T00:00:00`);d.setDate(d.getDate()+1);return d.toISOString()}
function localDate(d:Date){const y=d.getFullYear(),m=String(d.getMonth()+1).padStart(2,'0'),day=String(d.getDate()).padStart(2,'0');return `${y}-${m}-${day}`}
function today(){return localDate(new Date())}
function monthStart(){const d=new Date();d.setDate(1);return localDate(d)}

export function ReportsPage({canProfit}:{canProfit:boolean}){
 const [from,setFrom]=useState(monthStart()),[to,setTo]=useState(today()),[version,setVersion]=useState(0),[page,setPage]=useState(0),[profit,setProfit]=useState<Profit[]|null>(null),[profitError,setProfitError]=useState('')
 const invalidRange=!from||!to||from>to||!Number.isFinite(Date.parse(`${from}T00:00:00`))||!Number.isFinite(Date.parse(`${to}T00:00:00`))
 const range=useMemo(()=>invalidRange?null:`from=${encodeURIComponent(isoStart(from))}&to=${encodeURIComponent(isoEnd(to))}`,[from,to,invalidRange])
 const query=range?`${range}&refresh=${version}`:null
 const saleBreakdown=useResource<Paged<ProfitSale>>(canProfit&&profit&&query?`/reports/profit/sales?${query}&page=${page}&size=25`:null)
 const {data,error,loading}=useResource<Snapshot>(query?`/reports/snapshot?${query}`:null)
 async function loadProfit(){if(!range){setProfitError('اختر فترة صحيحة.');return}setProfit(null);setPage(0);setProfitError('');try{setProfit(await api<Profit[]>(`/reports/profit?${range}`))}catch(e){setProfitError(e instanceof Error?e.message:'تعذر تحميل تقرير الربح.') }}
 return <section className="page-stack">
  <div className="page-head"><div><p className="eyebrow">التحليل المالي</p><h1>التقارير والأرباح</h1><p>تتبع المبيعات وتكلفتها والمرتجعات والمصروفات بدقة، مع فصل النتائج حسب العملة.</p></div></div>
  <div className="panel report-filters"><div className="form-grid"><label className="field"><span>من</span><input type="date" value={from} onChange={e=>{setFrom(e.target.value);setProfit(null);setPage(0)}}/></label><label className="field"><span>إلى</span><input type="date" value={to} onChange={e=>{setTo(e.target.value);setProfit(null);setPage(0)}}/></label><button className="primary" disabled={invalidRange} onClick={()=>{setVersion(v=>v+1);setProfit(null);setPage(0)}}>تحديث الفترة</button>{canProfit&&<button disabled={invalidRange} onClick={()=>void loadProfit()}>تحليل الأرباح</button>}</div><ErrorBox text={(invalidRange?"تاريخ البداية يجب ألا يتجاوز تاريخ النهاية.":error)||profitError}/></div>
  {loading?<div className="panel">جارٍ تحميل التقارير…</div>:data&&<>
   <ReportTable title="المبيعات حسب العملة" headers={['العملة','الفواتير',<AccountingTermLabel term="sales"/>,<AccountingTermLabel term="returns"/>,<AccountingTermLabel term="netSales"/>, 'المدفوع',<AccountingTermLabel term="receivables">ذمم نشأت</AccountingTermLabel>]} rows={data.sales.map(x=>[x.currency,x.invoices,<Money value={x.grossSales}/>,<Money value={x.returns}/>,<Money value={x.netSales}/>,<Money value={x.paid}/>,<Money value={x.receivables}/>])}/>
   {canProfit&&profit&&<>
    <div className="profit-kpis">{profit.map(x=><article className="profit-kpi" key={x.currency}><div className="profit-kpi-label"><AccountingTermLabel term="profitAfterExpenses"/> <bdi>{x.currency}</bdi></div><strong className={Number(x.profitAfterExpenses)<0?'negative':''}><Money value={x.profitAfterExpenses}/></strong><div className="profit-kpi-meta"><span><AccountingTermLabel term="grossProfit"/>: <Money value={x.grossProfit}/></span><span><AccountingTermLabel term="expense">المصروفات</AccountingTermLabel>: <Money value={x.operatingExpenses}/></span></div></article>)}</div>
    <ReportTable title="ملخص الأرباح حسب العملة" headers={['العملة',<AccountingTermLabel term="netSales"/>,<AccountingTermLabel term="cogs"/>,<AccountingTermLabel term="grossProfit"/>,<AccountingTermLabel term="expense">المصروفات المسجلة</AccountingTermLabel>,<AccountingTermLabel term="profitAfterExpenses"/>]} rows={profit.map(x=>[x.currency,<Money value={x.netRevenue}/>,<Money value={x.netCogs}/>,<Money value={x.grossProfit}/>,<Money value={x.operatingExpenses}/>,<Money value={x.profitAfterExpenses}/>])}/>
    <div className="panel"><div className="report-section-heading"><div><h2>تفصيل أرباح الفواتير</h2><p className="muted">تعرض الفواتير ومرتجعاتها المسجلة خلال الفترة المختارة، دون خصم المصروفات العامة من كل فاتورة.</p></div><span className="pill">قابل للمراجعة</span></div>
    <ErrorBox text={saleBreakdown.error}/>
    {saleBreakdown.loading?<p>جارٍ تحميل تفاصيل الفواتير…</p>:saleBreakdown.data&&<><div className="table-wrap"><table><thead><tr>{['الفاتورة','التاريخ','العملة','المبيعات','المرتجعات','صافي الإيراد','صافي التكلفة','الربح الإجمالي'].map(h=><th key={h}>{h}</th>)}</tr></thead><tbody>{saleBreakdown.data.items.map(x=><tr key={x.saleId}><td><bdi dir="ltr">{x.documentNumber}</bdi></td><td>{new Date(x.completedAt).toLocaleDateString('ar-u-nu-latn')}</td><td>{x.currency}</td><td><Money value={x.sales}/></td><td><Money value={x.returns}/></td><td><Money value={x.netRevenue}/></td><td><Money value={x.netCogs}/></td><td><Money value={x.grossProfit}/></td></tr>)}</tbody></table></div>{saleBreakdown.data.items.length===0&&<p>لا توجد فواتير ضمن الفترة.</p>}<Pager page={page} total={saleBreakdown.data.total} onChange={setPage}/></>}
    </div>
   </>}
   <ReportTable title="المخزون حسب المخزن" headers={canProfit?['المخزن','الكمية','قيمة المخزون']:['المخزن','الكمية']} rows={data.inventory.map(x=>canProfit?[x.warehouseName,x.quantity,<Money value={x.value??undefined}/>]:[x.warehouseName,x.quantity])}/>
   <ReportTable title="ذمم العملاء الحالية" headers={['العميل','الكود','العملة',<AccountingTermLabel term="receivables">المبلغ المستحق لنا</AccountingTermLabel>]} rows={data.receivables.map(x=>[x.name,x.code,x.currency,<Money value={x.balance}/>])}/>
   <ReportTable title="ذمم الموردين الحالية" headers={['المورد','الكود','العملة',<AccountingTermLabel term="payables">المبلغ المستحق علينا</AccountingTermLabel>]} rows={data.payables.map(x=>[x.name,x.code,x.currency,<Money value={x.balance}/>])}/>
   <ReportTable title="المصروفات" headers={['الفئة','العملة','المبلغ']} rows={data.expenses.map(x=>[x.categoryName,x.currency,<Money value={x.amount}/>])}/>
   <ReportTable title="ورديات الصندوق" headers={['العملة','عدد الورديات','افتتاحي','متوقع','معدود',<AccountingTermLabel term="cashVariance">الفرق</AccountingTermLabel>]} rows={data.cash.map(x=>[x.currency,x.sessions,<Money value={x.opening}/>,<Money value={x.expected}/>,<Money value={x.counted}/>,<Money value={x.variance}/>])}/>
  </>}
  <AccountingGuide compact/>
  <div className="panel"><strong>ملاحظة محاسبية</strong><p>الربح بعد المصروفات = صافي المبيعات − صافي تكلفة البضاعة − المصروفات المسجلة. يُحتسب البيع في تاريخ إتمام الفاتورة، والمرتجع في تاريخ إرجاعه، والمصروف في تاريخ تسجيله؛ لذلك قد يظهر مرتجع لفاتورة أقدم ضمن الفترة الحالية. لا تُدمج العملات المختلفة، ولا تشمل النتيجة الضرائب أو المصروفات غير المسجلة أو أي تسويات أخرى.</p></div>
 </section>
}

function ReportTable({title,headers,rows}:{title:string;headers:ReactNode[];rows:ReactNode[][]}){
 return <div className="panel"><h2>{title}</h2>{rows.length===0?<p>لا توجد بيانات ضمن الفترة.</p>:<div className="table-wrap"><table><thead><tr>{headers.map((h,i)=><th key={i}>{h}</th>)}</tr></thead><tbody>{rows.map((r,i)=><tr key={i}>{r.map((c,j)=><td key={j}>{c}</td>)}</tr>)}</tbody></table></div>}</div>
}
