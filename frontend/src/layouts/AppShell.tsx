import { type ReactNode } from 'react'
import { LogoMark } from '../components/LogoMark'
import type { UserProfile } from '../features/auth/types'
import { p } from '../features/purchasing/ar'
import { s } from '../features/sales/ar'
import { f } from '../features/finance/ar'
import { t } from '../i18n/ar'

export type View='home'|'pos'|'sales'|'customers'|'warranty'|'products'|'inventory'|'serials'|'movements'|'masters'|'suppliers'|'purchase-drafts'|'cash'|'expenses'|'accounting'|'reports'|'admin'|'settings'
type NavItem={key:View;title:string}
type NavGroup={title:string;icon:string;items:NavItem[]}

const groups:NavGroup[]=[
 {title:'الرئيسية',icon:'⌂',items:[{key:'home',title:t.home}]},
 {title:'البيع والعملاء',icon:'◈',items:[{key:'pos',title:s.pos},{key:'sales',title:s.sales},{key:'customers',title:s.customers},{key:'warranty',title:'الضمان والصيانة'}]},
 {title:'المخزون والمنتجات',icon:'▦',items:[{key:'products',title:t.products},{key:'inventory',title:t.inventory},{key:'serials',title:t.serials},{key:'movements',title:t.movements},{key:'masters',title:t.masters}]},
 {title:'المشتريات',icon:'⇩',items:[{key:'purchase-drafts',title:p.purchases},{key:'suppliers',title:p.suppliers}]},
 {title:'المالية والتقارير',icon:'◫',items:[{key:'cash',title:f.cash},{key:'expenses',title:f.expenses},{key:'accounting',title:f.accounting},{key:'reports',title:'التقارير'}]},
 {title:'الإدارة',icon:'⚙',items:[{key:'admin',title:'المستخدمون والصلاحيات'},{key:'settings',title:'إعدادات المتجر'}]},
]

export function AppShell({user,onLogout,view,onView,children}:{user:UserProfile;onLogout:()=>void;view:View;onView:(v:View)=>void;children:ReactNode}) {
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
  return key==='home'||(key==='products'||key==='masters'?has('PRODUCT_VIEW'):has('INVENTORY_VIEW'))
 }
 const allowedGroups=groups.map(g=>({...g,items:g.items.filter(x=>isAllowed(x.key))})).filter(g=>g.items.length)
 const allowedItems=allowedGroups.flatMap(g=>g.items)
 const currentTitle=allowedItems.find(x=>x.key===view)?.title??t.home
 const canSell=isAllowed('pos')
 return <div className="app-shell">
  <aside className="sidebar">
   <div className="sidebar-brand"><LogoMark/></div>
   <p className="sidebar-caption">إدارة المتجر</p>
   <nav aria-label={t.home} className="sidebar-nav">
    {allowedGroups.map(group=><section className="nav-group" key={group.title}>
     <div className="nav-group-title"><span aria-hidden="true">{group.icon}</span><strong>{group.title}</strong></div>
     <div className="nav-group-items">{group.items.map(item=><button key={item.key} className={view===item.key?'selected':''} onClick={()=>onView(item.key)} aria-current={view===item.key?'page':undefined}>{item.title}</button>)}</div>
    </section>)}
   </nav>
   <button className="logout" onClick={onLogout}>{t.logout}</button>
  </aside>
  <div className="app-body">
   <header className="topbar">
    <div className="topbar-context"><div className="mobile-brand"><LogoMark compact/></div><div><small>أنت الآن في</small><strong>{currentTitle}</strong></div></div>
    <div className="topbar-actions">{canSell&&view!=='pos'&&<button className="primary quick-sale" onClick={()=>onView('pos')}>+ بيع جديد</button>}<div className="profile"><div><strong>{user.displayName}</strong><small><bdi>@{user.username}</bdi></small></div><span className="avatar">{user.displayName.slice(0,1)}</span></div><button className="mobile-logout" onClick={onLogout} aria-label={t.logout}>&#10140;</button></div>
   </header>
   <main className="content">{children}</main>
  </div>
  <nav className="mobile-nav" aria-label={t.home}>{allowedItems.map(item=><button key={item.key} onClick={()=>onView(item.key)} className={view===item.key?'selected':''} aria-current={view===item.key?'page':undefined}>{item.title}</button>)}</nav>
 </div>
}
