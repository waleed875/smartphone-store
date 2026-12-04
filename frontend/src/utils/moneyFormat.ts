/** Format exact decimal strings without Number conversion or precision loss. */
const integerFormatter=new Intl.NumberFormat('ar-u-nu-latn',{maximumFractionDigits:0})
const decimalSeparator=new Intl.NumberFormat('ar-u-nu-latn').formatToParts(1.5).find(x=>x.type==='decimal')?.value??'.'

export function formatMoneyExact(value:string|number|undefined):string {
 if(value===undefined)return '--'
 const input=String(value).trim()
 const match=/^(-?)([0-9]+)(?:\.([0-9]+))?$/.exec(input)
 if(!match)return '--'
 const fraction=(match[3]??'').replace(/0+$/,'')
 const integer=BigInt(match[2])
 const negative=match[1]==='-'&&(integer!==0n||/[1-9]/.test(fraction))
 return `${negative?'-':''}${integerFormatter.format(integer)}${fraction?decimalSeparator+fraction:''}`
}
