"""Fail-closed tests for an isolated, relational SQLite inventory projection."""
import copy
from pathlib import Path
import os
import sqlite3
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from catalog_inventory_projection import create, verify, read_only, TABLES, KIND

BASE = {
 'brands':[dict(id='b1',name='Brand')],
 'categories':[dict(id='c1',name='هواتف')],
 'warehouses':[dict(id='w1',name='Store')],
 'products':[dict(id='p1',name='Phone',brand_id='b1',category_id='c1',tracking='SERIALIZED'),
             dict(id='p2',name='Cable',brand_id=None,category_id=None,tracking='QUANTITY')],
 'product_variants':[
    dict(id='v1',product_id='p1',name='Black',sku='PHONE1',sale_price=5000000,minimum_price=2000000,reorder_level=1,active=1),
    dict(id='v2',product_id='p2',name='USB-C',sku='CABLE1',sale_price=200000,minimum_price=100000,reorder_level=3,active=1)],
 'product_barcodes':[dict(id='bc1',variant_id='v1',value='3700000000000')],
 'stock_balances':[
    dict(variant_id='v1',warehouse_id='w1',quantity=1,average_cost='250.00000000',total_cost='250.0000'),
    dict(variant_id='v2',warehouse_id='w1',quantity=3,average_cost='20.00000000',total_cost='60.0000')],
 'inventory_serial_items':[
    dict(id='s1',variant_id='v1',warehouse_id='w1',actual_cost='250.00000000',status='RETURNED_PENDING_INSPECTION')],
 'serial_identifiers':[
    dict(id='i1',serial_item_id='s1',kind='IMEI',slot=1,value='359881234567890'),
    dict(id='i2',serial_item_id='s1',kind='IMEI',slot=2,value='359881234567891')],
 'stock_movements':[
    dict(id='m1',variant_id='v1',warehouse_id='w1',serial_item_id='s1',movement_type='OPENING',quantity_delta=1,unit_cost='250.00000000'),
    dict(id='m2',variant_id='v2',warehouse_id='w1',serial_item_id=None,movement_type='OPENING',quantity_delta=3,unit_cost='20.00000000')]
}

