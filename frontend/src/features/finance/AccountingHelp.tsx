import {useMemo,useState} from 'react'
import {accountingGlossary,accountingGlossaryByKey,type AccountingTermKey} from './accountingGlossary'

/** Accessible contextual help; explanation is displayed on click and keyboard, not just hover. */
export function AccountingHelp({term}:{term:AccountingTermKey}){
 const [visible,setVisible]=useState(false)
 const item=accountingGlossaryByKey[term]
 return <span className="accounting-help">
  <button type="button" className="accounting-help-trigger"
    aria-label={`شرح: ${item.title}`} aria-expanded={visible}
    onClick={()=>setVisible(v=>!v)} title={`ما معنى ${item.title}؟`}>؟</button>
  {visible&&<span className="accounting-help-popover" role="note">
   <strong>{item.title}</strong><span>{item.explanation}</span>
   <small><b>مثال من المتجر:</b> {item.example}</small>
   <button type="button" className="accounting-help-close" onClick={()=>setVisible(false)} aria-label="إغلاق الشرح">إغلاق</button>
  </span>}
 </span>
}

export function AccountingTermLabel({term,children}:{term:AccountingTermKey;children?:string}){
 return <span className="accounting-term-label">{children??accountingGlossaryByKey[term].title}<AccountingHelp term={term}/></span>
}

const categories=['ابدأ من هنا','المبيعات والأرباح','العملاء والموردون','الصندوق','دفاتر المحاسبة'] as const
type Category=typeof categories[number]

export function AccountingGuide({compact=false}:{compact?:boolean}){
 const [open,setOpen]=useState(!compact)
 const [query,setQuery]=useState('')
 const [category,setCategory]=useState<Category|'الكل'>('الكل')
 const results=useMemo(()=>{
  const term=query.trim().toLocaleLowerCase('ar')
  return accountingGlossary.filter(item=>(category==='الكل'||item.category===category)&&(
   !term||[item.title,item.explanation,item.example].some(s=>s.toLocaleLowerCase('ar').includes(term))))
 },[query,category])
 return <section className="accounting-guide" aria-label="دليل المصطلحات المحاسبية للمبتدئين">
  <div className="accounting-guide-heading">
   <div><p className="eyebrow">مساعد الموظف · بالعربية المبسطة</p><h2>افهم الأرقام قبل التعامل معها</h2>
    <p>لا تحتاج إلى دراسة المحاسبة: كل مصطلح هنا مرتبط بمثال من بيع وشراء الهواتف.</p></div>
   <button type="button" aria-expanded={open} onClick={()=>setOpen(v=>!v)}>{open?'إخفاء دليل المصطلحات':'فتح دليل المصطلحات'}</button>
  </div>
  {open&&<>
   <div className="accounting-guide-essential">
    <article><strong>مدين = جهة في القيد، وليس عميلًا عليه دين</strong><span>بيع هاتف نقدًا بـ 100: النقدية <b>مدين 100</b>.</span></article>
    <article><strong>دائن = الجهة المقابلة، وليس المورد دائمًا</strong><span>في البيع نفسه: إيرادات المبيعات <b>دائن 100</b>.</span></article>
    <article><strong>المدين والدائن يتساويان</strong><span>لكنهما لا يحددان الربح؛ الربح يُحسب من المبيعات والتكلفة والمصروفات.</span></article>
   </div>
   <div className="accounting-guide-filters">
    <label>ابحث عن مصطلح<input type="search" value={query} onChange={e=>setQuery(e.target.value)} placeholder="مثال: مدين، مرتجع، الربح…" /></label>
    <label>نوع المصطلحات<select value={category} onChange={e=>setCategory(e.target.value as Category|'الكل')}><option value="الكل">كل المصطلحات</option>{categories.map(c=><option key={c} value={c}>{c}</option>)}</select></label>
   </div>
   <div className="accounting-guide-list" aria-live="polite">
    {results.map(item=><article key={item.key} className="accounting-guide-term">
     <h3>{item.title}</h3><p>{item.explanation}</p><div><strong>مثال عملي:</strong> {item.example}</div>
    </article>)}
    {results.length===0&&<p>لم نجد هذا المصطلح. جرّب البحث بكلمة أقصر.</p>}
   </div>
  </>}
 </section>
}
