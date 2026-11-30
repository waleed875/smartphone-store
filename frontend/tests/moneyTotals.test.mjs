import assert from 'node:assert/strict'
import { test } from 'node:test'
import { formatMoneyUnits, hasNonZeroBalance, parseMoneyUnits, sumCurrencyAmounts } from '../src/features/dashboard/moneyTotals.ts'

test('sums monetary fractions precisely without floating point drift',()=>{
 const totals=sumCurrencyAmounts([
  {currency:'USD',amount:'0.1000'},
  {currency:'USD',amount:'0.2000'},
  {currency:'USD',amount:'-0.3000'},
  {currency:'EUR',amount:'12.3456'},
 ],x=>x.currency,x=>x.amount)
 assert.deepEqual(totals,[['USD','0.0000'],['EUR','12.3456']])
 assert.equal(hasNonZeroBalance(totals),true)
})

test('preserves large legal numeric amounts in separated currencies',()=>{
 const totals=sumCurrencyAmounts([
  {currency:'USD',amount:'99999999999999.9999'},
  {currency:'USD',amount:'0.0001'},
 ],x=>x.currency,x=>x.amount)
 assert.deepEqual(totals,[['USD','100000000000000.0000']])
})

test('parses and formats signed four-place money exactly',()=>{
 assert.equal(parseMoneyUnits('-12.3456'),-123456n)
 assert.equal(formatMoneyUnits(-1n),'-0.0001')
 assert.equal(formatMoneyUnits(0n),'0.0000')
 assert.equal(hasNonZeroBalance([['USD','0.0000'],['EUR','-0.0000']]),false)
})

test('rejects invalid and overprecise accounting inputs',()=>{
 for(const bad of ['0.00001','NaN','Infinity','1e9',' 1x','1,000.00']){
  assert.throws(()=>parseMoneyUnits(bad),/INVALID_MONEY_AMOUNT/)
 }
 assert.throws(()=>sumCurrencyAmounts([{currency:'US D',amount:'1'}],x=>x.currency,x=>x.amount),/INVALID_CURRENCY_CODE/)
})