class CatalogInventoryProjectionTests(unittest.TestCase):
 def setUp(self):
    self.tmp=TemporaryDirectory()
    self.addCleanup(self.tmp.cleanup)
    folder=Path(self.tmp.name)
    self.mirror=folder/'mirror.db'; self.stage=folder/'stage.db'
    self.output=folder/'projection.db'; self.data=copy.deepcopy(BASE)
    with sqlite3.connect(self.mirror): pass

 def fixture(self):
    # Simulate the typed stage; the CI pipeline also validates REAL PostgreSQL
    # -> inspection mirror -> typed stage -> linked inventory projection.
    with sqlite3.connect(self.stage) as db:
        db.execute('CREATE TABLE stage_info(key TEXT PRIMARY KEY,value TEXT NOT NULL) STRICT')
        db.execute('CREATE TABLE stage_tables(table_name TEXT PRIMARY KEY,row_count INTEGER NOT NULL) STRICT')
        db.executemany('INSERT INTO stage_info VALUES (?,?)',[
            ('kind','TYPED_STAGING_ONLY_NOT_APPLICATION_DATABASE'),
            ('source_manifest_sha256','a'*64)])
        for table,(_,fields) in TABLES.items():
            rows=self.data[table]
            declarations=[]
            for field in fields:
                sample=next((r[field] for r in rows if r[field] is not None),None)
                declarations.append('"'+field+'" '+('INTEGER' if isinstance(sample,int) else 'TEXT'))
            db.execute('CREATE TABLE "staged__'+table+'" ("__row_number" INTEGER PRIMARY KEY,'+
                       ','.join(declarations)+') STRICT')
            for i,row in enumerate(rows,1):
                db.execute('INSERT INTO "staged__'+table+'" VALUES ('+
                           ','.join('?' for _ in range(len(fields)+1))+')',
                           (i,*[row[f] for f in fields]))
            db.execute('INSERT INTO stage_tables VALUES (?,?)',(table,len(rows)))

 def build(self):
    self.fixture()
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        create(self.mirror,self.stage,self.output)

 def test_strict_fk_exact_cost_and_imei_quarantine(self):
    self.build()
    with read_only(self.output) as db:
        self.assertEqual(KIND,dict(db.execute('SELECT * FROM projection_info'))['kind'])
        self.assertTrue(db.execute("SELECT sql FROM sqlite_master WHERE name='ci_stock_balances'").fetchone()[0].endswith('STRICT'))
        self.assertEqual(200000,db.execute("SELECT sale_price FROM ci_product_variants WHERE id='v2'").fetchone()[0])
        self.assertEqual('250.00000000',db.execute('SELECT actual_cost FROM ci_inventory_serial_items').fetchone()[0])
        self.assertEqual('RETURNED_PENDING_INSPECTION',db.execute('SELECT status FROM ci_inventory_serial_items').fetchone()[0])
        self.assertEqual([],db.execute('PRAGMA foreign_key_check').fetchall())
    with read_only(self.mirror) as src,read_only(self.stage) as stage,read_only(self.output) as dst:
        with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
            self.assertEqual(10,verify(src,stage,dst))

 def test_orphan_product_rejected(self):
    self.data['products'][0]['brand_id']='missing';self.fixture()
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        with self.assertRaises(sqlite3.IntegrityError):
            create(self.mirror,self.stage,self.output)
    self.assertFalse(self.output.exists())

 def test_duplicate_imei_in_second_slot_rejected(self):
    self.data['inventory_serial_items'].append(dict(id='s2',variant_id='v1',warehouse_id='w1',actual_cost='250.00000000',status='AVAILABLE'))
    self.data['serial_identifiers'].append(dict(id='i3',serial_item_id='s2',kind='IMEI',slot=2,value='359881234567890'))
    self.fixture()
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        with self.assertRaises(sqlite3.IntegrityError):create(self.mirror,self.stage,self.output)
    self.assertFalse(self.output.exists())

 def test_stock_balance_mismatch_rejected(self):
    self.data['stock_movements'][1]['quantity_delta']=2;self.fixture()
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        with self.assertRaisesRegex(ValueError,'STOCK_MOVEMENT_RECONCILIATION_FAILED'):
            create(self.mirror,self.stage,self.output)

 def test_missing_imei_rejected(self):
    self.data['serial_identifiers']=[];self.fixture()
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        with self.assertRaisesRegex(ValueError,'SERIAL_IDENTIFIER_MISSING'):
            create(self.mirror,self.stage,self.output)

 def test_cost_precision_failure_rejected(self):
    self.data['stock_balances'][0]['total_cost']='250.00001';self.fixture()
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        with self.assertRaisesRegex(ValueError,'INVALID_HIGH_PRECISION_COST'):
            create(self.mirror,self.stage,self.output)

 def test_projection_tampering_detected(self):
    self.build()
    with sqlite3.connect(self.output) as db:
        db.execute("UPDATE ci_stock_balances SET total_cost='251.0000' WHERE variant_id='v1'")
    with read_only(self.mirror) as src,read_only(self.stage) as stage,read_only(self.output) as dst:
        with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
            with self.assertRaisesRegex(ValueError,'PROJECTION_VALUE_MISMATCH'):
                verify(src,stage,dst)
    with sqlite3.connect(self.output) as db:
        db.execute('DROP INDEX ci_stock_movement_lookup')
    with read_only(self.mirror) as src,read_only(self.stage) as stage,read_only(self.output) as dst:
        with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
            with self.assertRaisesRegex(ValueError,'PROJECTION_SCHEMA_MISMATCH'):
                verify(src,stage,dst)

 def test_existing_destination_or_race_preserved(self):
    self.fixture();self.output.write_text('client data',encoding='utf-8')
    with self.assertRaises(FileExistsError):create(self.mirror,self.stage,self.output)
    self.assertEqual('client data',self.output.read_text(encoding='utf-8'))
    self.output.unlink()
    real_link=os.link
    def collision(src,dest):
        Path(dest).write_text('client data',encoding='utf-8')
        return real_link(src,dest)
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10),patch('catalog_inventory_projection.os.link',side_effect=collision):
        with self.assertRaises(FileExistsError):create(self.mirror,self.stage,self.output)
    self.assertEqual('client data',self.output.read_text(encoding='utf-8'))

 def test_incomplete_typed_stage_rejected(self):
    self.fixture()
    with sqlite3.connect(self.stage) as db:
        db.execute("DELETE FROM stage_tables WHERE table_name='stock_movements'")
    with patch('catalog_inventory_projection.verify_typed_stage',return_value=10):
        with self.assertRaisesRegex(ValueError,'INCOMPLETE_INVENTORY_STAGE'):
            create(self.mirror,self.stage,self.output)

if __name__=='__main__':unittest.main()
