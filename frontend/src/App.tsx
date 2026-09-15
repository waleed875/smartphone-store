import { useEffect, useState } from 'react'
import { ProductsPage } from './features/catalog/ProductsPage'
import { MastersPage } from './features/catalog/MastersPage'
import { InventoryPage } from './features/catalog/InventoryPage'
import { SuppliersPage } from './features/purchasing/SuppliersPage'
import { PurchaseDraftsPage } from './features/purchasing/PurchaseDraftsPage'
import { CustomersPage } from './features/sales/CustomersPage'
import { PosPage } from './features/sales/PosPage'
import { SalesPage } from './features/sales/SalesPage'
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
 const canCost=!!user.permissions?.includes('PRODUCT_VIEW_COST')
 return <AppShell user={user} onLogout={()=>void handleLogout().catch(()=>{})} view={view} onView={setView}>
  {view==='home'&&<DashboardPage onView={setView} canInventory={!!user.permissions?.includes('INVENTORY_VIEW')}/>} {view==='pos'&&user.permissions?.includes('SALE_CREATE')&&<PosPage/>} {view==='sales'&&user.permissions?.includes('SALE_VIEW')&&<SalesPage canReturn={!!user.permissions?.includes('SALE_RETURN')}/>} {view==='customers'&&user.permissions?.includes('CUSTOMER_VIEW')&&<CustomersPage canManage={!!user.permissions?.includes('CUSTOMER_MANAGE')} canCollect={!!user.permissions?.includes('SALE_CREATE')}/>} {view==='products'&&<ProductsPage canCreate={!!user.permissions?.includes('PRODUCT_CREATE')} canEdit={!!user.permissions?.includes('PRODUCT_EDIT')}/>} {view==='masters'&&<MastersPage canCreate={!!user.permissions?.includes('PRODUCT_CREATE')}/>} {(view==='inventory'||view==='serials'||view==='movements')&&<InventoryPage key={view} mode={view} canOpen={!!user.permissions?.includes('INVENTORY_OPENING')&&canCost} canCost={canCost}/>} {view==='suppliers'&&user.permissions?.includes('SUPPLIER_VIEW')&&<SuppliersPage canManage={!!user.permissions?.includes('SUPPLIER_MANAGE')} canFinance={canCost} canPay={canCost&&!!user.permissions?.includes('CASH_MANAGE')}/>} {view==='purchase-drafts'&&user.permissions?.includes('PURCHASE_VIEW')&&canCost&&<PurchaseDraftsPage canEdit={!!user.permissions?.includes('PURCHASE_CREATE')&&!!user.permissions?.includes('SUPPLIER_VIEW')&&!!user.permissions?.includes('PRODUCT_VIEW')} canApprove={!!user.permissions?.includes('PURCHASE_APPROVE')}/>} 
 </AppShell>
}
