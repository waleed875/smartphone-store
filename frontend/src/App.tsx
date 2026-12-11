import { useEffect, useState } from 'react'
import { api } from './api/client'
import { ProductsPage } from './features/catalog/ProductsPage'
import { MastersPage } from './features/catalog/MastersPage'
import { InventoryPage } from './features/catalog/InventoryPage'
import { SuppliersPage } from './features/purchasing/SuppliersPage'
import { PurchaseDraftsPage } from './features/purchasing/PurchaseDraftsPage'
import { CustomersPage } from './features/sales/CustomersPage'
import { PosPage } from './features/sales/PosPage'
import { SalesPage } from './features/sales/SalesPage'
import { FinancePage } from './features/finance/FinancePage'
import { AccountingGuide } from './features/finance/AccountingHelp'
import { AccountingV2Page } from './features/finance/AccountingV2Page'
import { ReportsPage } from './features/reports/ReportsPage'
import { WarrantyPage } from './features/warranty/WarrantyPage'
import { AdminPage } from './features/admin/AdminPage'
import { SettingsPage } from './features/settings/SettingsPage'
import { SetupWizard, type SetupStatus } from './features/setup/SetupWizard'
import type { View } from './layouts/AppShell'
import { AppShell } from './layouts/AppShell'
import { DashboardPage } from './features/dashboard/DashboardPage'
import { LoginPage } from './features/auth/LoginPage'
import { authStorage, currentUser, login, logout } from './features/auth/authApi'
import type { UserProfile } from './features/auth/types'

