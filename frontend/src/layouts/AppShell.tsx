import { useEffect, useRef, useState, type ReactNode } from 'react'
import { LogoMark } from '../components/LogoMark'
import type { UserProfile } from '../features/auth/types'
import { p } from '../features/purchasing/ar'
import { s } from '../features/sales/ar'
import { f } from '../features/finance/ar'
import { t } from '../i18n/ar'

export type View='home'|'pos'|'sales'|'customers'|'warranty'|'products'|'inventory'|'serials'|'movements'|'masters'|'suppliers'|'purchase-drafts'|'cash'|'expenses'|'accounting'|'reports'|'admin'|'settings'|'help'
type NavItem={key:View;title:string}
type NavGroup={title:string;items:NavItem[]}

const groups:NavGroup[]=[
 {title:'الرئيسية',items:[{key:'home',title:t.home},{key:'help',title:'دليل الموظف'}]},
 {title:'البيع والعملاء',items:[{key:'pos',title:s.pos},{key:'sales',title:s.sales},{key:'customers',title:s.customers},{key:'warranty',title:'الضمان والصيانة'}]},
 {title:'المنتجات والمخزون',items:[{key:'products',title:t.products},{key:'inventory',title:t.inventory},{key:'serials',title:t.serials},{key:'movements',title:t.movements},{key:'masters',title:t.masters}]},
 {title:'المشتريات',items:[{key:'purchase-drafts',title:p.purchases},{key:'suppliers',title:p.suppliers}]},
 {title:'المالية والتقارير',items:[{key:'cash',title:f.cash},{key:'expenses',title:f.expenses},{key:'accounting',title:f.accounting},{key:'reports',title:'التقارير'}]},
 {title:'الإدارة',items:[{key:'admin',title:'المستخدمون والصلاحيات'},{key:'settings',title:'إعدادات المتجر'}]},
]

// Lightweight built-in line icons: no icon font, icon package or network dependency.
const glyph:Record<View,string>={
 home:'M3 10.5 12 3l9 7.5M5 9.5V21h14V9.5M9 21v-7h6v7',
 help:'M4 5a7 7 0 0 1 8 0 7 7 0 0 1 8 0v15a7 7 0 0 0-8 0 7 7 0 0 0-8 0V5ZM12 5v15M6 9h4M14 9h4M6 13h4M14 13h4',
 pos:'M3 5h18v14H3zM3 9h18M7 15h4M16 15h2',
 sales:'M3 5h2l2 10h11l3-7H6M9 20h.01M18 20h.01',
 customers:'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8M22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75',
 warranty:'M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10ZM9 12l2 2 4-4',
 products:'M3 7l9-4 9 4-9 4-9-4ZM3 7v10l9 4 9-4V7M12 11v10',
 inventory:'M4 4h16v16H4zM4 10h16M10 4v16',
 serials:'M3 5v14M7 5v14M11 5v14M15 5v14M19 5v14M22 5v14',
 movements:'M4 7h16M16 3l4 4-4 4M20 17H4M8 13l-4 4 4 4',
 masters:'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z',
 suppliers:'M3 7h11v11H3zM14 11h4l3 3v4h-7M7 21a2 2 0 1 0 0-4 2 2 0 0 0 0 4M18 21a2 2 0 1 0 0-4 2 2 0 0 0 0 4',
 'purchase-drafts':'M4 7h16l-1 14H5L4 7ZM8 7V5a4 4 0 0 1 8 0v2M9 13h6',
 cash:'M3 6h18v13H3zM3 10h18M16 15h2',
 expenses:'M12 3v12M8 11l4 4 4-4M4 19h16',
 accounting:'M4 3h16v18H4zM8 7h8M8 11h2M8 15h2M14 11h2M14 15h2',
 reports:'M4 20V11M10 20V4M16 20v-9M22 20V7',
 admin:'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8M4 21v-2a8 8 0 0 1 16 0v2M17 4h4M19 2v4',
 settings:'M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6M19.4 15a1.7 1.7 0 0 0 .34 1.88l-1.82 1.82A1.7 1.7 0 0 0 16 18.4l-1-.6a7.3 7.3 0 0 1-2 0l-1 .6a1.7 1.7 0 0 0-1.92.3l-1.82-1.82A1.7 1.7 0 0 0 8.6 15l-.6-1a7.3 7.3 0 0 1 0-2l.6-1a1.7 1.7 0 0 0-.34-1.88l1.82-1.82A1.7 1.7 0 0 0 12 7.6l1 .6a7.3 7.3 0 0 1 2 0l1-.6a1.7 1.7 0 0 0 1.92-.3l1.82 1.82A1.7 1.7 0 0 0 19.4 11l.6 1a7.3 7.3 0 0 1 0 2z'
}
function NavIcon({name}:{name:View}){
 return <svg className="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={glyph[name]}/></svg>
}

