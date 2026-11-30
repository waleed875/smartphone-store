"""Exact-money PostgreSQL mirror -> typed SQLite staging (NOT an application DB).

Reads a verified inspection mirror without changing it. NUMERIC(18,4) columns
become INTEGER values in 1/10000 units; other high-precision numerics remain
TEXT. No PostgreSQL constraints, foreign keys or app SQL are transplanted here.
A successful stage is NOT authorization to switch the production application.
"""
import argparse
from contextlib import contextmanager
from decimal import Decimal, InvalidOperation, localcontext
from hashlib import sha256
from itertools import zip_longest
import json
import os
from pathlib import Path
import re
import sqlite3
import tempfile

from mirror_export import quoted, verify_mirror

KIND = 'TYPED_STAGING_ONLY_NOT_APPLICATION_DATABASE'
MAX_MONEY_UNITS = 10**18 - 1
SQLITE_MIN = -(2**63)
SQLITE_MAX = 2**63 - 1

@contextmanager
def read_only(path):
    if not Path(path).is_file():
        raise FileNotFoundError('SQLITE_SOURCE_NOT_FOUND')
    conn = sqlite3.connect(Path(path).resolve().as_uri() + '?mode=ro', uri=True)
    try:
        conn.execute('BEGIN')
        yield conn
    finally:
        conn.rollback()
        conn.close()

def manifest(mirror):
    rows = mirror.execute(
        'SELECT table_name,columns_json,row_count,sha256,number_totals_json '
        'FROM mirror_tables ORDER BY table_name').fetchall()
    return sha256(json.dumps(rows,ensure_ascii=False,
                             separators=(',',':')).encode('utf-8')).hexdigest()

def kind(pg_type):
    t = pg_type.lower().strip()
    if t == 'numeric(18,4)' or t == 'decimal(18,4)':
        return 'SCALED4'
    if t in ('smallint','integer','bigint'):
        return 'INTEGER'
    if t == 'boolean':
        return 'BOOLEAN'
    return 'TEXT'  # NUMERIC(24,8), dates, UUIDs, JSON and others remain lossless text.

def sql_type(type_name):
    return 'INTEGER' if type_name != 'TEXT' else 'TEXT'

def encode(value, type_name):
    if value is None:
        return None
    if type_name == 'TEXT':
        return value
    if type_name == 'BOOLEAN':
        if value == 'true': return 1
        if value == 'false': return 0
        raise ValueError('INVALID_SOURCE_BOOLEAN')
    if type_name == 'INTEGER':
        if not re.fullmatch(r'-?(0|[1-9][0-9]*)', value):
            raise ValueError('INVALID_SOURCE_INTEGER')
        result = int(value)
        if not SQLITE_MIN <= result <= SQLITE_MAX:
            raise ValueError('INTEGER_OVERFLOW')
        return result
    if type_name == 'SCALED4':
        try:
            # Explicit limit means bad/extreme exponents cannot consume unbounded work.
            if len(value) > 80:
                raise ValueError('INVALID_FINANCIAL_VALUE')
            with localcontext() as ctx:
                ctx.prec = 100
                number = Decimal(value)
                if not number.is_finite():
                    raise ValueError('INVALID_FINANCIAL_VALUE')
                scaled = number * Decimal(10000)
                if scaled != scaled.to_integral_value():
                    raise ValueError('MONEY_PRECISION_LOSS')
                result = int(scaled)
        except (InvalidOperation, OverflowError) as exc:
            raise ValueError('INVALID_FINANCIAL_VALUE') from exc
        if abs(result) > MAX_MONEY_UNITS:
            raise ValueError('MONEY_OUT_OF_RANGE')
        return result
    raise ValueError('UNKNOWN_STAGE_TYPE')

def catalog(mirror):
    result = []
    for name, columns_text, count, source_sha, totals in mirror.execute(
            'SELECT table_name,columns_json,row_count,sha256,number_totals_json '
            'FROM mirror_tables ORDER BY table_name'):
        columns = json.loads(columns_text)
        names = [col['name'] for col in columns]
        if not columns or len(names) != len(set(names)):
            raise ValueError('INVALID_SOURCE_CATALOG')
        result.append((name,columns,count,source_sha))
    if not result: raise ValueError('EMPTY_SOURCE_CATALOG')
    return result

def stage_name(name):
    return 'staged__' + name

