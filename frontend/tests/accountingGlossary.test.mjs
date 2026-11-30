import assert from 'node:assert/strict'
import {test} from 'node:test'
import {accountingGlossary, accountingGlossaryByKey} from '../src/features/finance/accountingGlossary.ts'

test('every accounting term is unique and has an explanation and concrete store example',()=>{
 assert.ok(accountingGlossary.length>=25,'Show enough terms for an inexperienced cashier')
 assert.equal(new Set(accountingGlossary.map(x=>x.key)).size,accountingGlossary.length)
 for (const item of accountingGlossary) {
  assert.ok(item.title.length>2, item.key)
  assert.ok(item.explanation.length>45, item.key)
  assert.ok(item.example.length>25, item.key)
  assert.equal(accountingGlossaryByKey[item.key],item)
 }
})

test('debit and credit are explained as accounting directions, not synonyms for debtors',()=>{
 const debit=accountingGlossaryByKey.debit
 const credit=accountingGlossaryByKey.credit
 assert.match(debit.explanation,/جهة تسجيل/)
 assert.match(credit.explanation,/الجهة المقابلة/)
 assert.match(debit.example,/النقدية/)
 assert.match(credit.example,/المبيعات/)
})

test('employee explanation distinguishes revenue, profit and cash collections',()=>{
 assert.match(accountingGlossaryByKey.netSales.explanation,/المرتجعات/)
 assert.match(accountingGlossaryByKey.grossProfit.explanation,/تكلفة/)
 assert.match(accountingGlossaryByKey.profitAfterExpenses.explanation,/المسجلة/)
 assert.match(accountingGlossaryByKey.collection.explanation,/لا يزيد إيراد البيع/)
 assert.match(accountingGlossaryByKey.cash.explanation,/لا يساوي الربح/)
})

test('beginner terms do not accidentally suggest that trial balance proves invoices are correct',()=>{
 assert.match(accountingGlossaryByKey.trial.explanation,/لا يثبت وحده صحة كل فاتورة/)
 assert.match(accountingGlossaryByKey.returns.explanation,/تاريخ إرجاعه/)
 assert.match(accountingGlossaryByKey.creditSale.explanation,/آجل/)
 assert.match(accountingGlossaryByKey.stockValue.explanation,/لا تُعتبر/)
})
