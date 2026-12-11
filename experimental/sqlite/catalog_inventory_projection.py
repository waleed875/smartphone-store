"""Read-only, relational SQLite projection of real Smartphone Store catalog/stock.

Input: a VERIFIED typed stage from the exact PostgreSQL inspection mirror.
Output: a separate STRICT SQLite file with FKs, IMEI constraints, exact-cost TEXT,
and 4-decimal sale prices in integer units. NOT a runnable application DB.
No production code or customer database is modified.
"""
import argparse
from decimal import Decimal, InvalidOperation, localcontext
from hashlib import sha256
from itertools import zip_longest
import json
import os
from pathlib import Path
import sqlite3
import tempfile

from typed_stage import compare as verify_typed_stage, read_only

KIND = 'CATALOG_INVENTORY_PROJECTION_NOT_APPLICATION_DB'

# Ordered parent-to-child to enforce real foreign keys on import.
# __source_row is a verification key, NOT an application-facing field.
TABLES = {
 'brands': ('''CREATE TABLE ci_brands (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 120)
 ) STRICT''', ('id','name')),
 'categories': ('''CREATE TABLE ci_categories (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 120)
 ) STRICT''', ('id','name')),
 'warehouses': ('''CREATE TABLE ci_warehouses (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 120)
 ) STRICT''', ('id','name')),
 'products': ('''CREATE TABLE ci_products (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 160),
    brand_id TEXT REFERENCES ci_brands(id),
    category_id TEXT REFERENCES ci_categories(id),
    tracking TEXT NOT NULL CHECK(tracking IN ('SERIALIZED','QUANTITY'))
 ) STRICT''', ('id','name','brand_id','category_id','tracking')),
 'product_variants': ('''CREATE TABLE ci_product_variants (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    product_id TEXT NOT NULL REFERENCES ci_products(id),
    name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 160),
    sku TEXT NOT NULL UNIQUE CHECK(length(sku) BETWEEN 1 AND 80 AND sku=upper(trim(sku))),
    sale_price INTEGER NOT NULL CHECK(sale_price>=0),
    minimum_price INTEGER NOT NULL CHECK(minimum_price>=0 AND minimum_price<=sale_price),
    reorder_level INTEGER NOT NULL CHECK(reorder_level>=0),
    active INTEGER NOT NULL CHECK(active IN (0,1))
 ) STRICT''', ('id','product_id','name','sku','sale_price','minimum_price','reorder_level','active')),
 'product_barcodes': ('''CREATE TABLE ci_product_barcodes (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    variant_id TEXT NOT NULL REFERENCES ci_product_variants(id),
    value TEXT NOT NULL UNIQUE CHECK(length(trim(value)) BETWEEN 1 AND 160 AND value=trim(value))
 ) STRICT''', ('id','variant_id','value')),
 'stock_balances': ('''CREATE TABLE ci_stock_balances (
    __source_row INTEGER NOT NULL UNIQUE,
    variant_id TEXT NOT NULL REFERENCES ci_product_variants(id),
    warehouse_id TEXT NOT NULL REFERENCES ci_warehouses(id),
    quantity INTEGER NOT NULL CHECK(quantity>=0),
    average_cost TEXT NOT NULL,
    total_cost TEXT NOT NULL,
    PRIMARY KEY (variant_id,warehouse_id)
 ) STRICT''', ('variant_id','warehouse_id','quantity','average_cost','total_cost')),
 'inventory_serial_items': ('''CREATE TABLE ci_inventory_serial_items (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    variant_id TEXT NOT NULL REFERENCES ci_product_variants(id),
    warehouse_id TEXT NOT NULL REFERENCES ci_warehouses(id),
    actual_cost TEXT NOT NULL,
    status TEXT NOT NULL CHECK(status IN (
        'AVAILABLE','RESERVED','SOLD','RETURNED_PENDING_INSPECTION',
        'DAMAGED','IN_REPAIR','RETURNED_TO_SUPPLIER','LOST'))
 ) STRICT''', ('id','variant_id','warehouse_id','actual_cost','status')),
 'serial_identifiers': ('''CREATE TABLE ci_serial_identifiers (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    serial_item_id TEXT NOT NULL REFERENCES ci_inventory_serial_items(id),
    kind TEXT NOT NULL CHECK(kind IN ('IMEI','SERIAL')),
    slot INTEGER NOT NULL,
    value TEXT NOT NULL,
    CHECK ((kind='IMEI' AND slot IN (1,2) AND length(value)=15
             AND value NOT GLOB '*[^0-9]*') OR
           (kind='SERIAL' AND slot=1 AND length(value)>0
             AND value=upper(trim(value)))),
    UNIQUE(serial_item_id,kind,slot),
    UNIQUE(kind,value)
 ) STRICT''', ('id','serial_item_id','kind','slot','value')),
 'stock_movements': ('''CREATE TABLE ci_stock_movements (
    __source_row INTEGER NOT NULL UNIQUE,
    id TEXT NOT NULL PRIMARY KEY,
    variant_id TEXT NOT NULL REFERENCES ci_product_variants(id),
    warehouse_id TEXT NOT NULL REFERENCES ci_warehouses(id),
    serial_item_id TEXT REFERENCES ci_inventory_serial_items(id),
    movement_type TEXT NOT NULL CHECK(movement_type IN (
       'OPENING','PURCHASE','SALE','SALE_RETURN','PURCHASE_RETURN',
       'ADJUSTMENT_IN','ADJUSTMENT_OUT','TRANSFER_IN','TRANSFER_OUT','DAMAGE','LOSS')),
    quantity_delta INTEGER NOT NULL CHECK(quantity_delta<>0),
    unit_cost TEXT NOT NULL,
    CHECK(serial_item_id IS NULL OR abs(quantity_delta)=1)
 ) STRICT''', ('id','variant_id','warehouse_id','serial_item_id',
              'movement_type','quantity_delta','unit_cost')),
}
INDEXES = (
 'CREATE INDEX ci_serial_by_variant_status ON ci_inventory_serial_items(variant_id,status)',
 'CREATE INDEX ci_stock_movement_lookup ON ci_stock_movements(variant_id,warehouse_id)',
)
COST_FIELDS = {
 ('stock_balances','average_cost'):(24,8,False),
 ('stock_balances','total_cost'):(24,4,False),
 ('inventory_serial_items','actual_cost'):(24,8,True),
 ('stock_movements','unit_cost'):(24,8,False),
}

