import assert from 'node:assert/strict'
import {test} from 'node:test'
import {formatMoneyExact} from '../src/utils/moneyFormat.ts'

const decimal=new Intl.NumberFormat('ar-u-nu-latn').formatToParts(1.1).find(x=>x.type==='decimal')?.value??'.'
const group=(n)=>new Intl.NumberFormat('ar-u-nu-latn',{maximumFractionDigits:0}).format(BigInt(n))

test('displays exact high-value decimal amounts without Number rounding',()=>{
 assert.equal(formatMoneyExact('99999999999999.9999'),group('99999999999999')+decimal+'9999')
 assert.equal(formatMoneyExact('100000000000000.0000'),group('100000000000000'))
})

test('keeps eight-place inventory precision and removes only trailing zeros',()=>{
 assert.equal(formatMoneyExact('0.00000001'),group('0')+decimal+'00000001')
 assert.equal(formatMoneyExact('1.23450000'),group('1')+decimal+'2345')
 assert.equal(formatMoneyExact('12.0000'),group('12'))
})

test('preserves negative amounts and handles missing or invalid inputs safely',()=>{
 assert.equal(formatMoneyExact('-12.3400'),'-'+group('12')+decimal+'34')
 assert.equal(formatMoneyExact('-0.0000'),group('0'))
 assert.equal(formatMoneyExact(undefined),'--')
 assert.equal(formatMoneyExact('not a number'),'--')
})
