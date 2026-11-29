import { useCallback, useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { api, HttpError } from '../api/client'
import { t } from '../i18n/ar'
export function message(error:unknown):string {
  if (error instanceof HttpError) {
    const codes:Record<string,string> = {INVALID_IMEI:t.imeiError,DUPLICATE_IMEI:t.duplicate,DUPLICATE_SERIAL:t.duplicate,DATA_CONFLICT:t.duplicate,OPENING_ALREADY_EXISTS:t.openingExists,STALE_VERSION:t.stale,IDENTIFIER_REQUIRED:t.identifierRequired}
    return codes[error.code] ?? error.message
  }
  return error instanceof TypeError ? t.networkError : error instanceof Error ? error.message : t.error
}
export function useResource<T>(path:string|null) {
  const [data,setData]=useState<T>(); const [error,setError]=useState(''); const [loading,setLoading]=useState(true);const [version,setVersion]=useState(0)
  const reload=useCallback(()=>setVersion(v=>v+1),[])
  useEffect(()=>{if(!path){setData(undefined);setError('');setLoading(false);return}
    const controller=new AbortController();setLoading(true);setError('');
    api<T>(path,{signal:controller.signal}).then(d=>{if(!controller.signal.aborted)setData(d)}).catch(e=>{if(!controller.signal.aborted)setError(message(e))}).finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return ()=>controller.abort()
  },[path,version])
  return {data,error,loading,reload}
}
export function useDebounce(value:string) {const [v,setV]=useState(value);useEffect(()=>{const timer=setTimeout(()=>setV(value),250);return()=>clearTimeout(timer)},[value]);return v}
export function ErrorBox({text}:{text:string}) {return text?<div role="alert" className="error-box">{text}</div>:null}
export function Empty({text=t.empty}:{text?:string}) {return <div className="empty-state"><span aria-hidden="true">&#9671;</span><h3>{text}</h3><p>{t.firstSteps}</p></div>}
export function Field({label,children,hint}:{label:string;children:ReactNode;hint?:string}) {return <label className="field"><span>{label}</span>{children}{hint&&<small>{hint}</small>}</label>}
export function Money({value}:{value:string|number|undefined}) {return <bdi dir="ltr">{value===undefined?'--':new Intl.NumberFormat('ar-u-nu-latn',{maximumFractionDigits:4}).format(Number(value))}</bdi>}
export function Pager({page,total,size=25,onChange}:{page:number;total:number;size?:number;onChange:(page:number)=>void}) {return <div className="pager"><span>{t.total}: {total}</span><div><button disabled={page===0} onClick={()=>onChange(page-1)}>{t.previous}</button><b>{page+1}</b><button disabled={(page+1)*size>=total} onClick={()=>onChange(page+1)}>{t.next}</button></div></div>}
export function Modal({title,onClose,children,busy=false}:{title:string;onClose:()=>void;children:ReactNode;busy?:boolean}) {
  const ref=useRef<HTMLDialogElement>(null);const id=useId();
  useEffect(()=>{ref.current?.showModal();return()=>ref.current?.close()},[])
  return <dialog ref={ref} aria-labelledby={id} onCancel={e=>{e.preventDefault();if(!busy)onClose()}} className="app-dialog">
    <div className="dialog-head"><h2 id={id}>{title}</h2><button type="button" disabled={busy} aria-label={t.close} onClick={onClose}>&#10005;</button></div>{children}
  </dialog>
}
