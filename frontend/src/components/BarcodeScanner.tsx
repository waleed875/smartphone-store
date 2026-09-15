import { useEffect, useRef, useState } from 'react'
import { BrowserMultiFormatReader, type IScannerControls } from '@zxing/browser'
import { t } from '../i18n/ar'
import { ErrorBox, Field, Modal } from './ui'

function cameraMessage(error:unknown){
 if(!window.isSecureContext)return 'الكاميرا تحتاج إلى اتصال HTTPS أو localhost.'
 if(!navigator.mediaDevices?.getUserMedia)return 'هذا المتصفح لا يدعم الوصول إلى الكاميرا.'
 const name=error instanceof DOMException?error.name:''
 if(name==='NotAllowedError'||name==='SecurityError')return 'تم رفض إذن الكاميرا. اسمح بالكاميرا من إعدادات المتصفح ثم أعد المحاولة.'
 if(name==='NotFoundError'||name==='OverconstrainedError')return 'لم يتم العثور على كاميرا خلفية مناسبة.'
 if(name==='NotReadableError')return 'الكاميرا مستخدمة من تطبيق آخر أو يتعذر تشغيلها الآن.'
 return t.cameraError
}

// The camera is started only after a deliberate click. Video never leaves the device.
export function BarcodeScanner({onResult,onClose}:{onResult:(value:string)=>void;onClose:()=>void}) {
  const video=useRef<HTMLVideoElement>(null);const controls=useRef<IScannerControls|null>(null)
  const stopped=useRef(false); const decoded=useRef(false); const pending=useRef(false)
  const [error,setError]=useState(''); const [active,setActive]=useState(false);const [value,setValue]=useState('')
  useEffect(()=>{stopped.current=false;return()=>{stopped.current=true;controls.current?.stop()}},[])
  function result(text:string){const code=text.trim();if(!code||decoded.current||stopped.current)return;decoded.current=true;controls.current?.stop();onResult(code)}
  async function start(){
    if(pending.current||active)return;pending.current=true;setError('')
    try {
      if(!window.isSecureContext||!navigator.mediaDevices?.getUserMedia||!video.current)throw new DOMException('Camera unavailable','SecurityError')
      setActive(true)
      const reader=new BrowserMultiFormatReader()
      const stream=await reader.decodeFromConstraints({video:{facingMode:{ideal:'environment'}},audio:false},video.current,(r)=>{if(r)result(r.getText())})
      controls.current=stream;if(stopped.current||decoded.current)stream.stop()
    } catch(e) {if(!stopped.current){setError(cameraMessage(e));setActive(false)}} finally {pending.current=false}
  }
  return <Modal title={t.scan} onClose={onClose}><div className="form-stack"><p className="muted">وجّه الكاميرا إلى الباركود أو IMEI. يمكنك دائمًا إدخال الرمز يدويًا.</p>
    <video ref={video} muted playsInline className="scanner-video" aria-label={t.scan}/><ErrorBox text={error}/>
    {!active&&<button className="primary" onClick={()=>void start()}>{t.startCamera}</button>}
    <form onSubmit={e=>{e.preventDefault();result(value)}}><Field label={t.barcode} hint="يدعم الباركود وSKU وIMEI والرقم التسلسلي"><input autoFocus={!active} required dir="ltr" maxLength={160} value={value} onChange={e=>setValue(e.target.value)}/></Field><button className="primary">{t.useCode}</button></form>
  </div></Modal>
}
