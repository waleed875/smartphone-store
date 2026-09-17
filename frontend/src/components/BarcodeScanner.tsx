import { useState, type FormEvent } from 'react'
import { Modal } from './ui'

export function BarcodeScanner({onClose,onResult}:{onClose:()=>void;onResult:(value:string)=>void}) {
  const [value,setValue]=useState('')
  function submit(e:FormEvent){
    e.preventDefault()
    const code=value.trim()
    if(code)onResult(code)
  }
  return <Modal title="قراءة باركود / IMEI بقارئ USB" onClose={onClose}>
    <form className="form-stack" onSubmit={submit}>
      <p className="info-box">استخدم قارئ الباركود USB أو اكتب الرمز يدويًا. لا يتم استخدام الكاميرا في النظام.</p>
      <label className="field"><span>الباركود / IMEI / Serial</span><input autoFocus dir="ltr" value={value} onChange={e=>setValue(e.target.value)} placeholder="امسح بالقارئ أو اكتب الرمز"/></label>
      <div className="form-actions"><button className="primary" disabled={!value.trim()}>اعتماد الرمز</button><button type="button" onClick={onClose}>إلغاء</button></div>
    </form>
  </Modal>
}
