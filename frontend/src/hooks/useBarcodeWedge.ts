import { useEffect, useRef } from 'react'

const MAX_GAP_MS=80
const RESET_AFTER_MS=180
const MIN_LENGTH=5

function editable(target:EventTarget|null){
 const el=target as HTMLElement|null
 if(!el)return false
 const tag=el.tagName
 return el.isContentEditable||tag==='INPUT'||tag==='TEXTAREA'||tag==='SELECT'
}

export function useBarcodeWedge(onCode:(code:string)=>void,enabled=true){
 const handler=useRef(onCode);handler.current=onCode
 useEffect(()=>{
  if(!enabled)return
  let buffer='',last=0,timer:number|undefined
  const reset=()=>{buffer='';last=0;if(timer!==undefined){window.clearTimeout(timer);timer=undefined}}
  const arm=()=>{if(timer!==undefined)window.clearTimeout(timer);timer=window.setTimeout(reset,RESET_AFTER_MS)}
  const keydown=(e:KeyboardEvent)=>{
   if(editable(e.target)||e.ctrlKey||e.altKey||e.metaKey)return
   const now=performance.now()
   if(e.key==='Escape'){reset();return}
   if(e.key==='Enter'){
    const code=buffer.trim();reset()
    if(code.length>=MIN_LENGTH){e.preventDefault();handler.current(code)}
    return
   }
   if(e.key.length!==1)return
   if(last&&now-last>MAX_GAP_MS)buffer=''
   buffer+=e.key;last=now;arm()
  }
  window.addEventListener('keydown',keydown,{capture:true})
  return()=>{window.removeEventListener('keydown',keydown,{capture:true});reset()}
 },[enabled])
}
