type CurrencyOption={code:string;name:string}

export const CURRENCIES:CurrencyOption[]=[
 {code:'USD',name:'دولار أمريكي'},{code:'EUR',name:'يورو'},{code:'GBP',name:'جنيه إسترليني'},{code:'CHF',name:'فرنك سويسري'},
 {code:'CAD',name:'دولار كندي'},{code:'AUD',name:'دولار أسترالي'},{code:'NZD',name:'دولار نيوزيلندي'},{code:'JPY',name:'ين ياباني'},
 {code:'CNY',name:'يوان صيني'},{code:'HKD',name:'دولار هونغ كونغ'},{code:'SGD',name:'دولار سنغافوري'},{code:'INR',name:'روبية هندية'},
 {code:'TRY',name:'ليرة تركية'},{code:'SAR',name:'ريال سعودي'},{code:'AED',name:'درهم إماراتي'},{code:'QAR',name:'ريال قطري'},
 {code:'KWD',name:'دينار كويتي'},{code:'BHD',name:'دينار بحريني'},{code:'OMR',name:'ريال عماني'},{code:'JOD',name:'دينار أردني'},
 {code:'IQD',name:'دينار عراقي'},{code:'SYP',name:'ليرة سورية'},{code:'EGP',name:'جنيه مصري'},{code:'MAD',name:'درهم مغربي'},
 {code:'DZD',name:'دينار جزائري'},{code:'TND',name:'دينار تونسي'},{code:'LYD',name:'دينار ليبي'},{code:'YER',name:'ريال يمني'},
 {code:'SDG',name:'جنيه سوداني'},{code:'PLN',name:'زلوتي بولندي'},{code:'SEK',name:'كرونة سويدية'},{code:'NOK',name:'كرونة نرويجية'},
 {code:'DKK',name:'كرونة دنماركية'},{code:'CZK',name:'كرونة تشيكية'},{code:'RON',name:'ليو روماني'},{code:'HUF',name:'فورنت مجري'},
 {code:'BGN',name:'ليف بلغاري'},{code:'RUB',name:'روبل روسي'},{code:'UAH',name:'هريفنيا أوكرانية'},{code:'BRL',name:'ريال برازيلي'},
 {code:'MXN',name:'بيزو مكسيكي'},{code:'ZAR',name:'راند جنوب أفريقي'},{code:'KRW',name:'وون كوري جنوبي'},{code:'MYR',name:'رينغيت ماليزي'},
 {code:'IDR',name:'روبية إندونيسية'},{code:'THB',name:'بات تايلاندي'},{code:'PHP',name:'بيزو فلبيني'},{code:'PKR',name:'روبية باكستانية'},
 {code:'BDT',name:'تاكا بنغلاديشي'}
]

type Props={value:string;onChange:(value:string)=>void;required?:boolean;disabled?:boolean;ariaLabel?:string}

export function CurrencySelect({value,onChange,required=false,disabled=false,ariaLabel}:Props){
 const known=CURRENCIES.some(x=>x.code===value)
 return <select value={value} required={required} disabled={disabled} aria-label={ariaLabel} onChange={e=>onChange(e.target.value)}>
  {!value&&<option value="">اختر العملة</option>}
  {value&&!known&&<option value={value}>{value}</option>}
  {CURRENCIES.map(x=><option key={x.code} value={x.code}>{x.code} — {x.name}</option>)}
 </select>
}
