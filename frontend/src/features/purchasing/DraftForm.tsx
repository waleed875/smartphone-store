import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { BarcodeScanner } from '../../components/BarcodeScanner'
import { CurrencySelect } from '../../components/CurrencySelect'
import { ErrorBox, Field, Modal, useDebounce, useResource } from '../../components/ui'
import type { Masters, Page, Variant } from '../catalog/types'
import type { StoreSettings } from '../settings/types'
import { p } from './ar'
import { digits, format4, money4, quantity, totals } from './money'
import { Notice, purchasingError, useSave } from './shared'
import type { Draft, DraftInput, EditLine, Supplier } from './types'

function today(){const d=new Date();return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`}
export function DraftForm({initial,onClose,onDone}:{initial?:Draft;onClose:()=>void;onDone:()=>void}) {
  const h=initial?.header
  const [supplierId,setSupplier]=useState(h?.supplierId??''),[supplierName,setSupplierName]=useState(h?.supplierName??'')
  const [supplierQ,setSupplierQ]=useState(''),[productQ,setProductQ]=useState('')
  const [warehouseId,setWarehouse]=useState(h?.warehouseId??''),[documentDate,setDate]=useState(h?.documentDate??today())
  const [currency,setCurrency]=useState(h?.currency??'USD'),[invoice,setInvoice]=useState(h?.supplierInvoice??''),[notes,setNotes]=useState(h?.notes??'')
  const [discount,setDiscount]=useState(h?.discount??'0'),[lines,setLines]=useState<EditLine[]>(initial?.lines.map(l=>({...l,quantity:String(l.quantity)}))??[])
  const [scan,setScan]=useState(false),[dirty,setDirty]=useState(false),[scanningLookup,setScanningLookup]=useState(false)
  const state=useSave(),locked=state.busy||state.uncertain
  const supplierTerm=useDebounce(supplierQ),productTerm=useDebounce(productQ)
  const suppliers=useResource<Page<Supplier>>(`/suppliers?active=true&q=${encodeURIComponent(supplierTerm)}&size=25`)
  const products=useResource<Page<Variant>>(`/catalog/variants?q=${encodeURIComponent(productTerm)}&size=25`)
  const masters=useResource<Masters>('/catalog/masters')
  const settings=useResource<StoreSettings>('/settings')
  useEffect(()=>{if(!h&&settings.data)setCurrency(settings.data.currency)},[h,settings.data])
  const preview=useMemo(()=>{try{return totals(lines,discount)}catch{return null}},[lines,discount])
  function changed(){setDirty(true)}
  function add(v:Variant){
    if(!v.active){state.setError(p.inactiveError);return}
    if(lines.some(l=>l.variantId===v.id))return
    if(lines.length>=100){state.setError(p.fieldsError);return}
    changed();setLines(old=>[...old,{variantId:v.id,description:`${v.productName} / ${v.name}`,sku:v.sku,tracking:v.tracking,quantity:'1',unitCost:''}])
  }
  async function scanned(code:string){setScan(false);setScanningLookup(true);state.setError('');try{add(await api<Variant>(`/catalog/lookup?code=${encodeURIComponent(code)}`))}catch(e){state.setError(purchasingError(e))}finally{setScanningLookup(false)}}
  function close(){if(!state.busy&&(!dirty&&!state.uncertain||window.confirm(p.leave)))onClose()}
  function submit(e:FormEvent){
    e.preventDefault()
    if(!preview||!supplierId||!warehouseId||!currency){state.setError(p.fieldsError);return}
    try {
      const data:DraftInput={supplierId,supplierInvoice:invoice,warehouseId,documentDate,currency,discount:format4(money4(discount)),notes,
        lines:lines.map(l=>({variantId:l.variantId,quantity:quantity(l.quantity),unitCost:format4(money4(l.unitCost,false))}))}
      void state.save<Draft>(h?`/purchase-drafts/${h.id}`:'/purchase-drafts',h?'PUT':'POST',h?{data,version:h.version}:data,onDone)
    } catch{state.setError(p.fieldsError)}
  }
  return <><Modal title={h?p.editDraft:p.addDraft} onClose={close} busy={state.busy}><form className="purchase-form" onSubmit={submit}><Notice/><ErrorBox text={state.error||suppliers.error||products.error||masters.error||settings.error}/>
    <fieldset disabled={locked}><div className="purchase-grid">
      <Field label={p.findSupplier}><input autoFocus maxLength={160} value={supplierQ} onChange={e=>setSupplierQ(e.target.value)}/></Field>
      <Field label={p.supplier}><select required value={supplierId} onChange={e=>{changed();setSupplier(e.target.value);setSupplierName(e.target.selectedOptions[0].text)}}><option value="">{p.choose}</option>
        {supplierId&&!suppliers.data?.items.some(s=>s.id===supplierId)&&<option value={supplierId}>{supplierName}</option>}
        {suppliers.data?.items.map(s=><option key={s.id} value={s.id}>{s.name}</option>)}</select></Field>
      <Field label={p.warehouse}><select required value={warehouseId} onChange={e=>{changed();setWarehouse(e.target.value)}}><option value="">{p.choose}</option>{masters.data?.warehouses.map(w=><option key={w.id} value={w.id}>{w.name}</option>)}</select></Field>
      <Field label={p.invoice} hint={p.optional}><input maxLength={80} value={invoice} onChange={e=>{changed();setInvoice(e.target.value)}}/></Field>
      <Field label={p.date}><input type="date" required min="1900-01-01" max="2200-12-31" value={documentDate} onChange={e=>{changed();setDate(e.target.value)}}/></Field>
      <Field label={p.currency} hint="تستخدم المشتريات عملة المتجر الأساسية لحماية القيود المحاسبية."><CurrencySelect required disabled value={currency} onChange={setCurrency}/></Field>
    </div>{suppliers.data&&suppliers.data.total>25&&<small>{p.limited}</small>}
    <h3>{p.lines}</h3><div className="purchase-toolbar"><input aria-label={p.findProduct} placeholder={p.findProduct} maxLength={160} value={productQ} onChange={e=>setProductQ(e.target.value)}/><button type="button" onClick={()=>setScan(true)} disabled={scanningLookup}>{p.scan}</button></div>
    <div className="purchase-results" aria-label={p.lines}>{products.data?.items.filter(v=>v.active).map(v=><button type="button" key={v.id} disabled={lines.some(l=>l.variantId===v.id)||lines.length>=100} onClick={()=>add(v)}><span>{v.productName} / {v.name}<small><bdi>{v.sku}</bdi></small></span><span>+ {p.add}</span></button>)}</div>
    {products.data&&products.data.total>25&&<small>{p.limited}</small>}
    <div className="purchase-lines">{lines.map((l,index)=><article key={l.variantId}><div className="purchase-line-title"><strong>{l.description}</strong><small><bdi>{l.sku}</bdi></small></div><div className="purchase-line-fields">
      <Field label={p.quantity}><input required dir="ltr" inputMode="numeric" maxLength={7} value={l.quantity} onChange={e=>{changed();setLines(old=>old.map((x,i)=>i===index?{...x,quantity:digits(e.target.value)}:x))}}/></Field>
      <Field label={p.cost}><input required dir="ltr" inputMode="decimal" maxLength={19} value={l.unitCost} onChange={e=>{changed();setLines(old=>old.map((x,i)=>i===index?{...x,unitCost:digits(e.target.value)}:x))}}/></Field>
      <button type="button" className="purchase-danger" onClick={()=>{changed();setLines(old=>old.filter((_,i)=>i!==index))}}>{p.remove}</button>
    </div>{l.tracking==='SERIALIZED'&&<small>{p.serialHint}</small>}</article>)}</div>
    <Field label={p.discount}><input required dir="ltr" inputMode="decimal" maxLength={19} value={discount} onChange={e=>{changed();setDiscount(digits(e.target.value))}}/></Field>
    <Field label={p.notes}><textarea maxLength={1000} rows={3} value={notes} onChange={e=>{changed();setNotes(e.target.value)}}/></Field></fieldset>
    <div className="purchase-totals" aria-live="polite"><span>{p.subtotal}<bdi>{preview?.subtotal??'\u2014'}</bdi></span><strong>{p.total}<bdi>{preview?.total??'\u2014'} {currency}</bdi></strong></div>
    <div className="purchase-actions"><button className="primary" disabled={state.busy||scanningLookup}>{state.busy?p.saving:state.uncertain?p.retry:p.save}</button><button type="button" onClick={close} disabled={state.busy}>{p.close}</button></div>
  </form></Modal>{scan&&<BarcodeScanner onResult={code=>void scanned(code)} onClose={()=>setScan(false)}/>}</>
}
