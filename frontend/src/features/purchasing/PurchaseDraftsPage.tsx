import { useState } from 'react'
import { ErrorBox, Field, Modal, Pager, useDebounce, useResource } from '../../components/ui'
import type { Page } from '../catalog/types'
import { DraftForm } from './DraftForm'
import { ReceivePurchaseForm } from './ReceivePurchaseForm'
import { ReturnPurchaseForm } from './ReturnPurchaseForm'
import { Blank, Notice, useSave } from './shared'
import { p } from './ar'
import type { Draft, DraftHeader } from './types'
import './purchasing.css'

export function PurchaseDraftsPage({canEdit,canApprove}:{canEdit:boolean;canApprove:boolean}) {
  const [q,setQ]=useState(''),[status,setStatus]=useState(''),[page,setPage]=useState(0)
  const [create,setCreate]=useState(false),[selected,setSelected]=useState<string>(),[notice,setNotice]=useState('')
  const term=useDebounce(q)
  const result=useResource<Page<DraftHeader>>(`/purchase-drafts?q=${encodeURIComponent(term)}&status=${status}&page=${page}&size=25`)
  function updated(text:string=p.saved){setCreate(false);setSelected(undefined);setNotice(text);result.reload()}
  const label=(s:DraftHeader['status'])=>s==='DRAFT'?p.draft:s==='CANCELLED'?p.cancelled:p.received
  return <section className="purchasing"><div className="purchase-heading"><div><h1>{p.purchases}</h1></div>{canEdit&&<button className="primary" onClick={()=>setCreate(true)}>+ {p.addDraft}</button>}</div><Notice/>
    <p className="purchase-success" role="status">{notice}</p><div className="purchase-toolbar"><input aria-label={p.search} placeholder={p.search} maxLength={160} value={q} onChange={e=>{setQ(e.target.value);setPage(0)}}/>
    <select aria-label={p.status} value={status} onChange={e=>{setStatus(e.target.value);setPage(0)}}><option value="">{p.all}</option><option value="DRAFT">{p.draft}</option><option value="RECEIVED">{p.received}</option><option value="CANCELLED">{p.cancelled}</option></select><button onClick={result.reload}>{p.refresh}</button></div>
    <ErrorBox text={result.error}/>{result.loading?<p role="status">{p.loading}</p>:result.data?.items.length?<div className="purchase-table"><table><thead><tr><th>{p.code}</th><th>{p.supplier}</th><th>{p.date}</th><th>{p.status}</th><th>{p.total}</th><th>{p.details}</th></tr></thead><tbody>{result.data.items.map(d=><tr key={d.id}><td><bdi>{d.documentNumber}</bdi></td><td>{d.supplierName}</td><td><bdi>{d.documentDate}</bdi></td><td><span className="purchase-badge">{label(d.status)}</span></td><td><bdi>{d.total} {d.currency}</bdi></td><td><button onClick={()=>setSelected(d.id)}>{p.view}</button></td></tr>)}</tbody></table></div>:<Blank/>}
    {result.data&&<Pager page={page} total={result.data.total} onChange={setPage}/>}
    {create&&<DraftForm onClose={()=>{setCreate(false);result.reload()}} onDone={()=>updated()}/>} {selected&&<DraftDetail id={selected} canEdit={canEdit} canApprove={canApprove} onClose={()=>{setSelected(undefined);result.reload()}} onDone={updated}/>} 
  </section>
}
function DraftDetail({id,canEdit,canApprove,onClose,onDone}:{id:string;canEdit:boolean;canApprove:boolean;onClose:()=>void;onDone:(text?:string)=>void}) {
  const result=useResource<Draft>(`/purchase-drafts/${id}`)
  const [edit,setEdit]=useState(false),[cancel,setCancel]=useState(false),[receive,setReceive]=useState(false),[returning,setReturning]=useState(false),[reason,setReason]=useState('')
  const state=useSave(),d=result.data
  if(edit&&d)return <DraftForm initial={d} onClose={()=>{setEdit(false);result.reload()}} onDone={()=>onDone()}/>
  if(receive&&d)return <ReceivePurchaseForm draft={d} onClose={()=>setReceive(false)} onDone={()=>onDone(p.receivedSuccess)}/>
  if(returning&&d)return <ReturnPurchaseForm draftId={d.header.id} onClose={()=>setReturning(false)} onDone={()=>onDone(p.returnSuccess)}/>
  const editable=canEdit&&d?.header.status==='DRAFT',receivable=canApprove&&d?.header.status==='DRAFT',returnable=canApprove&&d?.header.status==='RECEIVED'
  const statusLabel=d?.header.status==='DRAFT'?p.draft:d?.header.status==='CANCELLED'?p.cancelled:p.received
  return <Modal title={p.details} onClose={onClose} busy={state.busy}><div className="purchase-form"><ErrorBox text={result.error||state.error}/>{result.loading?<p>{p.loading}</p>:d&&<>
    <Notice/><div className="purchase-grid"><div><small>{p.code}</small><strong><bdi>{d.header.documentNumber}</bdi></strong></div><div><small>{p.supplier}</small><strong>{d.header.supplierName}</strong></div><div><small>{p.warehouse}</small><strong>{d.header.warehouseName}</strong></div><div><small>{p.date}</small><strong><bdi>{d.header.documentDate}</bdi></strong></div><div><small>{p.invoice}</small><strong><bdi>{d.header.supplierInvoice||'—'}</bdi></strong></div><div><small>{p.status}</small><strong>{statusLabel}</strong></div></div>
    <div className="purchase-table"><table><thead><tr><th>{p.product}</th><th>{p.quantity}</th><th>{p.cost}</th><th>{p.subtotal}</th></tr></thead><tbody>{d.lines.map(l=><tr key={l.id}><td>{l.description}<small><bdi>{l.sku}</bdi></small></td><td>{l.quantity}</td><td><bdi>{l.unitCost}</bdi></td><td><bdi>{l.lineTotal}</bdi></td></tr>)}</tbody></table></div>
    <div className="purchase-totals"><span>{p.discount}<bdi>{d.header.discount}</bdi></span><strong>{p.total}<bdi>{d.header.total} {d.header.currency}</bdi></strong></div><p>{d.header.notes}</p>{d.header.cancelReason&&<p>{p.reason}: {d.header.cancelReason}</p>}
    {(editable||receivable||returnable)&&!cancel&&<div className="purchase-actions">{receivable&&<button className="primary" onClick={()=>setReceive(true)}>{p.receivePurchase}</button>}{returnable&&<button className="purchase-danger" onClick={()=>setReturning(true)}>{p.purchaseReturn}</button>}{editable&&<button onClick={()=>setEdit(true)}>{p.edit}</button>}{editable&&<button className="purchase-danger" onClick={()=>setCancel(true)}>{p.cancel}</button>}</div>}
    {editable&&cancel&&<form onSubmit={e=>{e.preventDefault();void state.save<Draft>(`/purchase-drafts/${id}/cancel`,'POST',{version:d.header.version,reason},()=>onDone())}}><Field label={p.reason}><textarea required maxLength={500} value={reason} disabled={state.busy||state.uncertain} onChange={e=>setReason(e.target.value)}/></Field><button className="purchase-danger" disabled={state.busy}>{state.uncertain?p.retry:p.cancel}</button></form>}
  </>}</div></Modal>
}
