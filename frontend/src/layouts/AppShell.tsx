import { type ReactNode } from 'react'
import { LogoMark } from '../components/LogoMark'
import type { UserProfile } from '../features/auth/types'
import { p } from '../features/purchasing/ar'
import { t } from '../i18n/ar'
export type View='home'|'products'|'inventory'|'serials'|'movements'|'masters'|'suppliers'|'purchase-drafts'
const navigation:[View,string,string][]=[['home',t.home,'01'],['products',t.products,'02'],['inventory',t.inventory,'03'],['serials',t.serials,'04'],['movements',t.movements,'05'],['masters',t.masters,'06'],['suppliers',p.suppliers,'07'],['purchase-drafts',p.purchases,'08']]
export function AppShell({user,onLogout,view,onView,children}:{user:UserProfile;onLogout:()=>void;view:View;onView:(v:View)=>void;children:ReactNode}) {
  const allowed=navigation.filter(([key])=>{
    const has=(permission:string)=>!!user.permissions?.includes(permission)
    if(key==='suppliers')return has('SUPPLIER_VIEW')
    if(key==='purchase-drafts')return has('PURCHASE_VIEW')&&has('PRODUCT_VIEW_COST')
    return key==='home'||(key==='products'||key==='masters'?has('PRODUCT_VIEW'):has('INVENTORY_VIEW'))
  })
  return <div className="app-shell"><aside className="sidebar"><div className="sidebar-brand"><LogoMark/></div><p className="sidebar-caption">{p.phase}</p>
    <nav aria-label={t.home}>{allowed.map(([key,title,index])=><button key={key} className={view===key?'selected':''} onClick={()=>onView(key)} aria-current={view===key?'page':undefined}><span>{index}</span>{title}</button>)}</nav>
    <div className="sidebar-note">{p.planned}</div><button className="logout" onClick={onLogout}>{t.logout}</button></aside>
    <div className="app-body"><header className="topbar"><div className="mobile-brand"><LogoMark compact/></div><span className="desktop-caption">{t.summary}</span><div className="profile"><div><strong>{user.displayName}</strong><small><bdi>@{user.username}</bdi></small></div><span className="avatar">{user.displayName.slice(0,1)}</span></div><button className="mobile-logout" onClick={onLogout} aria-label={t.logout}>&#10140;</button></header>
      <main className="content">{children}</main>
    </div><nav className="mobile-nav" aria-label={t.home}>{allowed.map(([key,title])=><button key={key} onClick={()=>onView(key)} className={view===key?'selected':''} aria-current={view===key?'page':undefined}>{title}</button>)}</nav></div>
}
