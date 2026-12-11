import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { ErrorBox, Field, Modal, message } from '../../components/ui'
import type { SerialItem } from './types'

export function SerialInspectionForm({serial,onClose,onSaved}:{serial:SerialItem;onClose:()=>void;onSaved:()=>void}) {
 const [note,setNote]=useState('')
 const [checked,setChecked]=useState(false)
 const [busy,setBusy]=useState(false)
 const [error,setError]=useState('')
 async function submit(e:FormEvent){
  e.preventDefault()
  if(busy||!checked||note.trim().length<10)return
  setBusy(true);setError('')
  try{
   await api(`/inventory/serials/${serial.id}/release`,{
    method:'POST',body:JSON.stringify({inspectionPassed:true,note:note.trim()})
   })
   onSaved()
  }catch(e){setError(message(e))}finally{setBusy(false)}
 }
 return <Modal title="فحص جهاز مرتجع قبل إعادة البيع" busy={busy} onClose={onClose}>
  <form className="form-stack" onSubmit={submit}>
   <ErrorBox text={error}/>
   <p className="info-box">الجهاز معزول عن البيع حتى يتم فحص حالته فعليًا. هذا الاعتماد لا ينشئ حركة مخزون أو قيدًا ماليًا جديدًا، ولكنه يسجل اسم المسؤول ونتيجة الفحص في سجل التدقيق.</p>
   <Field label="الجهاز"><input disabled value={serial.productName+' / '+serial.variantName}/></Field>
   <Field label="IMEI / الرقم التسلسلي"><input disabled dir="ltr" value={[serial.imei1,serial.imei2,serial.serialNumber].filter(Boolean).join(' / ')}/></Field>
   <Field label="نتيجة الفحص وملاحظاته"><textarea required minLength={10} maxLength={500} rows={3} value={note} onChange={e=>setNote(e.target.value)} placeholder="اذكر نتائج فحص الشاشة والبطارية والحالة العامة"/></Field>
   <label><input type="checkbox" required checked={checked} onChange={e=>setChecked(e.target.checked)}/> أؤكد أنني فحصت الجهاز فعليًا وأنه صالح لإعادة البيع</label>
   <div className="form-actions"><button className="primary" disabled={busy||!checked||note.trim().length<10}>{busy?'جارٍ الاعتماد…':'اعتماد وإتاحته للبيع'}</button><button type="button" disabled={busy} onClick={onClose}>إلغاء</button></div>
  </form>
 </Modal>
}
