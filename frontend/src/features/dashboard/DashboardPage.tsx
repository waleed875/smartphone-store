import { useResource, ErrorBox, Money } from '../../components/ui'
import { t } from '../../i18n/ar'
import type { Summary } from '../catalog/types'
import type { View } from '../../layouts/AppShell'
export function DashboardPage({onView,canInventory}:{onView:(v:View)=>void;canInventory:boolean}) {
  return <><div className="page-heading"><div><p className="eyebrow">{t.phase}</p><h1>{t.greeting}</h1><p>{t.summary}</p></div></div>
    {canInventory&&<StockSummary/>}<section className="welcome-panel"><div><span className="pill">{t.home}</span><h2>{t.firstSteps}</h2><p>{t.coming}</p></div><div className="quick-actions"><button className="primary" onClick={()=>onView('products')}>{t.products}</button>{canInventory&&<button onClick={()=>onView('inventory')}>{t.inventory}</button>}</div></section>
  </>
}
function StockSummary(){const {data,error,loading,reload}=useResource<Summary>('/inventory/summary');return <><ErrorBox text={error}/>{error&&<button onClick={reload}>{t.retry}</button>}<section className="stats-grid">{[[t.products,data?.products],[t.variants,data?.variants],[t.pieces,data?.availablePieces],[t.low,data?.lowStockVariants]].map(([label,value])=><article className="stat-card" key={String(label)}><span>{label}</span><strong>{loading?'--':value??'--'}</strong><small>{t.inventory}</small></article>)}{data?.inventoryValue!==undefined&&<article className="stat-card accent"><span>{t.inventoryValue}</span><strong><Money value={data.inventoryValue}/></strong><small>{t.cost}</small></article>}</section></>}
