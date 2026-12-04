/**
 * Exact four-decimal monetary aggregation for dashboard display.
 * Reject unexpected precision; never sum accounting values with floating point.
 */
export type CurrencyAmount = [currency: string, amount: string]

export function parseMoneyUnits(value: string): bigint {
 const normalized=value.trim()
 if(!/^-?(?:0|[1-9][0-9]*)(?:\.[0-9]{1,4})?$/.test(normalized)) throw new Error('INVALID_MONEY_AMOUNT')
 const negative=normalized.startsWith('-')
 const unsigned=negative?normalized.slice(1):normalized
 const [integer, fraction='']=unsigned.split('.')
 const units=BigInt(integer)*10000n+BigInt(fraction.padEnd(4,'0')||'0')
 return negative?-units:units
}

export function formatMoneyUnits(units: bigint): string {
 const neg=units<0n
 const positive=neg?-units:units
 return `${neg?'-':''}${positive/10000n}.${String(positive%10000n).padStart(4,'0')}`
}

export function sumCurrencyAmounts<T>(rows: T[], currency: (row:T)=>string, value:(row:T)=>string): CurrencyAmount[] {
 const totals=new Map<string,bigint>()
 for (const row of rows) {
  const code=currency(row)
  if(!/^[A-Z]{3}$/.test(code)) throw new Error('INVALID_CURRENCY_CODE')
  totals.set(code,(totals.get(code)??0n)+parseMoneyUnits(value(row)))
 }
 return [...totals.entries()].map(([code,amount])=>[code,formatMoneyUnits(amount)])
}

export function hasNonZeroBalance(rows: CurrencyAmount[]): boolean {
 return rows.some(([,amount])=>parseMoneyUnits(amount)!==0n)
}
