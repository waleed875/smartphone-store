import { ErrorBox, Money, useResource } from '../../components/ui'
import type { View } from '../../layouts/AppShell'
import type { Summary } from '../catalog/types'

type Sales={currency:string;invoices:number;grossSales:string;returns:string;netSales:string;paid:string;receivables:string}
type Profit={currency:string;netRevenue:string;netCogs:string;grossProfit:string;operatingExpenses:string;profitAfterExpenses:string}
type Inventory={warehouseId:string;warehouseName:string;quantity:number;value:string|null}
type Party={id:string;code:string;name:string;currency:string;balance:string}
type Expense={categoryId:string;categoryName:string;currency:string;amount:string}
type Cash={currency:string;sessions:number;opening:string;expected:string;counted:string;variance:string}
type Snapshot={sales:Sales[];inventory:Inventory[];receivables:Party[];payables:Party[];expenses:Expense[];cash:Cash[]}
type Abilities={canInventory:boolean;canSell:boolean;canSales:boolean;canPurchase:boolean;canReports:boolean;canProfit:boolean}

function localDate(d:Date){const y=d.getFullYear(),m=String(d.getMonth()+1).padStart(2,'0'),day=String(d.getDate()).padStart(2,'0');return `${y}-${m}-${day}`}
function dayRange(){const d=new Date(),from=new Date(d.getFullYear(),d.getMonth(),d.getDate()),to=new Date(d.getFullYear(),d.getMonth(),d.getDate()+1);return `from=${encodeURIComponent(from.toISOString())}&to=${encodeURIComponent(to.toISOString())}`}
function currencyTotals<T>(rows:T[],currency:(row:T)=>string,value:(row:T)=>string){const totals=new Map<string,number>();for(const row of rows)totals.set(currency(row),(totals.get(currency(row))??0)+(Number(value(row))||0));return [...totals.entries()]}
function hasMoney(rows:[string,number][]){return rows.some(([,value])=>Math.abs(value)>0.00001)}

export function DashboardPage({userName,onView,...abilities}:{userName:string;onView:(v:View)=>void}&Abilities) {
 const today=new Intl.DateTimeFormat('ar-u-nu-latn',{weekday:'long',year:'numeric',month:'long',day:'numeric'}).format(new Date())
 return <section className="dashboard-v2">
  <div className="dashboard-hero">
   <div><p className="eyebrow">✦ نظرة تنفيذية مباشرة</p><h1>مرحبًا، {userName}</h1><p>لوحة إدارة المتجر · {today}</p><span className="dashboard-live-caption"><span aria-hidden="true" className="luxe-status-dot"/> بيانات مباشرة من سجلات المتجر</span></div>
   <div className="dashboard-actions">
    {abilities.canSell&&<button className="primary" onClick={()=>onView('pos')}>+ بيع جديد</button>}
    {abilities.canSales&&<button onClick={()=>onView('sales')}>المبيعات</button>}
    {abilities.canPurchase&&<button onClick={()=>onView('purchase-drafts')}>المشتريات</button>}
    {abilities.canInventory&&<button onClick={()=>onView('inventory')}>المخزون</button>}
    {abilities.canReports&&<button onClick={()=>onView('reports')}>كل التقارير</button>}
   </div>
  </div>
  {abilities.canReports?<DailyOperations onView={onView} canProfit={abilities.canProfit} canInventory={abilities.canInventory}/>:abilities.canInventory?<StockOnly onView={onView}/>:<section className="panel dashboard-empty"><h2>ابدأ من الإجراءات السريعة</h2><p>ستظهر هنا مؤشرات التشغيل التي تسمح بها صلاحيات حسابك.</p></section>}
 </section>
}

function DailyOperations({onView,canProfit,canInventory}:{onView:(v:View)=>void;canProfit:boolean;canInventory:boolean}){
 const range=dayRange();const report=useResource<Snapshot>(`/reports/snapshot?${range}`)
 return <>
  <ErrorBox text={report.error}/>
  {report.loading?<div className="panel loading">جارٍ تحميل مؤشرات اليوم…</div>:report.data&&<DailySnapshot data={report.data} onView={onView} canProfit={canProfit}/>} 
  {canInventory&&<InventoryAttention onView={onView}/>} 
 </>
}

function DailySnapshot({data,onView,canProfit}:{data:Snapshot;onView:(v:View)=>void;canProfit:boolean}){
 const sales=data.sales.map(x=>[x.currency,Number(x.netSales)||0] as [string,number])
 const invoices=data.sales.reduce((sum,x)=>sum+x.invoices,0)
 const expenses=currencyTotals(data.expenses,x=>x.currency,x=>x.amount)
 const receivables=currencyTotals(data.receivables,x=>x.currency,x=>x.balance)
 const payables=currencyTotals(data.payables,x=>x.currency,x=>x.balance)
 const variances=data.cash.map(x=>[x.currency,Number(x.variance)||0] as [string,number])
 return <>
  <section className="dashboard-metrics">
   <MetricCard label="صافي مبيعات اليوم" values={sales}/>
   <MetricCard label="عدد الفواتير" number={invoices}/>
   {canProfit?<ProfitCard/>:<MetricCard label="المصروفات اليوم" values={expenses}/>} 
   <MetricCard label="ذمم العملاء الحالية" values={receivables}/>
  </section>
  {data.sales.length>0&&<DailySalesVisual data={data.sales} onView={onView}/>}
  <section className="dashboard-section">
   <div className="dashboard-section-head"><div><p className="eyebrow">المتابعة</p><h2>يحتاج انتباهك</h2></div><button onClick={()=>onView('reports')}>عرض التقارير</button></div>
   <div className="attention-grid">
    <Attention title="ذمم العملاء" values={receivables} empty="لا توجد ذمم عملاء حالية" onClick={()=>onView('customers')}/>
    <Attention title="مستحقات الموردين" values={payables} empty="لا توجد مستحقات موردين حالية" onClick={()=>onView('suppliers')}/>
    <Attention title="فروقات الصندوق" values={variances} empty="لا توجد فروقات صندوق اليوم" warning={hasMoney(variances)} onClick={()=>onView('cash')}/>
    {canProfit&&<Attention title="مصروفات اليوم" values={expenses} empty="لا توجد مصروفات اليوم" onClick={()=>onView('expenses')}/>} 
   </div>
  </section>
 </>
}