def exact_cost(value, precision, scale, strictly_positive):
    if not isinstance(value,str) or len(value)>80:
        raise ValueError('INVALID_HIGH_PRECISION_COST')
    try:
        with localcontext() as ctx:
            ctx.prec = 100
            number = Decimal(value)
            if not number.is_finite() or number < 0 or (strictly_positive and number==0):
                raise ValueError('INVALID_HIGH_PRECISION_COST')
            scaled = number * (10**scale)
            if scaled != scaled.to_integral_value() or scaled >= 10**precision:
                raise ValueError('INVALID_HIGH_PRECISION_COST')
    except (InvalidOperation, OverflowError) as exc:
        raise ValueError('INVALID_HIGH_PRECISION_COST') from exc
    return value  # retain source text exactly, never cast to float

def stage_manifest(stage):
    meta = dict(stage.execute('SELECT key,value FROM stage_info'))
    if meta.get('kind')!='TYPED_STAGING_ONLY_NOT_APPLICATION_DATABASE':
        raise ValueError('INVALID_TYPED_STAGE')
    result=meta.get('source_manifest_sha256','')
    if len(result)!=64 or any(c not in '0123456789abcdef' for c in result):
        raise ValueError('INVALID_TYPED_STAGE')
    return result

def row_values(table, columns, row):
    result=list(row)
    for i,field in enumerate(columns):
        if (table,field) in COST_FIELDS:
            result[i]=exact_cost(result[i],*COST_FIELDS[(table,field)])
    return result

