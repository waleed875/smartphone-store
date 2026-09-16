import { type ReactNode } from 'react'
import { LogoMark } from '../components/LogoMark'
import type { UserProfile } from '../features/auth/types'
import { p } from '../features/purchasing/ar'
import { s } from '../features/sales/ar'
import { f } from '../features/finance/ar'
import { t } from '../i18n/ar'
export type View='home'|'pos'|'sales'|'customers'|'warranty'|'products'|'inventory'|'serials'|'movements'|'masters'|'suppliers'|'purchase-drafts'|'cash'|'expenses'|'accounting'|'reports'|'admin'|'settings'|'remote-access'
const navigation:[View,string,string][]=[['home',t.home,'01'],['pos',s.pos,'02'],['sales',s.sales,'03'],['customers',s.customers,'04'],['warranty','الضمان والصيانة','05'],['cash',f.cash,'06'],['expenses',f.expenses,'07'],['accounting',f.accounting,'08'],['reports','التقارير','09'],['products',t.products,'10'],['inventory',t.inventory,'11'],['serials',t.serials,'12'],['movements',t.movements,'13'],['masters',t.masters,'14'],['suppliers',p.suppliers,'15'],['purchase-drafts',p.purchases,'16'],['admin','المستخدمون والصلاحيات','17'],['settings','إعدادات المتجر','18'],['remote-access','ربط الهاتف','19']]
export function AppShell({user,onLogout,view,onView,children}:{user:UserProfile;onLogout:()=>void;view:View;onView:(v:View)=>void;children:ReactNode}) {
  const allowed=navigation.filter(([key])=>{
    const has=(permission:string)=>!!user.permissions?.includes(permission)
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
    if(key==='remote-access')return has('REMOTE_ACCESS')
    return key==='home'||(key==='products'||key==='masters'?has('PRODUCT_VIEW'):has('INVENTORY_VIEW'))
  })
  return <div className="app-shell"><aside className="sidebar"><div className="sidebar-brand"><LogoMark/></div><p className="sidebar-caption">{p.phase}</p><nav aria-label={t.home} style={{overflowY:'auto',minHeight:0,flex:'1 1 auto',overscrollBehavior:'contain',paddingInlineEnd:4}}>{allowed.map(([key,title,index])=><button key={key} className={view===key?'selected':''} onClick={()=>onView(key)} aria-current={view===key?'page':undefined}><span>{index}</span>{title}</button>)}</nav><div className="sidebar-note">{p.planned}</div><button className="logout" onClick={onLogout}>{t.logout}</button></aside><div className="app-body"><header className="topbar"><div className="mobile-brand"><LogoMark compact/></div><span className="desktop-caption">{t.summary}</span><div className="profile"><div><strong>{user.displayName}</strong><small><bdi>@{user.username}</bdi></small></div><span className="avatar">{user.displayName.slice(0,1)}</span></div><button className="mobile-logout" onClick={onLogout} aria-label={t.logout}>&#10140;</button></header><main className="content">{children}</main></div><nav className="mobile-nav" aria-label={t.home}>{allowed.map(([key,title])=><button key={key} onClick={()=>onView(key)} className={view===key?'selected':''} aria-current={view===key?'page':undefined}>{title}</button>)}</nav></div>
}