export function AppShell({user,onLogout,view,onView,children}:{user:UserProfile;onLogout:()=>void;view:View;onView:(v:View)=>void;children:ReactNode}) {
 const [navQuery,setNavQuery]=useState('')
 const navSearch=useRef<HTMLInputElement>(null)
 const has=(permission:string)=>!!user.permissions?.includes(permission)
 const isAllowed=(key:View)=>{
  if(key==='pos')return has('SALE_CREATE')&&has('PRODUCT_VIEW')&&has('INVENTORY_VIEW')
  if(key==='sales')return has('SALE_VIEW')
  if(key==='customers')return has('CUSTOMER_VIEW')
  if(key==='warranty')return has('WARRANTY_VIEW')
  if(key==='cash')return has('CASH_SESSION')||has('CASH_MANAGE')
  if(key==='expenses')return has('EXPENSE_CREATE')||has('ACCOUNTING_VIEW')
  if(key==='accounting')return has('ACCOUNTING_VIEW')
  if(key==='reports')return has('REPORT_VIEW')
  if(key==='suppliers')return has('SUPPLIER_VIEW')
  if(key==='purchase-drafts')return has('PURCHASE_VIEW')&&has('PRODUCT_VIEW_COST')
  if(key==='admin')return has('USER_MANAGE')||has('ROLE_VIEW')
  if(key==='settings')return has('SETTINGS_MANAGE')
  return key==='home'||key==='help'||(key==='products'||key==='masters'?has('PRODUCT_VIEW'):has('INVENTORY_VIEW'))
 }
 const allowedGroups=groups.map(g=>({...g,items:g.items.filter(x=>isAllowed(x.key))})).filter(g=>g.items.length)
 const allowedItems=allowedGroups.flatMap(g=>g.items)
 const filteredGroups=allowedGroups.map(g=>({...g,items:g.items.filter(x=>x.title.includes(navQuery.trim()))})).filter(g=>g.items.length)
 const currentTitle=allowedItems.find(x=>x.key===view)?.title??t.home
 const canSell=isAllowed('pos')
 useEffect(()=>{
  function shortcuts(event:KeyboardEvent){
   if((event.ctrlKey||event.metaKey)&&event.key.toLowerCase()==='k'){
    event.preventDefault();navSearch.current?.focus();navSearch.current?.select()
   }
   if(event.key==='Escape'&&document.activeElement===navSearch.current) {setNavQuery('');navSearch.current?.blur()}
  }
  window.addEventListener('keydown',shortcuts)
  return ()=>window.removeEventListener('keydown',shortcuts)
 },[])
 function go(key:View){onView(key);setNavQuery('')}
 return <div className="app-shell luxe-shell">
  <aside className="sidebar">
   <div className="sidebar-brand"><LogoMark/></div>
   <p className="sidebar-caption"><span className="luxe-status-dot" aria-hidden="true"/> إدارة أعمال المتجر</p>
   <nav aria-label="التنقل بين أقسام المتجر" className="sidebar-nav">
    {filteredGroups.length?filteredGroups.map(group=><section className="nav-group" key={group.title}>
     <div className="nav-group-title"><strong>{group.title}</strong></div>
     <div className="nav-group-items">{group.items.map(item=><button type="button" key={item.key} title={item.title} className={view===item.key?'selected':''} onClick={()=>go(item.key)} aria-current={view===item.key?'page':undefined}><NavIcon name={item.key}/><span>{item.title}</span></button>)}</div>
    </section>):<p className="luxe-nav-empty">لا توجد أقسام مطابقة للبحث.</p>}
   </nav>
   <div className="luxe-sidebar-footer"><span className="luxe-footer-crest" aria-hidden="true">✦</span><div><strong>Smartphone Store</strong><small>لوحة إدارة احترافية</small></div></div>
   <button className="logout" type="button" onClick={onLogout}>{t.logout}</button>
  </aside>
  <div className="app-body">
   <header className="topbar">
    <div className="topbar-context">
     <div className="mobile-brand"><LogoMark compact/></div>
     <div><small>مساحة العمل / المتجر</small><strong>{currentTitle}</strong></div>
    </div>
    <div className="topbar-actions">
     <div className="luxe-module-search"><span className="luxe-search-mark" aria-hidden="true">⌕</span><input ref={navSearch} type="search" autoComplete="off" value={navQuery} onChange={e=>setNavQuery(e.target.value)} placeholder="ابحث عن قسم في النظام..." aria-label="بحث في أقسام النظام"/><kbd>Ctrl K</kbd></div>
     {canSell&&view!=='pos'&&<button type="button" className="primary quick-sale" onClick={()=>go('pos')}><span aria-hidden="true">＋</span> عملية بيع جديدة</button>}
     <div className="profile"><span className="avatar" aria-hidden="true">{user.displayName.slice(0,1)}</span><div><strong>{user.displayName}</strong><small><bdi>@{user.username}</bdi></small></div></div>
     <button className="mobile-logout" type="button" onClick={onLogout} aria-label={t.logout}>خروج</button>
    </div>
   </header>
   <main className="content" id="main-content">{children}</main>
  </div>
  <nav className="mobile-nav" aria-label="التنقل السريع">{allowedItems.map(item=><button type="button" key={item.key} onClick={()=>go(item.key)} className={view===item.key?'selected':''} aria-current={view===item.key?'page':undefined}><NavIcon name={item.key}/><span>{item.title}</span></button>)}</nav>
 </div>
}