def schema_hash(conn):
    schemas = conn.execute('''SELECT type,name,sql FROM sqlite_master
        WHERE (name LIKE 'ci_%' OR name IN ('projection_info','projection_tables'))
          AND sql IS NOT NULL ORDER BY type,name''').fetchall()
    return sha256(json.dumps(schemas,ensure_ascii=False,
                             separators=(',',':')).encode('utf-8')).hexdigest()

def stage_tables(stage):
    found = {row[0]:row[1] for row in stage.execute(
        'SELECT table_name,row_count FROM stage_tables')}
    if not set(TABLES)<=found.keys():
        raise ValueError('INCOMPLETE_INVENTORY_STAGE')
    return found

def audit_stock(conn):
    balances = {(variant,warehouse):qty for variant,warehouse,qty in conn.execute(
        'SELECT variant_id,warehouse_id,quantity FROM ci_stock_balances')}
    movements = {(variant,warehouse):qty for variant,warehouse,qty in conn.execute(
        'SELECT variant_id,warehouse_id,sum(quantity_delta) '
        'FROM ci_stock_movements GROUP BY variant_id,warehouse_id')}
    if any(balances.get(k,0)!=movements.get(k,0)
           for k in balances.keys()|movements.keys()):
        raise ValueError('STOCK_MOVEMENT_RECONCILIATION_FAILED')
    if conn.execute('''SELECT count(*) FROM ci_inventory_serial_items si
           JOIN ci_product_variants v ON v.id=si.variant_id
           JOIN ci_products p ON p.id=v.product_id
           WHERE p.tracking<>'SERIALIZED' ''').fetchone()[0]:
        raise ValueError('SERIAL_TRACKING_MISMATCH')
    if conn.execute('''SELECT count(*) FROM ci_inventory_serial_items si
           WHERE NOT EXISTS(SELECT 1 FROM ci_serial_identifiers i
                            WHERE i.serial_item_id=si.id)''').fetchone()[0]:
        raise ValueError('SERIAL_IDENTIFIER_MISSING')
    if conn.execute('''SELECT count(*) FROM ci_stock_movements sm
           JOIN ci_inventory_serial_items si ON si.id=sm.serial_item_id
           WHERE sm.variant_id<>si.variant_id OR sm.warehouse_id<>si.warehouse_id''').fetchone()[0]:
        raise ValueError('SERIAL_STOCK_MOVEMENT_MISMATCH')
    if conn.execute('PRAGMA foreign_key_check').fetchall():
        raise ValueError('INVENTORY_FOREIGN_KEY_MISMATCH')
    if conn.execute('PRAGMA integrity_check').fetchone()[0]!='ok':
        raise ValueError('SQLITE_INTEGRITY_CHECK_FAILED')

def verify(mirror, stage, projected):
    verify_typed_stage(mirror,stage)
    expected_source_hash=stage_manifest(stage)
    metadata=dict(projected.execute('SELECT key,value FROM projection_info'))
    if metadata.get('kind')!=KIND or metadata.get('source_manifest_sha256')!=expected_source_hash:
        raise ValueError('PROJECTION_SOURCE_MISMATCH')
    if metadata.get('schema_sha256')!=schema_hash(projected):
        raise ValueError('PROJECTION_SCHEMA_MISMATCH')
    counts = dict(projected.execute('SELECT table_name,row_count FROM projection_tables'))
    stage_counts=stage_tables(stage)
    if counts!={name:stage_counts[name] for name in TABLES}:
        raise ValueError('PROJECTION_TABLE_CATALOG_MISMATCH')
    sentinel=object()
    for name,(_,fields) in TABLES.items():
        columns=','.join('"'+field+'"' for field in fields)
        origin=stage.execute('SELECT "__row_number",'+columns+' FROM "staged__'+name+'" ORDER BY "__row_number"')
        dest=projected.execute('SELECT "__source_row",'+columns+' FROM "ci_'+name+'" ORDER BY "__source_row"')
        seen=0
        for original,converted in zip_longest(origin,dest,fillvalue=sentinel):
            if original is sentinel or converted is sentinel:
                raise ValueError('PROJECTION_ROW_COUNT_MISMATCH')
            expected=(original[0],*row_values(name,fields,original[1:]))
            if expected!=tuple(converted):
                raise ValueError('PROJECTION_VALUE_MISMATCH: '+name)
            seen+=1
        if seen!=counts[name]:
            raise ValueError('PROJECTION_ROW_COUNT_MISMATCH')
    audit_stock(projected)
    return len(TABLES)

