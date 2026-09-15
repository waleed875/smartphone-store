import { useMemo, useState, type ReactNode } from 'react'
import { api } from '../../api/client'
import { ErrorBox, Money, useResource } from '../../components/ui'

type Sales={currency:string;invoices:number;grossSales:string;returns:string;netSales:string;paid:string;receivables:string}
type Profit={currency:string;netRevenue:string;netCogs:string;grossProfit:string}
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
 const [from,setFrom]=useState(monthStart()),[to,setTo]=useState(today()),[version,setVersion]=useState(0),[profit,setProfit]=useState<Profit[]|null>(null),[profitError,setProfitError]=useState('')
 const range=useMemo(()=>`from=${encodeURIComponent(isoStart(from))}&to=${encodeURIComponent(isoEnd(to))}`,[from,to])
 const query=`${range}&refresh=${version}`
 const {data,error,loading}=useResource<Snapshot>(`/reports/snapshot?${query}`)
 async function loadProfit(){setProfitError('');try{setProfit(await api<Profit[]>(`/reports/profit?${range}`))}catch(e){setProfitError(e instanceof Error?e.message:'تعذر تحميل تقرير الربح.') }}
 return <section className="page-stack">
  <div className="page-head"><div><p className="eyebrow">المرحلة 6</p><h1>التقارير</h1><p>المبالغ مجمعة حسب العملة ولا يتم خلط العملات المختلفة في رقم واحد.</p></div></div>
  <div className="panel"><div className="form-grid"><label className="field"><span>من</span><input type="date" value={from} onChange={e=>setFrom(e.target.value)}/></label><label className="field"><span>إلى</span><input type="date" value={to} onChange={e=>setTo(e.target.value)}/></label><button className="primary" onClick={()=>setVersion(v=>v+1)}>تحديث</button>{canProfit&&<button onClick={()=>void loadProfit()}>تحميل الأرباح</button>}</div><ErrorBox text={error||profitError}/></div>
  {loading?<div className="panel">جارٍ تحميل التقارير…</div>:data&&<>
   <ReportTable title="المبيعات حسب العملة" headers={['العملة','الفواتير','المبيعات','المرتجعات','الصافي','المدفوع','ذمم نشأت']} rows={data.sales.map(x=>[x.currency,x.invoices,<Money value={x.grossSales}/>,<Money value={x.returns}/>,<Money value={x.netSales}/>,<Money value={x.paid}/>,<Money value={x.receivables}/>])}/>
   {canProfit&&profit&&<ReportTable title="الربح الإجمالي" headers={['العملة','صافي الإيراد','صافي تكلفة البضاعة','الربح الإجمالي']} rows={profit.map(x=>[x.currency,<Money value={x.netRevenue}/>,<Money value={x.netCogs}/>,<Money value={x.grossProfit}/>])}/>} 
   <ReportTable title="المخزون حسب المخزن" headers={canProfit?['المخزن','الكمية','قيمة المخزون']:['المخزن','الكمية']} rows={data.inventory.map(x=>canProfit?[x.warehouseName,x.quantity,<Money value={x.value??undefined}/>]:[x.warehouseName,x.quantity])}/>
   <ReportTable title="ذمم العملاء الحالية" headers={['العميل','الكود','العملة','الرصيد']} rows={data.receivables.map(x=>[x.name,x.code,x.currency,<Money value={x.balance}/>])}/>
   <ReportTable title="ذمم الموردين الحالية" headers={['المورد','الكود','العملة','الرصيد']} rows={data.payables.map(x=>[x.name,x.code,x.currency,<Money value={x.balance}/>])}/>
   <ReportTable title="المصروفات" headers={['الفئة','العملة','المبلغ']} rows={data.expenses.map(x=>[x.categoryName,x.currency,<Money value={x.amount}/>])}/>
   <ReportTable title="ورديات الصندوق" headers={['العملة','عدد الورديات','افتتاحي','متوقع','معدود','الفرق']} rows={data.cash.map(x=>[x.currency,x.sessions,<Money value={x.opening}/>,<Money value={x.expected}/>,<Money value={x.counted}/>,<Money value={x.variance}/>])}/>
  </>}
  <div className="panel"><strong>ملاحظة محاسبية</strong><p>تقرير الربح يعرض الإيراد وتكلفة البضاعة والمرتجعات حسب تاريخ الحركة. المحاسبة متعددة العملات وسعر الصرف لم تُفعّل بعد، لذلك لا يوجد إجمالي موحد عبر العملات.</p></div>
 </section>
}

function ReportTable({title,headers,rows}:{title:string;headers:string[];rows:ReactNode[][]}){
 return <div className="panel"><h2>{title}</h2>{rows.length===0?<p>لا توجد بيانات ضمن الفترة.</p>:<div className="table-wrap"><table><thead><tr>{headers.map(h=><th key={h}>{h}</th>)}</tr></thead><tbody>{rows.map((r,i)=><tr key={i}>{r.map((c,j)=><td key={j}>{c}</td>)}</tr>)}</tbody></table></div>}</div>
}
