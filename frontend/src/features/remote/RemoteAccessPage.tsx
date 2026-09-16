import { useEffect,useState } from 'react'
import { api } from '../../api/client'
import { ErrorBox } from '../../components/ui'

type RemoteAccessStatus={
 installed:boolean;connected:boolean;enabled:boolean;url?:string|null;dnsName?:string|null;qrDataUri?:string|null;backendState?:string|null;loginUrl?:string|null;message:string
}

export function RemoteAccessPage(){
 const [status,setStatus]=useState<RemoteAccessStatus|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false),[copied,setCopied]=useState(false)
 async function load(){setError('');try{setStatus(await api<RemoteAccessStatus>('/remote-access/status'))}catch(e){setError(e instanceof Error?e.message:'تعذر فحص ربط الهاتف.')}}
 useEffect(()=>{void load()},[])
 async function connect(){setBusy(true);setError('');try{setStatus(await api<RemoteAccessStatus>('/remote-access/connect',{method:'POST'}))}catch(e){setError(e instanceof Error?e.message:'تعذر الاتصال بـ Tailscale.')}finally{setBusy(false)}}
 async function enable(){setBusy(true);setError('');try{setStatus(await api<RemoteAccessStatus>('/remote-access/enable',{method:'POST'}))}catch(e){setError(e instanceof Error?e.message:'تعذر تفعيل ربط الهاتف.')}finally{setBusy(false)}}
 async function copy(){if(!status?.url)return;await navigator.clipboard.writeText(status.url);setCopied(true);setTimeout(()=>setCopied(false),1600)}
 const state=!status?'جارٍ الفحص…':!status.installed?'Tailscale غير مثبت':!status.connected?'Tailscale غير متصل':status.enabled?'الهاتف جاهز':'جاهز للتفعيل'
 return <section>
  <div className="page-heading"><div><p className="eyebrow">اتصال آمن عبر Tailscale</p><h1>ربط الهاتف</h1><p>اربط هاتفك بالمتجر من نفس الصفحة. لا يتم فتح قاعدة البيانات أو نشر الموقع على الإنترنت العام.</p></div><button className="secondary" disabled={busy} onClick={()=>void load()}>إعادة الفحص</button></div>
  <ErrorBox text={error}/>
  <div className="stats-grid"><article className="stat-card accent"><span>الحالة</span><strong style={{fontSize:22}}>{state}</strong><small>{status?.message??'يتم التحقق من Tailscale.'}</small></article><article className="stat-card"><span>الحماية</span><strong style={{fontSize:22}}>HTTPS</strong><small>الوصول لأجهزة شبكة Tailscale فقط</small></article><article className="stat-card"><span>قاعدة البيانات</span><strong style={{fontSize:22}}>محلية</strong><small>PostgreSQL لا يتم نشره للهاتف</small></article></div>
  <div className="panel form-stack">
   {!status?.installed&&<><h2>1. ثبّت Tailscale</h2><p className="muted">ثبّت Tailscale على الكمبيوتر والهاتف، ثم ارجع لهذه الصفحة واضغط إعادة الفحص.</p></>}
   {status?.installed&&!status.connected&&<><h2>1. اتصل بـ Tailscale</h2><p className="muted">اضغط الزر التالي وسيحاول البرنامج تشغيل الاتصال وتسجيل الدخول تلقائيًا عند الحاجة.</p><div className="form-actions"><button className="primary" disabled={busy} onClick={()=>void connect()}>{busy?'جارٍ الاتصال…':'اتصال بـ Tailscale'}</button></div>{status.loginUrl&&<div className="panel" style={{marginTop:16}}><strong>يلزم تسجيل الدخول</strong><p className="muted" style={{margin:'8px 0 14px'}}>افتح رابط تسجيل الدخول، أكمل المصادقة، ثم عد واضغط إعادة الفحص.</p><a href={status.loginUrl} target="_blank" rel="noreferrer"><button type="button" className="primary">فتح تسجيل الدخول إلى Tailscale</button></a></div>}{status.backendState&&<p className="muted" style={{marginTop:12}}>حالة Tailscale: <bdi>{status.backendState}</bdi></p>}</>}
   {status?.installed&&status.connected&&!status.enabled&&<><h2>2. فعّل ربط الهاتف</h2><p className="muted">الاتصال بـ Tailscale يعمل. اضغط الزر التالي مرة واحدة وسيجهز البرنامج HTTPS ورابط الهاتف تلقائيًا.</p><div className="form-actions"><button className="primary" disabled={busy} onClick={()=>void enable()}>{busy?'جارٍ التفعيل…':'تفعيل ربط الهاتف'}</button></div></>}
   {status?.enabled&&status.url&&<><h2>الهاتف جاهز</h2><p className="muted">افتح Tailscale على الهاتف ثم امسح الرمز بالكاميرا، أو انسخ الرابط وافتحه في المتصفح.</p><div style={{display:'flex',gap:28,alignItems:'center',flexWrap:'wrap'}}>{status.qrDataUri&&<img src={status.qrDataUri} alt="QR لفتح المتجر على الهاتف" width={230} height={230} style={{background:'white',padding:10,border:'1px solid var(--line)',borderRadius:16}}/>}<div style={{flex:'1 1 320px'}}><label className="field"><span>رابط الهاتف</span><input dir="ltr" readOnly value={status.url}/></label><div className="form-actions"><button className="primary" onClick={()=>void copy()}>{copied?'تم النسخ':'نسخ الرابط'}</button><a href={status.url} target="_blank" rel="noreferrer"><button type="button">فتح الرابط</button></a></div><p className="muted" style={{marginTop:16}}>اسم الجهاز: <bdi>{status.dnsName}</bdi></p></div></div></>}
  </div>
 </section>
}
