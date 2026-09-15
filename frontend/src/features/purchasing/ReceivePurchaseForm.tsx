import { useState } from 'react'
import { ErrorBox, Field, Modal } from '../../components/ui'
import { p } from './ar'
import { useSave } from './shared'
import type { Draft } from './types'

type Unit={imei1:string;imei2:string;serialNumber:string}
export function ReceivePurchaseForm({draft,onClose,onDone}:{draft:Draft;onClose:()=>void;onDone:()=>void}){
 const serialized=draft.lines.filter(l=>l.tracking==='SERIALIZED')
 const [units,setUnits]=useState<Record<string,Unit[]>>(()=>Object.fromEntries(serialized.map(l=>[l.variantId,Array.from({length:l.quantity},()=>({imei1:'',imei2:'',serialNumber:''}))])))
 const state=useSave()
 function change(variant:string,index:number,key:keyof Unit,value:string){setUnits(old=>({...old,[variant]:old[variant].map((u,i)=>i===index?{...u,[key]:value}:u)}))}
 function submit(e:React.FormEvent){e.preventDefault();state.save(`/purchase-drafts/${draft.header.id}/receive`,'POST',{version:draft.header.version,serializedLines:serialized.map(l=>({variantId:l.variantId,units:units[l.variantId]}))},()=>onDone())}
 return <Modal title={p.receivePurchase} onClose={onClose} busy={state.busy}><form className="purchase-form" onSubmit={submit}><ErrorBox text={state.error}/><p className="purchase-notice">{p.receiveNotice}</p>
  <div className="purchase-grid"><div><small>{p.code}</small><strong><bdi>{draft.header.documentNumber}</bdi></strong></div><div><small>{p.supplier}</small><strong>{draft.header.supplierName}</strong></div><div><small>{p.total}</small><strong><bdi>{draft.header.total} {draft.header.currency}</bdi></strong></div></div>
  {serialized.length===0?<p>{p.quantityOnlyReceive}</p>:serialized.map(line=><section key={line.variantId} className="purchase-serial-section"><h3>{line.description} — {line.quantity}</h3>{units[line.variantId].map((u,i)=><div className="purchase-serial-row" key={i}><strong>{p.device} {i+1}</strong><Field label="IMEI 1"><input dir="ltr" inputMode="numeric" maxLength={15} value={u.imei1} onChange={e=>change(line.variantId,i,'imei1',e.target.value)}/></Field><Field label="IMEI 2"><input dir="ltr" inputMode="numeric" maxLength={15} value={u.imei2} onChange={e=>change(line.variantId,i,'imei2',e.target.value)}/></Field><Field label={p.serial}><input dir="ltr" maxLength={160} value={u.serialNumber} onChange={e=>change(line.variantId,i,'serialNumber',e.target.value)}/></Field></div>)}</section>)}
  <button className="primary" disabled={state.busy}>{state.busy?p.receiving:state.uncertain?p.retry:p.confirmReceive}</button>
 </form></Modal>
}
