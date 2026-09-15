import { useMemo, useState } from 'react'
import { ErrorBox, Field, Modal, useResource } from '../../components/ui'
import { p } from './ar'
import { useSave } from './shared'
import type { PurchaseReturnResult, ReceiptDetail } from './types'

export function ReturnPurchaseForm({draftId,onClose,onDone}:{draftId:string;onClose:()=>void;onDone:()=>void}) {
  const receipt=useResource<ReceiptDetail>(`/purchase-drafts/${draftId}/receipt`)
  const [qty,setQty]=useState<Record<string,string>>({}),[serials,setSerials]=useState<Record<string,string[]>>({}),[notes,setNotes]=useState('')
  const state=useSave()
  const lines=useMemo(()=>receipt.data?.lines??[],[receipt.data])
  function toggle(line:string,id:string,checked:boolean){setSerials(old=>({...old,[line]:checked?[...(old[line]??[]),id]:(old[line]??[]).filter(x=>x!==id)}))}
  function submit(e:React.FormEvent){e.preventDefault();if(!receipt.data)return
    const payload=lines.flatMap(line=>{
      if(line.tracking==='SERIALIZED'){const ids=serials[line.id]??[];return ids.length?[{receiptLineId:line.id,quantity:ids.length,serialItemIds:ids}]:[]}
      const n=Number(qty[line.id]??0),remaining=line.quantity-line.returnedQuantity;return Number.isInteger(n)&&n>0&&n<=remaining?[{receiptLineId:line.id,quantity:n,serialItemIds:[]}]:[]
    })
    if(!payload.length){state.setError(p.returnSelectError);return}
    void state.save<PurchaseReturnResult>(`/purchase-receipts/${receipt.data.id}/returns`,'POST',{notes,lines:payload},()=>onDone())
  }
  return <Modal title={p.purchaseReturn} onClose={onClose} busy={state.busy}><form className="purchase-form" onSubmit={submit}><ErrorBox text={receipt.error||state.error}/>
    <p className="purchase-notice">{p.returnNotice}</p>{receipt.loading?<p>{p.loading}</p>:receipt.data&&<>
      <div className="purchase-grid"><div><small>{p.code}</small><strong><bdi>{receipt.data.receiptNumber}</bdi></strong></div><div><small>{p.supplier}</small><strong>{receipt.data.supplierName}</strong></div></div>
      {lines.map(line=>{const remaining=line.quantity-line.returnedQuantity;return <div className="return-line" key={line.id}><h3>{line.description}</h3><p>{p.remainingReturn}: {remaining}</p>
        {line.tracking==='QUANTITY'?<Field label={p.returnQuantity}><input type="number" min="0" max={remaining} step="1" value={qty[line.id]??''} onChange={e=>setQty(old=>({...old,[line.id]:e.target.value}))}/></Field>:
        <div className="serial-return-list">{line.serials.map(s=><label key={s.id} className="purchase-check"><input type="checkbox" disabled={s.status!=='AVAILABLE'} checked={(serials[line.id]??[]).includes(s.id)} onChange={e=>toggle(line.id,s.id,e.target.checked)}/><span><bdi>{s.imei1||s.serialNumber||s.id}</bdi>{s.imei2&&<small><bdi>{s.imei2}</bdi></small>} {s.status!=='AVAILABLE'&&<small>{p.notReturnable}</small>}</span></label>)}</div>}
      </div>})}
      <Field label={p.notes}><textarea maxLength={1000} value={notes} onChange={e=>setNotes(e.target.value)}/></Field>
      <div className="purchase-actions"><button className="purchase-danger" disabled={state.busy}>{state.busy?p.saving:state.uncertain?p.retry:p.confirmReturn}</button><button type="button" onClick={onClose}>{p.close}</button></div>
    </>}</form></Modal>
}
