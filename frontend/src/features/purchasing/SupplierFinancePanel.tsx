import { useEffect, useMemo, useState } from 'react'
import { ErrorBox, Field, Modal, Pager, useResource } from '../../components/ui'
import type { Page } from '../catalog/types'
import { api } from '../../api/client'
import { p } from './ar'
import { purchasingError, useSave } from './shared'
import type { PaymentMethod, Supplier, SupplierBalance, SupplierPaymentResult, SupplierStatementEntry } from './types'

export function SupplierFinancePanel({supplier,canPay,onClose}:{supplier:Supplier;canPay:boolean;onClose:()=>void}) {
  const balances=useResource<SupplierBalance[]>(`/suppliers/${supplier.id}/balances`)
  const methods=useResource<PaymentMethod[]>('/payment-methods')
  const [currency,setCurrency]=useState(''),[page,setPage]=useState(0),[showPay,setShowPay]=useState(false),[notice,setNotice]=useState('')
  useEffect(()=>{if(!currency&&balances.data?.length)setCurrency(balances.data[0].currency)},[balances.data,currency])
  const statement=useResource<Page<SupplierStatementEntry>>(currency?`/suppliers/${supplier.id}/statement?currency=${currency}&page=${page}&size=25`:'/suppliers/'+supplier.id+'/statement?currency=XXX&page=0&size=1')
  const current=useMemo(()=>balances.data?.find(b=>b.currency===currency),[balances.data,currency])
  function reload(){balances.reload();statement.reload();setNotice(p.paymentSaved);setShowPay(false)}
  return <Modal title={`${p.supplierAccount}: ${supplier.name}`} onClose={onClose}><div className="purchase-form">
    <ErrorBox text={balances.error||methods.error||(currency?statement.error:'')}/>
    <div className="purchase-heading"><div><h2>{p.balances}</h2><p>{p.balanceHint}</p></div>{canPay&&current&&Number(current.balance)>0&&<button className="primary" onClick={()=>setShowPay(true)}>{p.paySupplier}</button>}</div>
    <p className="purchase-success" role="status">{notice}</p>
    {balances.loading?<p>{p.loading}</p>:balances.data?.length?<div className="purchase-grid">{balances.data.map(b=><button type="button" className={currency===b.currency?'purchase-balance selected':'purchase-balance'} key={b.currency} onClick={()=>{setCurrency(b.currency);setPage(0)}}><small>{b.currency}</small><strong><bdi>{b.balance}</bdi></strong></button>)}</div>:<p>{p.noDebt}</p>}
    {currency&&<><h3>{p.statement} — <bdi>{currency}</bdi></h3>{statement.loading?<p>{p.loading}</p>:statement.data?.items.length?<div className="purchase-table"><table><thead><tr><th>{p.date}</th><th>{p.operation}</th><th>{p.debit}</th><th>{p.credit}</th><th>{p.balance}</th></tr></thead><tbody>{statement.data.items.map(x=><tr key={x.id}><td><bdi>{new Date(x.createdAt).toLocaleString('ar')}</bdi></td><td>{sourceLabel(x.sourceType)}</td><td><bdi>{x.debit}</bdi></td><td><bdi>{x.credit}</bdi></td><td><strong><bdi>{x.balance}</bdi></strong></td></tr>)}</tbody></table></div>:<p>{p.noTransactions}</p>}{statement.data&&<Pager page={page} total={statement.data.total} onChange={setPage}/>}</>}
    {showPay&&current&&<PaymentForm supplier={supplier} currency={currency} balance={current.balance} methods={methods.data??[]} onClose={()=>setShowPay(false)} onDone={reload}/>} 
  </div></Modal>
}
function sourceLabel(type:SupplierStatementEntry['sourceType']){return type==='PURCHASE_RECEIPT'?p.purchaseReceipt:type==='SUPPLIER_PAYMENT'?p.supplierPayment:p.purchaseReturn}
function PaymentForm({supplier,currency,balance,methods,onClose,onDone}:{supplier:Supplier;currency:string;balance:string;methods:PaymentMethod[];onClose:()=>void;onDone:()=>void}) {
  const [method,setMethod]=useState(methods[0]?.id??''),[amount,setAmount]=useState(''),[reference,setReference]=useState(''),[notes,setNotes]=useState('')
  const state=useSave()
  async function submit(e:React.FormEvent){e.preventDefault();const value=Number(amount);if(!method||!Number.isFinite(value)||value<=0||value>Number(balance)){state.setError(p.paymentError);return}
    await state.save<SupplierPaymentResult>(`/suppliers/${supplier.id}/payments`,'POST',{paymentMethodId:method,currency,amount,reference,notes},()=>onDone())}
  return <Modal title={p.paySupplier} onClose={onClose} busy={state.busy}><form className="purchase-form" onSubmit={submit}><ErrorBox text={state.error}/><p>{p.outstanding}: <strong><bdi>{balance} {currency}</bdi></strong></p>
    <Field label={p.paymentMethod}><select required value={method} onChange={e=>setMethod(e.target.value)}>{methods.map(m=><option key={m.id} value={m.id}>{m.name}</option>)}</select></Field>
    <Field label={p.amount}><input required type="number" min="0.0001" step="0.0001" max={balance} dir="ltr" value={amount} onChange={e=>setAmount(e.target.value)}/></Field>
    <Field label={p.reference} hint={p.optional}><input maxLength={160} value={reference} onChange={e=>setReference(e.target.value)}/></Field>
    <Field label={p.notes}><textarea maxLength={1000} value={notes} onChange={e=>setNotes(e.target.value)}/></Field>
    <div className="purchase-actions"><button className="primary" disabled={state.busy}>{state.busy?p.saving:state.uncertain?p.retry:p.confirmPayment}</button><button type="button" onClick={onClose}>{p.close}</button></div></form></Modal>
}

export async function loadSupplierBalances(id:string){try{return await api<SupplierBalance[]>(`/suppliers/${id}/balances`)}catch(e){throw new Error(purchasingError(e))}}
