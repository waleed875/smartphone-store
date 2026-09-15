// Integers scaled by 10,000: display calculations never use floating-point money.
export function digits(value: string): string {
  return value.replace(/[\u0660-\u0669]/g,c=>String(c.charCodeAt(0)-0x660))
    .replace(/[\u06f0-\u06f9]/g,c=>String(c.charCodeAt(0)-0x6f0)).replace(/\u066b/g,'.')
}
const MAX = 999999999999999999n
export function money4(value: string, zero = true): bigint {
  const input=digits(value.trim())
  if (!/^\d{1,14}(\.\d{1,4})?$/.test(input)) throw new Error('INVALID_AMOUNT')
  const [whole,fraction='']=input.split('.')
  const n=BigInt(whole)*10000n+BigInt(fraction.padEnd(4,'0'))
  if (n>MAX || (!zero && n===0n)) throw new Error('INVALID_AMOUNT')
  return n
}
export function quantity(value: string): number {
  const input=digits(value.trim())
  if (!/^\d{1,7}$/.test(input)) throw new Error('INVALID_QUANTITY')
  const n=Number(input)
  if (n<1 || n>1000000) throw new Error('INVALID_QUANTITY')
  return n
}
export function format4(value: bigint): string {
  const raw=(value%10000n).toString().padStart(4,'0').replace(/0+$/,'')
  return (value/10000n).toString()+(raw?'.'+raw:'')
}
export function totals(lines: {quantity:string;unitCost:string}[],discount: string) {
  if (!lines.length || lines.length>100) throw new Error('INVALID_LINES')
  const subtotal=lines.reduce((sum,l)=>sum+BigInt(quantity(l.quantity))*money4(l.unitCost,false),0n)
  const off=money4(discount)
  if (subtotal>MAX || off>subtotal) throw new Error('INVALID_TOTAL')
  return {subtotal:format4(subtotal),discount:format4(off),total:format4(subtotal-off)}
}