export default function App() {
 const [user,setUser]=useState<UserProfile|null>(null),[checking,setChecking]=useState(true),[view,setView]=useState<View>('home')
 const [setupStatus,setSetupStatus]=useState<SetupStatus|null>(null),[setupReady,setSetupReady]=useState(false),[setupError,setSetupError]=useState(''),[setupReload,setSetupReload]=useState(0)
 useEffect(()=>{if(!authStorage.access()&&!authStorage.refresh()){setChecking(false);return}currentUser().then(setUser).catch(()=>authStorage.clear()).finally(()=>setChecking(false))},[])
 useEffect(()=>{if(!user){setSetupStatus(null);setSetupReady(false);return}setSetupReady(false);setSetupError('');api<SetupStatus>('/setup/status').then(setSetupStatus).catch(e=>setSetupError(e instanceof Error?e.message:'تعذر قراءة حالة إعداد المتجر.')).finally(()=>setSetupReady(true))},[user?.id,setupReload])
 async function handleLogin(username:string,password:string){setSetupReady(false);setUser(await login(username,password))}
 async function handleLogout(){try{await logout()}finally{authStorage.clear();setUser(null);setSetupStatus(null);setSetupReady(false);setView('home')}}
 async function handleSetupComplete(status:SetupStatus){setSetupStatus(status);setUser(await currentUser());setSetupReady(true)}
 if(checking)return <div className="grid min-h-screen place-items-center bg-slate-50 text-sm font-bold text-slate-500">جارٍ تجهيز النظام…</div>
 if(!user)return <LoginPage onLogin={handleLogin}/>
 if(!setupReady)return <div className="grid min-h-screen place-items-center bg-slate-50 text-sm font-bold text-slate-500">جارٍ التحقق من إعداد المتجر…</div>
 if(setupError)return <div className="grid min-h-screen place-items-center bg-slate-50 p-6"><div className="panel max-w-lg text-center"><h1>تعذر قراءة إعداد المتجر</h1><p className="my-4 text-sm text-red-600">{setupError}</p><button className="primary" onClick={()=>setSetupReload(x=>x+1)}>إعادة المحاولة</button></div></div>
 const can=(p:string)=>!!user.permissions?.includes(p),canCost=can('PRODUCT_VIEW_COST'),isOwner=!!user.roles?.includes('OWNER')
 if(setupStatus?.required){
  if(!isOwner)return <div className="grid min-h-screen place-items-center bg-slate-50 p-6"><div className="panel max-w-xl text-center"><h1>إعداد المتجر لم يكتمل</h1><p className="my-4 text-slate-600">يجب أن يسجل صاحب المتجر الدخول بحساب OWNER لإكمال الإعداد الأول.</p><button className="secondary" onClick={()=>void handleLogout().catch(()=>{})}>تسجيل الخروج</button></div></div>
  return <SetupWizard status={setupStatus} user={user} onComplete={handleSetupComplete}/>
 }
 return <AppShell user={user} onLogout={()=>void handleLogout().catch(()=>{})} view={view} onView={setView}>
  {view==='help'&&<div className="page-stack"><div className="page-head"><div><p className="eyebrow">دليل الموظف</p><h1>المحاسبة ببساطة</h1><p>تعرف على معنى الأرقام في المبيعات والمرتجعات والصندوق قبل اتخاذ أي إجراء.</p></div></div><AccountingGuide/></div>}
  {view==='home'&&<DashboardPage userName={user.displayName} onView={setView} canInventory={can('INVENTORY_VIEW')} canSell={can('SALE_CREATE')&&can('PRODUCT_VIEW')&&can('INVENTORY_VIEW')} canSales={can('SALE_VIEW')} canPurchase={can('PURCHASE_VIEW')&&canCost} canReports={can('REPORT_VIEW')} canProfit={can('REPORT_PROFIT_VIEW')}/>} {view==='pos'&&can('SALE_CREATE')&&<PosPage/>} {view==='sales'&&can('SALE_VIEW')&&<SalesPage canReturn={can('SALE_RETURN')}/>} {view==='customers'&&can('CUSTOMER_VIEW')&&<CustomersPage canManage={can('CUSTOMER_MANAGE')} canCollect={can('SALE_CREATE')}/>} {view==='warranty'&&can('WARRANTY_VIEW')&&<WarrantyPage canManage={can('WARRANTY_MANAGE')}/>} {(view==='cash'||view==='expenses')&&<FinancePage mode={view} canSession={can('CASH_SESSION')} canCash={can('CASH_MANAGE')} canExpense={can('EXPENSE_CREATE')} canAccounting={can('ACCOUNTING_VIEW')}/>} {view==='accounting'&&can('ACCOUNTING_VIEW')&&<AccountingV2Page enabled canManage={can('ACCOUNTING_MANAGE')} canPost={can('ACCOUNTING_POST')}/>} {view==='reports'&&can('REPORT_VIEW')&&<ReportsPage canProfit={can('REPORT_PROFIT_VIEW')}/>} {view==='products'&&<ProductsPage canCreate={can('PRODUCT_CREATE')} canEdit={can('PRODUCT_EDIT')} canOpen={can('INVENTORY_OPENING')&&canCost}/>} {view==='masters'&&<MastersPage canCreate={can('PRODUCT_CREATE')}/>} {(view==='inventory'||view==='serials'||view==='movements')&&<InventoryPage key={view} mode={view} canOpen={can('INVENTORY_OPENING')&&canCost} canCost={canCost} canRelease={can('INVENTORY_ADJUST')&&can('INVENTORY_VIEW')}/>} {view==='suppliers'&&can('SUPPLIER_VIEW')&&<SuppliersPage canManage={can('SUPPLIER_MANAGE')} canFinance={canCost} canPay={canCost&&can('CASH_MANAGE')}/>} {view==='purchase-drafts'&&can('PURCHASE_VIEW')&&canCost&&<PurchaseDraftsPage canEdit={can('PURCHASE_CREATE')&&can('SUPPLIER_VIEW')&&can('PRODUCT_VIEW')} canApprove={can('PURCHASE_APPROVE')}/>} {view==='admin'&&(can('USER_MANAGE')||can('ROLE_VIEW'))&&<AdminPage canManageUsers={can('USER_MANAGE')} isOwner={isOwner}/>} {view==='settings'&&can('SETTINGS_MANAGE')&&<SettingsPage/>}
 </AppShell>
}
