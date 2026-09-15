import { useRef, useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t } from '../../i18n/ar'
import { ErrorBox, Field, Modal, message, useResource } from '../../components/ui'
import { BarcodeScanner } from '../../components/BarcodeScanner'
import type { Masters,Page,Variant } from './types'
type Device={id:string;imei1:string;imei2:string;serialNumber:string;cost:string}
const blank=():Device=>({id:crypto.randomUUID(),imei1:'',imei2:'',serialNumber:'',cost:''})
export function OpeningForm({onClose,onSaved}:{onClose:()=>void;onSaved:()=>void}) {
 const masters=useResource<Masters>('/catalog/masters');const [search,setSearch]=useState('');const variants=useResource<Page<Variant>>(`/catalog/variants?q=${encodeURIComponent(search)}&size=100`)
 const [variant,setVariant]=useState<Variant|null>(null);const [warehouse,setWarehouse]=useState('');const [quantity,setQuantity]=useState('1');const [cost,setCost]=useState('');const [note,setNote]=useState('');const [units,setUnits]=useState<Device[]>([blank()]);const [busy,setBusy]=useState(false);const [error,setError]=useState('');const [scan,setScan]=useState<{id:string;field:'imei1'|'imei2'|'serialNumber'}|null>(null)
 const request=useRef<{body:string;key:string}|null>(null)
 function patch(id:string,field:keyof Device,value:string){setUnits(old=>old.map(u=>u.id===id?{...u,[field]:value}:u))}
 async function submit(e:FormEvent){e.preventDefault();if(busy||!variant||!warehouse)return;if(!window.confirm(t.confirmOpening))return;setBusy(true);setError('')
  const body=JSON.stringify({variantId:variant.id,warehouseId:warehouse,quantity:variant.tracking==='SERIALIZED'?units.length:Number(quantity),unitCost:variant.tracking==='QUANTITY'?cost:null,note,serials:variant.tracking==='SERIALIZED'?units.map(({id:_,...u})=>u):[]})
  if(request.current?.body!==body)request.current={body,key:crypto.randomUUID()}
  try{await api('/inventory/opening',{method:'POST',headers:{'Idempotency-Key':request.current.key},body});onSaved()}catch(e){setError(message(e))}finally{setBusy(false)}
 }
 return <Modal title={t.opening} busy={busy} onClose={()=>{if(window.confirm(t.discard))onClose()}}><form className="form-stack" onSubmit={submit}><p className="info-box">{t.openingHelp}</p><ErrorBox text={error||masters.error||variants.error}/><fieldset disabled={busy}>
 <Field label={t.search}><input value={search} maxLength={160} onChange={e=>setSearch(e.target.value)}/></Field><Field label={t.products}><select required value={variant?.id||''} onChange={e=>setVariant(variants.data?.items.find(v=>v.id===e.target.value)||null)}><option value="">{t.select}</option>{variant&&!variants.data?.items.some(v=>v.id===variant.id)&&<option value={variant.id}>{variant.productName} - {variant.name}</option>}{variants.data?.items.filter(v=>v.active).map(v=><option value={v.id} key={v.id}>{v.productName} - {v.name} [{v.sku}]</option>)}</select></Field>
 <Field label={t.warehouse}><select required value={warehouse} onChange={e=>setWarehouse(e.target.value)}><option value="">{t.select}</option>{masters.data?.warehouses.map(w=><option value={w.id} key={w.id}>{w.name}</option>)}</select></Field>
 {variant?.tracking==='QUANTITY'&&<div className="form-grid"><Field label={t.quantity}><input required type="number" min="1" max="1000000" step="1" value={quantity} onChange={e=>setQuantity(e.target.value)}/></Field><Field label={t.cost}><input required type="number" min="0.0001" step="0.0001" value={cost} onChange={e=>setCost(e.target.value)}/></Field></div>}
 {variant?.tracking==='SERIALIZED'&&<><h3>{t.serials} ({units.length})</h3>{units.map((u,i)=><section className="device-row" key={u.id}><div className="device-heading"><b>{t.device} {i+1}</b><button type="button" disabled={units.length===1} onClick={()=>setUnits(a=>a.filter(x=>x.id!==u.id))}>{t.remove}</button></div><div className="form-grid">{(['imei1','imei2','serialNumber'] as const).map(field=><Field key={field} label={field==='serialNumber'?'Serial':field==='imei1'?'IMEI 1':'IMEI 2'}><div className="scan-input"><input onKeyDown={e=>{if(e.key==='Enter')e.preventDefault()}} inputMode={field==='serialNumber'?'text':'numeric'} dir="ltr" maxLength={field==='serialNumber'?160:30} value={u[field]} onChange={e=>patch(u.id,field,e.target.value)}/><button type="button" onClick={()=>setScan({id:u.id,field})} aria-label={t.scan}>&#9638;</button></div></Field>)}<Field label={t.cost}><input required type="number" min="0.0001" step="0.0001" value={u.cost} onChange={e=>patch(u.id,'cost',e.target.value)}/></Field></div></section>)}<button type="button" disabled={units.length>=500} onClick={()=>setUnits(a=>[...a,blank()])}>+ {t.addDevice}</button></>}
 <Field label={t.note}><textarea required rows={2} maxLength={500} value={note} onChange={e=>setNote(e.target.value)}/></Field><div className="form-actions"><button className="primary" disabled={!variant||!warehouse}>{busy?t.saving:t.save}</button></div></fieldset></form>
 {scan&&<BarcodeScanner onClose={()=>setScan(null)} onResult={value=>{patch(scan.id,scan.field,value);setScan(null)}}/>}</Modal>
}