def compare(mirror, staged):
    verify_mirror(mirror)
    meta = dict(staged.execute('SELECT key,value FROM stage_info'))
    tables = catalog(mirror)
    source_hash = manifest(mirror)
    if (meta.get('kind') != KIND or meta.get('source_manifest_sha256') != source_hash
            or meta.get('table_count') != str(len(tables))):
        raise ValueError('STAGE_MANIFEST_MISMATCH')
    expected_names = {stage_name(name) for name,_,_,_ in tables}
    actual_names = {row[0] for row in staged.execute(
        "SELECT name FROM sqlite_master WHERE type='table' AND name LIKE 'staged__%'")}
    if actual_names != expected_names:
        raise ValueError('STAGE_TABLE_CATALOG_MISMATCH')
    metadata = {row[0]:(row[1],row[2]) for row in staged.execute(
        'SELECT table_name,row_count,source_sha256 FROM stage_tables')}
    if set(metadata) != {name for name,_,_,_ in tables}:
        raise ValueError('STAGE_TABLE_CATALOG_MISMATCH')
    sentinel = object()
    for name,columns,count,source_sha in tables:
        if metadata[name] != (count,source_sha):
            raise ValueError('STAGE_SOURCE_MISMATCH')
        types = [kind(c['type']) for c in columns]
        fields = [c['name'] for c in columns]
        dest = quoted(stage_name(name))
        expected_schema = [('__row_number','INTEGER')] + [
            (field,sql_type(k)) for field,k in zip(fields,types)]
        actual_schema = [(r[1],r[2]) for r in staged.execute(
            'PRAGMA table_info(' + dest + ')')]
        if actual_schema != expected_schema:
            raise ValueError('STAGE_SCHEMA_MISMATCH')
        keys = ','.join(quoted(field) for field in fields)
        src_rows = mirror.execute('SELECT "__row_number",'+keys+' FROM '+
                                  quoted('source__'+name)+' ORDER BY "__row_number"')
        dst_rows = staged.execute('SELECT "__row_number",'+keys+' FROM '+
                                  dest+' ORDER BY "__row_number"')
        seen = 0
        for original,converted in zip_longest(src_rows,dst_rows,fillvalue=sentinel):
            if original is sentinel or converted is sentinel:
                raise ValueError('STAGE_ROW_COUNT_MISMATCH')
            expected = (original[0],) + tuple(
                encode(v,k) for v,k in zip(original[1:],types))
            if expected != converted:
                raise ValueError('STAGE_VALUE_MISMATCH: '+name)
            seen += 1
        if seen != count:
            raise ValueError('STAGE_ROW_COUNT_MISMATCH')
    if staged.execute('PRAGMA integrity_check').fetchone()[0] != 'ok':
        raise ValueError('STAGE_INTEGRITY_FAILED')
    return len(tables)

def create(mirror_path, output_path):
    source = Path(mirror_path).resolve()
    output = Path(output_path).resolve()
    if source == output: raise ValueError('SOURCE_EQUALS_DESTINATION')
    if output.exists(): raise FileExistsError('DESTINATION_EXISTS')
    output.parent.mkdir(parents=True,exist_ok=True)
    fd,tmp = tempfile.mkstemp(prefix='.sqlite-typed-stage-',suffix='.db',
                              dir=output.parent)
    os.close(fd)
    temporary = Path(tmp)
    try:
        with read_only(source) as mirror:
            verify_mirror(mirror)
            with sqlite3.connect(temporary) as db:
                db.execute('PRAGMA synchronous=FULL')
                db.execute('PRAGMA foreign_keys=ON')
                db.execute('CREATE TABLE stage_info(key TEXT PRIMARY KEY,value TEXT NOT NULL) STRICT')
                db.execute('CREATE TABLE stage_tables(table_name TEXT PRIMARY KEY, '
                           'row_count INTEGER NOT NULL,source_sha256 TEXT NOT NULL) STRICT')
                db.execute('BEGIN IMMEDIATE')
                db.executemany('INSERT INTO stage_info VALUES (?,?)',[
                    ('kind',KIND),('source_manifest_sha256',manifest(mirror)),
                    ('table_count',str(len(catalog(mirror))))])
                for name,columns,count,source_sha in catalog(mirror):
                    types = [kind(c['type']) for c in columns]
                    fields = [c['name'] for c in columns]
                    ddl = ','.join(quoted(field)+' '+sql_type(k) for field,k in zip(fields,types))
                    table = quoted(stage_name(name))
                    db.execute('CREATE TABLE '+table+
                               ' ("__row_number" INTEGER PRIMARY KEY,'+ddl+') STRICT')
                    placeholders = ','.join('?' for _ in range(len(fields)+1))
                    src_cols = ','.join(quoted(field) for field in fields)
                    source_rows = mirror.execute(
                        'SELECT "__row_number",'+src_cols+' FROM '+
                        quoted('source__'+name)+' ORDER BY "__row_number"')
                    for row in source_rows:
                        values = (row[0],)+tuple(encode(v,k) for v,k in zip(row[1:],types))
                        db.execute('INSERT INTO '+table+' VALUES ('+placeholders+')',values)
                    db.execute('INSERT INTO stage_tables VALUES (?,?,?)',
                               (name,count,source_sha))
                db.commit()
                compare(mirror,db)
        # Exclusive publication: an existing client file must never be replaced,
        # even if created concurrently at the final destination.
        os.link(temporary,output)
        return output
    finally:
        if temporary.exists(): temporary.unlink()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mirror',type=Path,required=True)
    command = parser.add_mutually_exclusive_group(required=True)
    command.add_argument('--output',type=Path)
    command.add_argument('--verify',type=Path)
    a = parser.parse_args()
    if a.output:
        created = create(a.mirror,a.output)
        print('Typed SQLite STAGING ONLY (NOT a runnable application DB):',created)
    else:
        with read_only(a.mirror) as mirror, read_only(a.verify) as db:
            total = compare(mirror,db)
        print('Typed SQLite staging verified:',total,'tables')

if __name__ == '__main__':
    main()