def create(mirror_path, typed_stage_path, output_path):
    source=Path(mirror_path).resolve()
    stage_path=Path(typed_stage_path).resolve()
    target=Path(output_path).resolve()
    if len({source,stage_path,target})!=3:
        raise ValueError('SOURCE_EQUALS_DESTINATION')
    if target.exists():
        raise FileExistsError('DESTINATION_EXISTS')
    target.parent.mkdir(parents=True,exist_ok=True)
    fd,tmp=tempfile.mkstemp(prefix='.sqlite-catalog-projection-',suffix='.db',dir=target.parent)
    os.close(fd)
    temporary=Path(tmp)
    try:
        with read_only(source) as mirror, read_only(stage_path) as stage:
            verify_typed_stage(mirror,stage)
            source_hash=stage_manifest(stage)
            counts=stage_tables(stage)
            with sqlite3.connect(temporary) as db:
                db.execute('PRAGMA foreign_keys=ON')
                db.execute('PRAGMA synchronous=FULL')
                db.execute('BEGIN IMMEDIATE')
                db.execute('CREATE TABLE projection_info (key TEXT PRIMARY KEY, value TEXT NOT NULL) STRICT')
                db.execute('CREATE TABLE projection_tables (table_name TEXT PRIMARY KEY, row_count INTEGER NOT NULL) STRICT')
                db.executemany('INSERT INTO projection_info VALUES (?,?)',[
                    ('kind',KIND),('source_manifest_sha256',source_hash)])
                for name,(ddl,fields) in TABLES.items():
                    db.execute(ddl)
                    columns=','.join('"'+field+'"' for field in fields)
                    source_rows=stage.execute('SELECT "__row_number",'+columns+' FROM "staged__'+name+'" ORDER BY "__row_number"')
                    placeholders=','.join('?' for _ in range(len(fields)+1))
                    for row in source_rows:
                        values=(row[0],*row_values(name,fields,row[1:]))
                        db.execute('INSERT INTO "ci_'+name+'" VALUES ('+placeholders+')',values)
                    db.execute('INSERT INTO projection_tables VALUES (?,?)',(name,counts[name]))
                for index in INDEXES: db.execute(index)
                db.execute('INSERT INTO projection_info VALUES (?,?)',('schema_sha256',schema_hash(db)))
                db.commit()
                verify(mirror,stage,db)
        # Atomic, exclusive, same-directory publication. Never overwrite client data.
        os.link(temporary,target)
        return target
    finally:
        if temporary.exists(): temporary.unlink()

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mirror',required=True,type=Path)
    parser.add_argument('--stage',required=True,type=Path)
    command=parser.add_mutually_exclusive_group(required=True)
    command.add_argument('--output',type=Path)
    command.add_argument('--verify',type=Path)
    args=parser.parse_args()
    if args.output:
        path=create(args.mirror,args.stage,args.output)
        print('READ-ONLY catalog/inventory SQLite projection, NOT application database:',path)
    else:
        with read_only(args.mirror) as mirror,read_only(args.stage) as staged,read_only(args.verify) as projected:
            print('Catalog/inventory projection verified:',verify(mirror,staged,projected),'tables')

if __name__=='__main__':main()
