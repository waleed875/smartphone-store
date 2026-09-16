import { useEffect, useState } from 'react'
import { ProductsPage } from './features/catalog/ProductsPage'
import { MastersPage } from './features/catalog/MastersPage'
import { InventoryPage } from './features/catalog/InventoryPage'
import { SuppliersPage } from './features/purchasing/SuppliersPage'
import { PurchaseDraftsPage } from './features/purchasing/PurchaseDraftsPage'
import { CustomersPage } from './features/sales/CustomersPage'
import { PosPage } from './features/sales/PosPage'
import { SalesPage } from './features/sales/SalesPage'
import { FinancePage } from './features/finance/FinancePage'
import { ReportsPage } from './features/reports/ReportsPage'
import { WarrantyPage } from './features/warranty/WarrantyPage'
import { AdminPage } from './features/admin/AdminPage'
import { SettingsPage } from './features/settings/SettingsPage'
import type { View } from './layouts/AppShell'
import { AppShell } from './layouts/AppShell'
import { DashboardPage } from './features/dashboard/DashboardPage'
import { LoginPage } from './features/auth/LoginPage'
import { authStorage, currentUser, login, logout } from './features/auth/authApi'
import type { UserProfile } from './features/auth/types'

export default function App() {
 const [user,setUser]=useState<UserProfile|null>(null),[checking,setChecking]=useState(true),[view,setView]=useState<View>('home')
 useEffect(()=>{if(!authStorage.access()&&!authStorage.refresh()){setChecking(false);return}currentUser().then(setUser).catch(()=>authStorage.clear()).finally(()=>setChecking(false))},[])
 async function handleLogin(username:string,password:string){setUser(await login(username,password))}
 async function handleLogout(){try{await logout()}finally{authStorage.clear();setUser(null);setView('home')}}
 if(checking)return <div className="grid min-h-screen place-items-center bg-slate-50 text-sm font-bold text-slate-500">جارٍ تجهيز النظام…</div>
 if(!user)return <LoginPage onLogin={handleLogin}/>
 const can=(p:string)=>!!user.permissions?.includes(p),canCost=can('PRODUCT_VIEW_COST'),isOwner=!!user.roles?.includes('OWNER')
 return <AppShell user={user} onLogout={()=>void handleLogout().catch(()=>{})} view={view} onView={setView}>
  {view==='home'&&<DashboardPage onView={setView} canInventory={can('INVENTORY_VIEW')}/>} {view==='pos'&&can('SALE_CREATE')&&<PosPage/>} {view==='sales'&&can('SALE_VIEW')&&<SalesPage canReturn={can('SALE_RETURN')}/>} {view==='customers'&&can('CUSTOMER_VIEW')&&<CustomersPage canManage={can('CUSTOMER_MANAGE')} canCollect={can('SALE_CREATE')}/>} {view==='warranty'&&can('WARRANTY_VIEW')&&<WarrantyPage canManage={can('WARRANTY_MANAGE')}/>} {(view==='cash'||view==='expenses'||view==='accounting')&&<FinancePage mode={view} canSession={can('CASH_SESSION')} canCash={can('CASH_MANAGE')} canExpense={can('EXPENSE_CREATE')} canAccounting={can('ACCOUNTING_VIEW')}/>} {view==='reports'&&can('REPORT_VIEW')&&<ReportsPage canProfit={can('REPORT_PROFIT_VIEW')}/>} {view==='products'&&<ProductsPage canCreate={can('PRODUCT_CREATE')} canEdit={can('PRODUCT_EDIT')}/>} {view==='masters'&&<MastersPage canCreate={can('PRODUCT_CREATE')}/>} {(view==='inventory'||view==='serials'||view==='movements')&&<InventoryPage key={view} mode={view} canOpen={can('INVENTORY_OPENING')&&canCost} canCost={canCost}/>} {view==='suppliers'&&can('SUPPLIER_VIEW')&&<SuppliersPage canManage={can('SUPPLIER_MANAGE')} canFinance={canCost} canPay={canCost&&can('CASH_MANAGE')}/>} {view==='purchase-drafts'&&can('PURCHASE_VIEW')&&canCost&&<PurchaseDraftsPage canEdit={can('PURCHASE_CREATE')&&can('SUPPLIER_VIEW')&&can('PRODUCT_VIEW')} canApprove={can('PURCHASE_APPROVE')}/>} {view==='admin'&&(can('USER_MANAGE')||can('ROLE_VIEW'))&&<AdminPage canManageUsers={can('USER_MANAGE')} isOwner={isOwner}/>} {view==='settings'&&can('SETTINGS_MANAGE')&&<SettingsPage/>}
 </AppShell>
}
