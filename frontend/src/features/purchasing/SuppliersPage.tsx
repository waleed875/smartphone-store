import { useState, type FormEvent } from 'react'
import { ErrorBox, Field, Modal, Pager, useDebounce, useResource } from '../../components/ui'
import type { Page } from '../catalog/types'
import { p } from './ar'
import { Blank, useSave } from './shared'
import { SupplierFinancePanel } from './SupplierFinancePanel'
import type { Supplier, SupplierInput } from './types'
import './purchasing.css'

export function SuppliersPage({canManage,canFinance,canPay}:{canManage:boolean;canFinance:boolean;canPay:boolean}) {
  const [q,setQ]=useState(''),[active,setActive]=useState(''),[page,setPage]=useState(0)
  const [edit,setEdit]=useState<Supplier|null|undefined>(),[finance,setFinance]=useState<Supplier|undefined>(),[notice,setNotice]=useState('')
  const term=useDebounce(q)
  const result=useResource<Page<Supplier>>(`/suppliers?q=${encodeURIComponent(term)}&page=${page}&size=25${active?'&active='+active:''}`)
  return <section className="purchasing">
    <div className="purchase-heading"><div><h1>{p.suppliers}</h1><p>{p.supplierSubtitle}</p></div>
      {canManage&&<button className="primary" onClick={()=>{setNotice('');setEdit(null)}}>+ {p.addSupplier}</button>}</div>
    <p className="purchase-notice">{p.noBalances}</p><p role="status" className="purchase-success">{notice}</p>
    <div className="purchase-toolbar"><input aria-label={p.search} placeholder={p.search} value={q} maxLength={160} onChange={e=>{setQ(e.target.value);setPage(0)}}/>
      <select aria-label={p.status} value={active} onChange={e=>{setActive(e.target.value);setPage(0)}}><option value="">{p.all}</option><option value="true">{p.active}</option><option value="false">{p.inactive}</option></select>
      <button onClick={result.reload}>{p.refresh}</button></div><ErrorBox text={result.error}/>
    {result.loading?<p role="status">{p.loading}</p>:result.data?.items.length?<div className="purchase-table"><table><thead><tr><th>{p.name}</th><th>{p.code}</th><th>{p.phone}</th><th>{p.contact}</th><th>{p.status}</th><th>{p.account}</th><th>{p.edit}</th></tr></thead><tbody>
      {result.data.items.map(s=><tr key={s.id}><td><strong>{s.name}</strong><small>{s.address}</small></td><td><bdi>{s.code}</bdi></td><td><bdi>{s.phone||'—'}</bdi></td><td>{s.contactName||'—'}</td><td><span className={s.active?'purchase-badge':'purchase-badge muted'}>{s.active?p.active:p.inactive}</span></td><td>{canFinance&&<button onClick={()=>setFinance(s)}>{p.supplierAccount}</button>}</td><td>{canManage&&<button onClick={()=>setEdit(s)}>{p.edit}</button>}</td></tr>)}
    </tbody></table></div>:<Blank/>}
    {result.data&&<Pager page={page} total={result.data.total} onChange={setPage}/>}
    {edit!==undefined&&<SupplierForm initial={edit} onClose={()=>{setEdit(undefined);result.reload()}} onDone={()=>{setEdit(undefined);setNotice(p.saved);result.reload()}}/>}
    {finance&&<SupplierFinancePanel supplier={finance} canPay={canPay} onClose={()=>{setFinance(undefined);result.reload()}}/>}
  </section>
}
function SupplierForm({initial,onClose,onDone}:{initial:Supplier|null;onClose:()=>void;onDone:()=>void}) {
  const [data,setData]=useState<SupplierInput>({name:initial?.name??'',contactName:initial?.contactName??'',phone:initial?.phone??'',email:initial?.email??'',address:initial?.address??'',notes:initial?.notes??''})
  const [active,setActive]=useState(initial?.active??true),[dirty,setDirty]=useState(false)
  const state=useSave()
  function change(key:keyof SupplierInput,value:string){setDirty(true);setData(old=>({...old,[key]:value}))}
  function close(){if(!state.busy&&(!dirty&&!state.uncertain||window.confirm(p.leave)))onClose()}
  function submit(e:FormEvent){e.preventDefault();void state.save<Supplier>(initial?`/suppliers/${initial.id}`:'/suppliers',initial?'PUT':'POST',initial?{data,active,version:initial.version}:data,onDone)}
  return <Modal title={initial?p.editSupplier:p.addSupplier} onClose={close} busy={state.busy}>
    <form className="purchase-form" onSubmit={submit}><ErrorBox text={state.error}/><fieldset disabled={state.busy||state.uncertain}><div className="purchase-grid">
      <Field label={p.name}><input autoFocus required maxLength={160} value={data.name} onChange={e=>change('name',e.target.value)}/></Field>
      <Field label={p.contact} hint={p.optional}><input maxLength={160} value={data.contactName} onChange={e=>change('contactName',e.target.value)}/></Field>
      <Field label={p.phone} hint={p.optional}><input type="tel" dir="ltr" maxLength={30} value={data.phone} onChange={e=>change('phone',e.target.value)}/></Field>
      <Field label={p.email} hint={p.optional}><input type="email" dir="ltr" maxLength={200} value={data.email} onChange={e=>change('email',e.target.value)}/></Field>
    </div><Field label={p.address}><input maxLength={500} value={data.address} onChange={e=>change('address',e.target.value)}/></Field>
    <Field label={p.notes}><textarea maxLength={1000} rows={3} value={data.notes} onChange={e=>change('notes',e.target.value)}/></Field>
    {initial&&<label className="purchase-check"><input type="checkbox" checked={active} onChange={e=>{setDirty(true);setActive(e.target.checked)}}/>{p.active}</label>}
    </fieldset><div className="purchase-actions"><button className="primary" disabled={state.busy}>{state.busy?p.saving:state.uncertain?p.retry:p.save}</button><button type="button" onClick={close} disabled={state.busy}>{p.close}</button></div></form>
  </Modal>
}
