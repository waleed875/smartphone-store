import { useEffect, useRef, useState } from 'react'
import { BrowserMultiFormatReader, type IScannerControls } from '@zxing/browser'
import { t } from '../i18n/ar'
import { ErrorBox, Field, Modal } from './ui'

// The camera is started only after a deliberate click. Video never leaves the device.
export function BarcodeScanner({onResult,onClose}:{onResult:(value:string)=>void;onClose:()=>void}) {
  const video=useRef<HTMLVideoElement>(null);const controls=useRef<IScannerControls|null>(null)
  const stopped=useRef(false); const decoded=useRef(false); const pending=useRef(false)
  const [error,setError]=useState(''); const [active,setActive]=useState(false);const [value,setValue]=useState('')
  useEffect(()=>{stopped.current=false;return()=>{stopped.current=true;controls.current?.stop()}},[])
  function result(text:string){if(decoded.current||stopped.current)return;decoded.current=true;controls.current?.stop();onResult(text)}
  async function start(){
    if(pending.current||active)return;pending.current=true;setError('');setActive(true)
    try {
      if(!window.isSecureContext || !navigator.mediaDevices || !video.current)throw new Error('camera')
      const reader=new BrowserMultiFormatReader()
      const stream=await reader.decodeFromConstraints({video:{facingMode:{ideal:'environment'}},audio:false},video.current,(r)=>{if(r)result(r.getText())})
      controls.current=stream;if(stopped.current||decoded.current)stream.stop()
    } catch {if(!stopped.current){setError(t.cameraError);setActive(false)}} finally {pending.current=false}
  }
  return <Modal title={t.scan} onClose={onClose}><div className="form-stack"><p className="muted">{t.cameraHint}</p>
    <video ref={video} muted playsInline className="scanner-video" aria-label={t.scan}/><ErrorBox text={error}/>
    {!active&&<button className="primary" onClick={()=>void start()}>{t.startCamera}</button>}
    <form onSubmit={e=>{e.preventDefault();if(value.trim())result(value.trim())}}><Field label={t.barcode} hint={t.codeHint}><input autoFocus required dir="ltr" maxLength={160} value={value} onChange={e=>setValue(e.target.value)}/></Field><button className="primary">{t.useCode}</button></form>
  </div></Modal>
}
