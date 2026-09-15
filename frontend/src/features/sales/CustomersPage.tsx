import { useState, type FormEvent } from 'react'
import { ErrorBox, Field, Modal, Pager, useDebounce, useResource } from '../../components/ui'
import type { Page } from '../catalog/types'
import { useSave } from '../purchasing/shared'
import type { Customer,CustomerInput } from './types'
import { s } from './ar'

export function CustomersPage({canManage}:{canManage:boolean}){
 const [q,setQ]=useState(''),[page,setPage]=useState(0),[edit,setEdit]=useState<Customer|null|undefined>(),[notice,setNotice]=useState('');const term=useDebounce(q)
 const result=useResource<Page<Customer>>(`/customers?q=${encodeURIComponent(term)}&page=${page}&size=25`)
 return <section className="purchasing"><div className="purchase-heading"><h1>{s.customers}</h1>{canManage&&<button className="primary" onClick={()=>setEdit(null)}>+ {s.newCustomer}</button>}</div><p className="purchase-success">{notice}</p>
 <div className="purchase-toolbar"><input placeholder={s.search} value={q} onChange={e=>{setQ(e.target.value);setPage(0)}}/><button onClick={result.reload}>{s.refresh}</button></div><ErrorBox text={result.error}/>
 {result.loading?<p>{s.loading}</p>:result.data?.items.length?<div className="purchase-table"><table><thead><tr><th>{s.name}</th><th>{s.code}</th><th>{s.phone}</th><th>{s.whatsapp}</th><th>{s.active}</th><th>{s.edit}</th></tr></thead><tbody>{result.data.items.map(c=><tr key={c.id}><td>{c.name}</td><td><bdi>{c.code}</bdi></td><td><bdi>{c.phone||'—'}</bdi></td><td><bdi>{c.whatsapp||'—'}</bdi></td><td>{c.active?s.active:s.inactive}</td><td>{canManage&&<button onClick={()=>setEdit(c)}>{s.edit}</button>}</td></tr>)}</tbody></table></div>:<p>{s.empty}</p>}
 {result.data&&<Pager page={page} total={result.data.total} onChange={setPage}/>} {edit!==undefined&&<CustomerForm initial={edit} onClose={()=>setEdit(undefined)} onDone={()=>{setEdit(undefined);setNotice(s.saved);result.reload()}}/>}</section>
}
function CustomerForm({initial,onClose,onDone}:{initial:Customer|null;onClose:()=>void;onDone:()=>void}){
 const [data,setData]=useState<CustomerInput>({name:initial?.name??'',phone:initial?.phone??'',whatsapp:initial?.whatsapp??'',address:initial?.address??'',notes:initial?.notes??''}),[active,setActive]=useState(initial?.active??true);const state=useSave()
 const change=(k:keyof CustomerInput,v:string)=>setData(x=>({...x,[k]:v}));function submit(e:FormEvent){e.preventDefault();void state.save<Customer>(initial?`/customers/${initial.id}`:'/customers',initial?'PUT':'POST',initial?{data,active,version:initial.version}:data,onDone)}
 return <Modal title={initial?s.editCustomer:s.newCustomer} onClose={onClose} busy={state.busy}><form className="purchase-form" onSubmit={submit}><ErrorBox text={state.error}/><div className="purchase-grid"><Field label={s.name}><input required maxLength={160} value={data.name} onChange={e=>change('name',e.target.value)}/></Field><Field label={s.phone} hint={s.optional}><input dir="ltr" maxLength={30} value={data.phone} onChange={e=>change('phone',e.target.value)}/></Field><Field label={s.whatsapp} hint={s.optional}><input dir="ltr" maxLength={30} value={data.whatsapp} onChange={e=>change('whatsapp',e.target.value)}/></Field><Field label={s.address}><input maxLength={500} value={data.address} onChange={e=>change('address',e.target.value)}/></Field></div><Field label={s.notes}><textarea maxLength={1000} value={data.notes} onChange={e=>change('notes',e.target.value)}/></Field>{initial&&<label className="purchase-check"><input type="checkbox" checked={active} onChange={e=>setActive(e.target.checked)}/>{s.active}</label>}<div className="purchase-actions"><button className="primary" disabled={state.busy}>{state.busy?s.loading:s.save}</button><button type="button" onClick={onClose}>{s.close}</button></div></form></Modal>
}
