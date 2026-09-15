import { useRef, useState } from 'react'
import { api, HttpError } from '../../api/client'
import { message } from '../../components/ui'
import { p } from './ar'

export function purchasingError(error: unknown) {
  if (error instanceof HttpError) {
    const known: Record<string,string>={
      STALE_VERSION:p.stale, DUPLICATE_SUPPLIER_INVOICE:p.duplicate,
      INACTIVE_SUPPLIER:p.inactiveError, INACTIVE_PRODUCT:p.inactiveError,
      DRAFT_NOT_EDITABLE:p.notEditable,
    }
    if (known[error.code]) return known[error.code]
    if (error.status===400) return p.fieldsError
  }
  return message(error)
}
// After an ambiguous network failure, retry the identical request, not edited data.
export function useSave() {
  const key=useRef(crypto.randomUUID())
  const frozen=useRef<{path:string;method:string;body:string}|null>(null)
  const inFlight=useRef(false)
  const [busy,setBusy]=useState(false),[uncertain,setUncertain]=useState(false),[error,setError]=useState('')
  async function save<T>(path:string,method:string,data:unknown,onDone:(value:T)=>void) {
    if(inFlight.current)return
    frozen.current??={path,method,body:JSON.stringify(data)}
    const request=frozen.current
    inFlight.current=true;setBusy(true);setError('')
    try {
      const response=await api<T>(request.path,{method:request.method,headers:{'Idempotency-Key':key.current},body:request.body})
      frozen.current=null;setUncertain(false);onDone(response)
    } catch(e) {
      if(e instanceof HttpError && e.status<500) {frozen.current=null;setUncertain(false);setError(purchasingError(e))}
      else {setUncertain(true);setError(p.uncertain)}
    } finally {inFlight.current=false;setBusy(false)}
  }
  return {save,busy,uncertain,error,setError}
}
export function Blank(){return <p className="purchase-blank">{p.empty}</p>}
export function Notice(){return <p className="purchase-notice">{p.draftNotice}</p>}
