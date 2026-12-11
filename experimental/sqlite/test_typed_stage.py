"""Fail-closed, exact-money tests for the SQLite typed-staging conversion."""
import csv
from pathlib import Path
import json
import os
import sqlite3
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from mirror_export import write_mirror
from typed_stage import create, read_only, compare, encode, kind, KIND

CATALOG = [
 {'table':'sales','columns':[
  {'name':'id','type':'uuid'},
  {'name':'total','type':'numeric(18,4)'},
  {'name':'remaining','type':'numeric(18,4)'},
  {'name':'average_cost','type':'numeric(24,8)'},
  {'name':'quantity','type':'integer'},
  {'name':'active','type':'boolean'},
  {'name':'notes','type':'text'},
  {'name':'meta','type':'jsonb'}]},
 {'table':'journal_entry_lines','columns':[
  {'name':'id','type':'uuid'},
  {'name':'debit','type':'numeric(18,4)'},
  {'name':'credit','type':'numeric(18,4)'}]},
]
ROWS = [
 [{'id':'a','total':'99999999999999.9999','remaining':'-0.0001',
   'average_cost':'1234567890123456.12345678','quantity':3,
   'active':True,'notes':'هاتف ممتاز','meta':{'sku':'S1'}},
  {'id':'b','total':'0.0001','remaining':None,'average_cost':'0.00000001',
   'quantity':0,'active':False,'notes':'','meta':None}],
 [{'id':'l1','debit':'1.0001','credit':'0.0000'},
  {'id':'l2','debit':'0.0000','credit':'1.0001'}],
]
class TypedStageTests(unittest.TestCase):
 def setUp(self):
    self.tmp=TemporaryDirectory()
    self.addCleanup(self.tmp.cleanup)
    self.folder=Path(self.tmp.name)
    self.mirror=self.folder/'mirror.sqlite3'
    self.stage=self.folder/'staged.sqlite3'
 def fixture(self,rows=None):
    rows=ROWS if rows is None else rows
    for i,group in enumerate(rows):
        with (self.folder/f'{i:05d}.csv').open('w',encoding='utf-8',newline='') as f:
            writer=csv.writer(f)
            for record in group: writer.writerow([json.dumps(record,ensure_ascii=False)])
    write_mirror(self.folder,CATALOG,self.mirror)
 def test_exact_units_are_typed_and_all_rows_reconcile(self):
    self.fixture()
    create(self.mirror,self.stage)
    with read_only(self.mirror) as src, read_only(self.stage) as dst:
        self.assertEqual(2,compare(src,dst))
        self.assertEqual(KIND,dict(dst.execute('SELECT * FROM stage_info'))['kind'])
        data=dst.execute('SELECT total,remaining,average_cost,quantity,active,notes '
                         'FROM staged__sales ORDER BY "__row_number"').fetchall()
        self.assertEqual((999999999999999999,-1,'1234567890123456.12345678',
                          3,1,'هاتف ممتاز'),data[0])
        self.assertEqual((1,None,'0.00000001',0,0,''),data[1])
        self.assertEqual('INTEGER',dst.execute(
            "PRAGMA table_info('staged__sales')").fetchall()[2][2])
 def test_money_fraction_and_overflow_rejected_without_output(self):
    self.fixture([[dict(ROWS[0][0],total='0.00001')],ROWS[1]])
    with self.assertRaisesRegex(ValueError,'MONEY_PRECISION_LOSS'):
        create(self.mirror,self.stage)
    self.assertFalse(self.stage.exists())
    self.assertRaisesRegex(ValueError,'MONEY_OUT_OF_RANGE',
                           encode,'100000000000000.0000','SCALED4')
    self.assertRaisesRegex(ValueError,'INVALID_FINANCIAL_VALUE',
                           encode,'NaN','SCALED4')
 def test_fails_closed_on_integer_or_boolean_corruption(self):
    self.assertRaisesRegex(ValueError,'INVALID_SOURCE_INTEGER',encode,'1.1','INTEGER')
    self.assertRaisesRegex(ValueError,'INTEGER_OVERFLOW',encode,str(2**63),'INTEGER')
    self.assertRaisesRegex(ValueError,'INVALID_SOURCE_BOOLEAN',encode,'TRUE','BOOLEAN')
    self.assertEqual('TEXT',kind('numeric(24,8)'))
 def test_stage_data_mutation_is_detected(self):
    self.fixture();create(self.mirror,self.stage)
    with sqlite3.connect(self.stage) as db:
        db.execute('UPDATE staged__sales SET total=100 WHERE id=\'a\'')
    with read_only(self.mirror) as src, read_only(self.stage) as dst:
        with self.assertRaisesRegex(ValueError,'STAGE_VALUE_MISMATCH'):
            compare(src,dst)
 def test_entire_table_removal_and_schema_change_detected(self):
    self.fixture();create(self.mirror,self.stage)
    with sqlite3.connect(self.stage) as db: db.execute('DROP TABLE staged__sales')
    with read_only(self.mirror) as src,read_only(self.stage) as dst:
        with self.assertRaisesRegex(ValueError,'STAGE_TABLE_CATALOG_MISMATCH'):
            compare(src,dst)
 def test_source_mutation_is_detected(self):
    self.fixture();create(self.mirror,self.stage)
    with sqlite3.connect(self.mirror) as db:
        db.execute("UPDATE source__sales SET total='5.0000' WHERE id='a'")
    with read_only(self.mirror) as src,read_only(self.stage) as dst:
        with self.assertRaisesRegex(ValueError,'MIRROR_RECONCILIATION_FAILED'):
            compare(src,dst)
 def test_existing_destination_and_race_never_overwrite(self):
    self.fixture()
    self.stage.write_text('client data',encoding='utf-8')
    with self.assertRaises(FileExistsError):create(self.mirror,self.stage)
    self.assertEqual('client data',self.stage.read_text(encoding='utf-8'))
    self.stage.unlink()
    real_link=os.link
    def race(source,target):
        Path(target).write_text('client data',encoding='utf-8')
        return real_link(source,target)
    with patch('typed_stage.os.link',side_effect=race):
        with self.assertRaises(FileExistsError):create(self.mirror,self.stage)
    self.assertEqual('client data',self.stage.read_text(encoding='utf-8'))
 def test_unknown_mirror_and_same_file_rejected(self):
    with self.assertRaises(FileNotFoundError):create(self.mirror,self.stage)
    self.fixture()
    with self.assertRaisesRegex(ValueError,'SOURCE_EQUALS_DESTINATION'):
        create(self.mirror,self.mirror)
 def test_null_is_preserved(self):
    self.assertIsNone(encode(None,'SCALED4'))
    self.assertIsNone(encode(None,'BOOLEAN'))

if __name__=='__main__':unittest.main()
