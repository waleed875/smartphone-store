import { useRef,useState,type FormEvent } from 'react'
import { api } from '../../api/client'
import { ErrorBox,Field,Modal,message } from '../../components/ui'
import type { Balance } from './types'

type Props={balance:Balance;onClose:()=>void;onSaved:()=>void}
const reasons=[
 'تصحيح جرد',
 'بضاعة موجودة غير مسجلة سابقًا',
 'تسوية مخزون',
 'تعويض نقص سابق',
 'إضافة إدارية معتمدة',
] as const

export function AdjustmentInForm({balance,onClose,onSaved}:Props){
 const [quantity,setQuantity]=useState('1'),[unitCost,setUnitCost]=useState(balance.averageCost||''),[note,setNote]=useState(''),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const request=useRef<{body:string;key:string}|null>(null)
 async function submit(e:FormEvent){
  e.preventDefault();if(busy||!note)return
  const body=JSON.stringify({variantId:balance.variantId,warehouseId:balance.warehouseId,quantity:Number(quantity),unitCost,note})
  if(request.current?.body!==body)request.current={body,key:crypto.randomUUID()}
  setBusy(true);setError('')
  try{await api('/inventory/adjustments/in',{method:'POST',headers:{'Idempotency-Key':request.current.key},body});onSaved()}
  catch(e){setError(message(e))}finally{setBusy(false)}
 }
 return <Modal title={`إضافة كمية - ${balance.productName}`} busy={busy} onClose={onClose}><form className="form-stack" onSubmit={submit}>
  <ErrorBox text={error}/><p className="info-box">سيتم تسجيل العملية كحركة مخزون ADJUSTMENT_IN مع تحديث متوسط التكلفة والقيد المحاسبي. للمشتريات العادية استخدم شاشة المشتريات.</p>
  <div className="form-grid"><Field label="المنتج"><input disabled value={`${balance.productName} / ${balance.variantName}`}/></Field><Field label="المخزن"><input disabled value={balance.warehouseName}/></Field><Field label="الكمية الحالية"><input disabled value={balance.quantity}/></Field><Field label="الكمية المضافة"><input required type="number" min="1" max="1000000" step="1" value={quantity} onChange={e=>setQuantity(e.target.value)}/></Field><Field label="تكلفة الوحدة"><input required type="number" min="0.0001" step="0.0001" value={unitCost} onChange={e=>setUnitCost(e.target.value)}/></Field></div>
  <Field label="سبب الإضافة"><select required value={note} onChange={e=>setNote(e.target.value)}><option value="">اختر سبب الإضافة</option>{reasons.map(reason=><option key={reason} value={reason}>{reason}</option>)}</select></Field>
  <div className="form-actions"><button className="primary" disabled={busy||!quantity||!unitCost||!note}>{busy?'جارٍ الحفظ…':'إضافة الكمية'}</button><button type="button" onClick={onClose}>إلغاء</button></div>
 </form></Modal>
}