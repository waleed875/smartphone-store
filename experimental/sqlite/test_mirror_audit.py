"""Detect mismatched journal, stock, sale, return and IMEI records in SQLite mirrors."""
import csv
from pathlib import Path
import sqlite3
from tempfile import TemporaryDirectory
import unittest
from mirror_export import write_mirror
from mirror_audit import audit

FIELDS={
 'journal_entries':[('id','uuid')],
 'journal_entry_lines':[('entry_id','uuid'),('debit','numeric(18,4)'),('credit','numeric(18,4)')],
 'stock_balances':[('variant_id','uuid'),('warehouse_id','uuid'),('quantity','integer')],
 'stock_movements':[('variant_id','uuid'),('warehouse_id','uuid'),('quantity_delta','integer')],
 'sales':[('id','uuid'),('subtotal','numeric(18,4)'),('discount','numeric(18,4)'),('total','numeric(18,4)')],
 'sale_items':[('sale_id','uuid'),('gross_total','numeric(18,4)'),('discount_share','numeric(18,4)'),('net_total','numeric(18,4)')],
 'sale_returns':[('id','uuid'),('total','numeric(18,4)'),('cost_total','numeric(18,4)')],
 'sale_return_lines':[('return_id','uuid'),('amount','numeric(18,4)'),('cost_amount','numeric(18,4)')],
 'inventory_serial_items':[('id','uuid')],
 'serial_identifiers':[('serial_item_id','uuid'),('kind','text'),('value','text')],
}
GOOD={
 'journal_entries':[{'id':'j1'}],
 'journal_entry_lines':[{'entry_id':'j1','debit':90,'credit':0},
                        {'entry_id':'j1','debit':0,'credit':90}],
 'stock_balances':[{'variant_id':'v1','warehouse_id':'w1','quantity':2}],
 'stock_movements':[{'variant_id':'v1','warehouse_id':'w1','quantity_delta':3},
                    {'variant_id':'v1','warehouse_id':'w1','quantity_delta':-1}],
 'sales':[{'id':'s1','subtotal':100,'discount':10,'total':90}],
 'sale_items':[{'sale_id':'s1','gross_total':100,'discount_share':10,'net_total':90}],
 'sale_returns':[{'id':'r1','total':45,'cost_total':20}],
 'sale_return_lines':[{'return_id':'r1','amount':45,'cost_amount':20}],
 'inventory_serial_items':[{'id':'imei-1'}],
 'serial_identifiers':[{'serial_item_id':'imei-1','kind':'IMEI','value':'123456789012345'}],
}
class FinancialMirrorAuditTests(unittest.TestCase):
 def setUp(self):
    self.tmp=TemporaryDirectory()
    self.addCleanup(self.tmp.cleanup)
    self.base=Path(self.tmp.name)
 def make(self, change=None):
    import json
    data={key:[dict(row) for row in values] for key,values in GOOD.items()}
    if change: change(data)
    catalog=[]
    for i,(table,fields) in enumerate(FIELDS.items()):
        catalog.append({'table':table,'columns':[{'name':name,'type':kind} for name,kind in fields]})
        with (self.base/f'{i:05d}.csv').open('w',encoding='utf-8',newline='') as f:
            writer=csv.writer(f)
            for row in data[table]: writer.writerow([json.dumps(row,ensure_ascii=False)])
    path=self.base/'mirror.sqlite3'
    write_mirror(self.base,catalog,path)
    db=sqlite3.connect(path)
    self.addCleanup(db.close)
    return audit(db)
 def test_all_reconciliations_pass(self):
    result=self.make()
    self.assertTrue(result['passed'],result)
    self.assertEqual([],result['findings'])
    self.assertEqual(5,len(result['tables_checked']))
 def test_unbalanced_journal_detected(self):
    result=self.make(lambda d:d['journal_entry_lines'][0].update(debit='90.0001'))
    self.assertIn('UNBALANCED_JOURNAL',result['findings'])
 def test_missing_stock_movement_detected(self):
    result=self.make(lambda d:d['stock_movements'].pop())
    self.assertIn('STOCK_MOVEMENT_MISMATCH',result['findings'])
 def test_sale_discount_mismatch_detected(self):
    result=self.make(lambda d:d['sale_items'][0].update(net_total=89))
    self.assertIn('SALE_TOTAL_MISMATCH',result['findings'])
 def test_return_cost_mismatch_detected(self):
    result=self.make(lambda d:d['sale_return_lines'][0].update(cost_amount='20.0001'))
    self.assertIn('SALE_RETURN_MISMATCH',result['findings'])
 def test_duplicate_imei_detected(self):
    result=self.make(lambda d:d['serial_identifiers'].append(dict(d['serial_identifiers'][0])))
    self.assertIn('DUPLICATE_IMEI_OR_SERIAL',result['findings'])
 def test_missing_identifier_detected(self):
    result=self.make(lambda d:d['serial_identifiers'].clear())
    self.assertIn('SERIAL_WITHOUT_IDENTIFIER',result['findings'])

if __name__=='__main__': unittest.main()
