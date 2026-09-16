import { useEffect,useRef } from 'react'
import { ErrorBox,Modal,useResource } from '../../components/ui'
import type { StoreSettings } from '../settings/types'
import { s } from './ar'
import type { SaleDetail } from './types'

export function SaleReceiptModal({id,onClose}:{id:string;onClose:()=>void}){
 const result=useResource<SaleDetail>(`/sales/${id}`),settings=useResource<StoreSettings>('/settings'),d=result.data,printed=useRef(false)
 useEffect(()=>{if(d&&settings.data?.autoPrintReceipt&&!printed.current){printed.current=true;setTimeout(()=>window.print(),100)}},[d,settings.data])
 return <Modal title={s.saleDone} onClose={onClose}>
  <ErrorBox text={result.error||settings.error}/>
  {result.loading?<p>{s.loading}</p>:d&&<div className="sale-detail">
   <SaleReceipt detail={d} settings={settings.data}/>
   <div className="purchase-actions no-print"><button className="primary" onClick={()=>window.print()}>{s.print}</button><button onClick={onClose}>فاتورة جديدة</button></div>
  </div>}
 </Modal>
}

export function SaleReceipt({detail:d,settings}:{detail:SaleDetail;settings?:StoreSettings}){
 const width=settings?.receiptPaperWidth===58?'receipt-58mm':'receipt-80mm'
 return <div className={`receipt-80mm ${width} print-receipt`}>
  <h2>{settings?.storeName||s.invoice}</h2>
  {settings?.storePhone&&<p className="receipt-center"><bdi>{settings.storePhone}</bdi></p>}{settings?.storeAddress&&<p className="receipt-center">{settings.storeAddress}</p>}
  <p>{s.invoice} <bdi>{d.documentNumber}</bdi></p><p>{d.customerName||s.cashCustomer} · <bdi>{new Date(d.completedAt).toLocaleString('ar')}</bdi></p><p>{d.warehouseName}</p>
  <table><thead><tr><th>{s.products}</th><th>{s.quantity}</th><th>{s.price}</th><th>{s.total}</th></tr></thead><tbody>{d.lines.map(l=><tr key={l.id}><td>{l.description}<small><bdi>{l.sku}</bdi></small>{l.serials.map(x=><small key={x.id}><bdi>{x.imei1||x.serialNumber||x.id}</bdi>{x.returned?' ↩':''}</small>)}</td><td>{l.quantity}</td><td><bdi>{l.unitPrice}</bdi></td><td><bdi>{l.netTotal}</bdi></td></tr>)}</tbody></table>
  <div className="purchase-totals"><span>{s.subtotal}<bdi>{d.subtotal}</bdi></span><span>{s.discount}<bdi>{d.discount}</bdi></span><span>{s.paid}<bdi>{d.paid}</bdi></span><span>{s.balance}<bdi>{d.balance}</bdi></span><strong>{s.total}<bdi>{d.total} {d.currency}</bdi></strong></div>
  {d.payments.map((p,i)=><p key={i}>{p.method}: <bdi>{p.amount}</bdi>{p.reference?<> · <bdi>{p.reference}</bdi></>:null}</p>)}
  <p className="receipt-thanks">{settings?.receiptFooter||'شكرًا لتسوقكم معنا'}</p>
 </div>
}
