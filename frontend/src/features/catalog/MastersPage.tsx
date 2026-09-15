import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { ErrorBox, Field, message, useResource } from '../../components/ui'
import { t } from '../../i18n/ar'
import type { Masters } from './types'
export function MastersPage({canCreate}:{canCreate:boolean}) {
 const {data,error,loading,reload}=useResource<Masters>('/catalog/masters');const [kind,setKind]=useState<keyof Masters>('brands');const [name,setName]=useState('');const [busy,setBusy]=useState(false);const [failure,setFailure]=useState('');const [success,setSuccess]=useState('')
 async function submit(e:FormEvent){e.preventDefault();setBusy(true);setFailure('');setSuccess('');try{await api(`/catalog/masters/${kind}`,{method:'POST',body:JSON.stringify({name})});setName('');setSuccess(t.saved);reload()}catch(e){setFailure(message(e))}finally{setBusy(false)}}
 return <><div className="page-heading"><div><p className="eyebrow">{t.products}</p><h1>{t.masters}</h1><p>{t.firstSteps}</p></div></div><ErrorBox text={error||failure}/><p role="status" className="success-text">{success}</p>
 {canCreate&&<form className="panel inline-form" onSubmit={submit}><Field label={t.category}><select value={kind} onChange={e=>setKind(e.target.value as keyof Masters)}><option value="brands">{t.brands}</option><option value="categories">{t.categories}</option><option value="warehouses">{t.warehouses}</option></select></Field><Field label={t.name}><input required maxLength={120} value={name} onChange={e=>setName(e.target.value)}/></Field><button disabled={busy} className="primary">{busy?t.saving:t.add}</button></form>}
 <div className="master-grid">{(['brands','categories','warehouses'] as const).map(key=><section className="panel" key={key}><h2>{t[key]}</h2>{loading?<p>{t.loading}</p>:data?.[key].length?<ul className="master-list">{data[key].map(item=><li key={item.id}>{item.name}</li>)}</ul>:<p className="muted">{t.empty}</p>}</section>)}</div></>
}