/** Bar lengths are visual only; amounts are read from the real report snapshot. */
function DailySalesVisual({data,onView}:{data:Sales[];onView:(view:View)=>void}){
 return <section className="dashboard-section luxe-sales-chart">
  <div className="dashboard-section-head"><div><p className="eyebrow">المبيعات · اليوم</p><h2>مقارنة المبيعات والمرتجعات حسب العملة</h2><p className="muted">كل عملة مستقلة. تمثل الأشرطة إجمالي المبيعات والمرتجعات وصافي المبيعات لليوم فقط.</p></div><button type="button" onClick={()=>onView('reports')}>فتح التقرير التفصيلي</button></div>
  <div className="luxe-chart-grid">{data.map(row=>{
   const values=[Number(row.grossSales),Number(row.returns),Number(row.netSales)]
   const max=Math.max(1,...values.filter(Number.isFinite).map(Math.abs))
   const bars=[{name:'المبيعات',value:row.grossSales,number:values[0],color:'gross'},{name:'المرتجعات',value:row.returns,number:values[1],color:'returns'},{name:'الصافي',value:row.netSales,number:values[2],color:'net'}]
   return <article className="luxe-chart-card" key={row.currency}><div className="luxe-chart-title"><strong><bdi>{row.currency}</bdi></strong><span>{row.invoices} فاتورة</span></div>
    <div className="luxe-chart-bars">{bars.map(bar=><div className="luxe-chart-item" key={bar.name}><div className="luxe-chart-label"><span>{bar.name}</span><strong><Money value={bar.value}/> <bdi>{row.currency}</bdi></strong></div><div className="luxe-chart-track" aria-hidden="true"><div className={`luxe-chart-fill ${bar.color}`} style={{width:`${Number.isFinite(bar.number)?Math.min(100,Math.abs(bar.number)/max*100):0}%`}}/></div></div>)}</div>
   </article>
  })}</div>
 </section>
}

function ProfitCard(){const profit=useResource<Profit[]>(`/reports/profit?${dayRange()}`);const values=(profit.data??[]).map(x=>[x.currency,Number(x.profitAfterExpenses)||0] as [string,number]);return <article className="metric-card accent"><span>الربح بعد المصروفات اليوم</span>{profit.loading?<strong>--</strong>:<CurrencyValues values={values}/>}<small>{profit.error?'تعذر تحميل الربح':'الإيراد ناقص تكلفة البضاعة والمصروفات المسجلة'}</small></article>}

function InventoryAttention({onView}:{onView:(v:View)=>void}){const stock=useResource<Summary>('/inventory/summary');return <section className="dashboard-section inventory-glance"><div className="dashboard-section-head"><div><p className="eyebrow">المخزون</p><h2>حالة المخزون</h2></div><button onClick={()=>onView('inventory')}>فتح المخزون</button></div><ErrorBox text={stock.error}/><div className="inventory-glance-grid"><article><span>القطع المتاحة</span><strong>{stock.loading?'--':stock.data?.availablePieces??'--'}</strong></article><article className={(stock.data?.lowStockVariants??0)>0?'warning-card':''}><span>منخفض المخزون</span><strong>{stock.loading?'--':stock.data?.lowStockVariants??'--'}</strong></article><article><span>المنتجات</span><strong>{stock.loading?'--':stock.data?.products??'--'}</strong></article>{stock.data?.inventoryValue!==undefined&&<article><span>قيمة المخزون</span><strong><Money value={stock.data.inventoryValue}/></strong></article>}</div></section>}

function StockOnly({onView}:{onView:(v:View)=>void}){return <InventoryAttention onView={onView}/>}
function MetricCard({label,number,values}:{label:string;number?:number;values?:[string,number][]}){return <article className="metric-card"><span>{label}</span>{number!==undefined?<strong>{number}</strong>:<CurrencyValues values={values??[]}/>}<small>{localDate(new Date())}</small></article>}
function CurrencyValues({values}:{values:[string,number][]}){return <div className="currency-values">{values.length?values.map(([currency,value])=><strong key={currency}><Money value={value}/> <small>{currency}</small></strong>):<strong>0</strong>}</div>}
function Attention({title,values,empty,warning=false,onClick}:{title:string;values:[string,number][];empty:string;warning?:boolean;onClick:()=>void}){const nonZero=hasMoney(values);return <button className={`attention-card${warning?' warning-card':''}`} onClick={onClick}><span>{title}</span>{nonZero?<CurrencyValues values={values}/>:<strong className="attention-ok">✓</strong>}<small>{nonZero?'اضغط للتفاصيل':empty}</small></button>}
