"""Read-only PostgreSQL -> SQLite inspection mirror. NOT a runnable app DB.

Requires Python standard library and psql only on the migration workstation.
All public tables are exported in one REPEATABLE READ READ ONLY transaction.
Monetary values and high-precision costs are stored as TEXT, never floats.
Existing destination files are never overwritten.
"""
import argparse
import csv
from decimal import Decimal, InvalidOperation
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import tempfile

CATALOG_SQL = """SELECT coalesce(json_agg(json_build_object('table', c.relname, 'columns',
 (SELECT json_agg(json_build_object('name',a.attname,'type',format_type(a.atttypid,a.atttypmod))
 ORDER BY a.attnum) FROM pg_attribute a
 WHERE a.attrelid=c.oid AND a.attnum>0 AND NOT a.attisdropped))
 ORDER BY c.relname),'[]'::json)::text
 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
 WHERE n.nspname='public' AND c.relkind IN ('r','p') AND NOT c.relispartition"""

SCHEMA = """
CREATE TABLE mirror_info(key TEXT PRIMARY KEY,value TEXT NOT NULL) STRICT;
CREATE TABLE mirror_tables(
 table_name TEXT PRIMARY KEY,columns_json TEXT NOT NULL,
 row_count INTEGER NOT NULL,sha256 TEXT NOT NULL,number_totals_json TEXT NOT NULL
) STRICT;
"""

def quoted(name):
    if not isinstance(name,str) or not name or '\x00' in name:
        raise ValueError('INVALID_SQL_IDENTIFIER')
    return '"' + name.replace('"','""') + '"'

def copy_literal(path):
    path=str(path.resolve()).replace('\\','/')
    if '\n' in path or '\r' in path:
        raise ValueError('INVALID_OUTPUT_PATH')
    return "'" + path.replace("'","''") + "'"

def as_text(value):
    if value is None: return None
    if isinstance(value,bool): return 'true' if value else 'false'
    if isinstance(value,Decimal):
        if not value.is_finite(): raise ValueError('INVALID_NUMERIC')
        return format(value,'f')
    if isinstance(value,int): return str(value)
    if isinstance(value,str): return value
    if isinstance(value,(list,dict)):
        return json.dumps(value,ensure_ascii=False,separators=(',',':'),default=as_text)
    raise ValueError('UNSUPPORTED_POSTGRES_JSON_TYPE')

def parse_row(raw,columns):
    def reject(v): raise ValueError('NONFINITE_JSON_VALUE: '+v)
    row=json.loads(raw,parse_float=Decimal,parse_int=int,parse_constant=reject)
    if not isinstance(row,dict) or set(row)!={c['name'] for c in columns}:
        raise ValueError('MIRROR_SCHEMA_MISMATCH')
    return [as_text(row[c['name']]) for c in columns]

def is_numeric(kind):
    return bool(re.match(r'^(numeric|decimal|smallint|integer|bigint)(\b|\()',kind.lower()))

def totals_for(columns):
    return {c['name']:Decimal(0) for c in columns if is_numeric(c['type'])}

def add_totals(totals,columns,values):
    for c,v in zip(columns,values):
        if v is not None and c['name'] in totals:
            try:
                amount=Decimal(v)
                if not amount.is_finite(): raise ValueError('NONFINITE_FINANCIAL_VALUE')
                totals[c['name']]+=amount
            except InvalidOperation as exc:
                raise ValueError('INVALID_FINANCIAL_VALUE') from exc

def canonical(columns,values):
    return json.dumps(dict(zip([c['name'] for c in columns],values)),
                      ensure_ascii=False,sort_keys=True,separators=(',',':')).encode('utf-8')+b'\n'

def verify_mirror(conn):
    if conn.execute('PRAGMA integrity_check').fetchone()[0]!='ok':
        raise ValueError('SQLITE_INTEGRITY_CHECK_FAILED')
    info=dict(conn.execute('SELECT key,value FROM mirror_info'))
    if info.get('kind')!='INSPECTION_ONLY_NOT_APPLICATION_DATABASE':
        raise ValueError('NOT_A_MIRROR_DATABASE')
    expected_count=int(info.get('expected_table_count','-1'))
    expected_catalog_hash=info.get('catalog_sha256','')
    table_rows=conn.execute(
        'SELECT table_name,columns_json,row_count,sha256,number_totals_json FROM mirror_tables ORDER BY table_name').fetchall()
    catalog_blob=json.dumps(
        [(name,cols) for name,cols,_,_,_ in table_rows],
        ensure_ascii=False,separators=(',',':')).encode('utf-8')
    if (expected_count<=0 or len(table_rows)!=expected_count or
            sha256(catalog_blob).hexdigest()!=expected_catalog_hash):
        raise ValueError('MIRROR_CATALOG_INCOMPLETE')
    for name,cols_text,n,expected,sums_text in table_rows:
        cols=json.loads(cols_text)
        fields=','.join(quoted(c['name']) for c in cols)
        digest=sha256()
        actual=totals_for(cols)
        count=0
        for row in conn.execute(f'SELECT {fields} FROM {quoted("source__"+name)} ORDER BY "__row_number"'):
            digest.update(canonical(cols,row))
            add_totals(actual,cols,row)
            count+=1
        if (count!=n or digest.hexdigest()!=expected or
                {k:str(v) for k,v in actual.items()}!=json.loads(sums_text)):
            raise ValueError('MIRROR_RECONCILIATION_FAILED: '+name)
    return True

def write_mirror(csv_dir,catalog,output):
    target=Path(output).resolve()
    target.parent.mkdir(parents=True,exist_ok=True)
    if target.exists(): raise FileExistsError('DESTINATION_EXISTS')
    fd,tmp=tempfile.mkstemp(prefix='.smartphone-sqlite-mirror-',suffix='.db',dir=target.parent)
    os.close(fd)
    temp=Path(tmp)
    try:
        conn=sqlite3.connect(temp)
        try:
            conn.execute('PRAGMA synchronous=FULL')
            conn.executescript(SCHEMA)
            conn.execute('BEGIN IMMEDIATE')
            conn.execute("INSERT INTO mirror_info VALUES ('kind','INSPECTION_ONLY_NOT_APPLICATION_DATABASE')")
            conn.execute("INSERT INTO mirror_info VALUES ('format_version','1')")
            if not catalog: raise ValueError('SOURCE_HAS_NO_PUBLIC_TABLES')
            names=set()
            expected_catalog=json.dumps(
                [(t['table'],json.dumps(t['columns'],ensure_ascii=False)) for t in sorted(catalog,key=lambda t:t['table'])],
                ensure_ascii=False,separators=(',',':')).encode('utf-8')
            conn.execute("INSERT INTO mirror_info VALUES ('expected_table_count',?)",(str(len(catalog)),))
            conn.execute("INSERT INTO mirror_info VALUES ('catalog_sha256',?)",(sha256(expected_catalog).hexdigest(),))
            for i,t in enumerate(catalog):
                name=t['table'];cols=t['columns']
                if name in names or not cols: raise ValueError('INVALID_SOURCE_CATALOG')
                names.add(name)
                labels=[c['name'] for c in cols]
                if len(set(labels))!=len(labels): raise ValueError('DUPLICATE_COLUMNS')
                table=quoted('source__'+name)
                ddl=','.join(quoted(c)+' TEXT' for c in labels)
                conn.execute(f'CREATE TABLE {table} ("__row_number" INTEGER PRIMARY KEY,{ddl}) STRICT')
                insert=f'INSERT INTO {table} VALUES ('+','.join(['?']*(len(cols)+1))+')'
                digest=sha256();sums=totals_for(cols);count=0
                with (Path(csv_dir)/f'{i:05d}.csv').open('r',encoding='utf-8',newline='') as stream:
                    for record in csv.reader(stream):
                        if len(record)!=1: raise ValueError('INVALID_CSV_RECORD')
                        values=parse_row(record[0],cols)
                        conn.execute(insert,(count+1,*values))
                        digest.update(canonical(cols,values))
                        add_totals(sums,cols,values)
                        count+=1
                conn.execute('INSERT INTO mirror_tables VALUES (?,?,?,?,?)',
                     (name,json.dumps(cols,ensure_ascii=False),count,digest.hexdigest(),
                      json.dumps({k:str(v) for k,v in sums.items()},sort_keys=True)))
            conn.commit()
            verify_mirror(conn)
        finally: conn.close()
        # An atomic hard link fails if the destination appeared meanwhile.
        # os.replace() would silently overwrite a client's unrelated database.
        # tmp is created in the same directory, so link() remains on one volume.
        try: temp.chmod(0o600)
        except OSError: pass
        try:
            os.link(temp,target)
        except FileExistsError as exc:
            raise FileExistsError('DESTINATION_EXISTS') from exc
        return target
    finally:
        if temp.exists(): temp.unlink()

def psql_args(host,port,user,database):
    return ['psql','-X','-w','-q','-v','ON_ERROR_STOP=1','-h',host,
            '-p',str(port),'-U',user,'-d',database]

def export_postgres(host,port,user,database,output,sslmode='verify-full',
                    sslrootcert=None,allow_insecure_local=False):
    if not allow_insecure_local and sslmode!='verify-full':
        raise ValueError('TLS_VERIFY_FULL_REQUIRED')
    if allow_insecure_local and host not in ('localhost','127.0.0.1','::1'):
        raise ValueError('INSECURE_MODE_REQUIRES_LOOPBACK')
    if sslrootcert and not Path(sslrootcert).is_file():
        raise FileNotFoundError('TLS_CA_NOT_FOUND')
    if Path(output).exists(): raise FileExistsError('DESTINATION_EXISTS')
    env=os.environ.copy()
    env['PGSSLMODE']='disable' if allow_insecure_local else sslmode
    env['PGCLIENTENCODING']='UTF8'
    env['PGCONNECT_TIMEOUT']='10'
    if sslrootcert: env['PGSSLROOTCERT']=str(Path(sslrootcert).resolve())
    args=psql_args(host,port,user,database)
    response=subprocess.run(args+['-A','-t','-c',CATALOG_SQL],
                            text=True,encoding='utf-8',capture_output=True,
                            env=env,check=True)
    catalog=json.loads(response.stdout.strip())
    if not isinstance(catalog,list) or not catalog:
        raise ValueError('NO_SOURCE_TABLES')
    required={'flyway_schema_history','sales','sale_items','journal_entries',
              'journal_entry_lines','stock_balances','inventory_serial_items',
              'serial_identifiers'}
    missing=required-{t['table'] for t in catalog}
    if missing: raise ValueError('NOT_SMARTPHONE_STORE_SCHEMA: '+','.join(sorted(missing)))
    with tempfile.TemporaryDirectory(prefix='ss-pg-transfer-') as workspace:
        sql=['BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;']
        for i,t in enumerate(catalog):
            file=Path(workspace)/f'{i:05d}.csv'
            # Cast every source field to PostgreSQL TEXT first. In particular,
            # JSONB and arrays must remain original PostgreSQL-typed text:
            # recursively decoding JSON then re-encoding it as Python JSON can
            # silently turn decimal JSON numbers into quoted strings.
            cols=t['columns']
            fields=','.join('(p.'+quoted(c['name'])+')::text AS '+quoted(c['name']) for c in cols)
            sql.append('\\copy (SELECT row_to_json(t) FROM (SELECT '+fields+
                       ' FROM '+quoted('public')+'.'+quoted(t['table'])+
                       ' AS p) AS t) TO '+copy_literal(file)+' WITH (FORMAT csv)')
        sql.append('COMMIT;')
        subprocess.run(args,input='\n'.join(sql)+'\n',text=True,encoding='utf-8',
                       capture_output=True,env=env,check=True)
        return write_mirror(workspace,catalog,output)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--host',default='127.0.0.1')
    p.add_argument('--port',default=5432,type=int)
    p.add_argument('--user',default='postgres')
    p.add_argument('--database',default='smartphone_store')
    p.add_argument('--output',type=Path)
    p.add_argument('--verify',type=Path)
    p.add_argument('--sslmode',default='verify-full')
    p.add_argument('--sslrootcert',type=Path)
    p.add_argument('--allow-insecure-local',action='store_true')
    a=p.parse_args()
    if bool(a.output)==bool(a.verify): p.error('Specify exactly one of --output or --verify')
    if a.verify:
        with sqlite3.connect(f'file:{a.verify.resolve()}?mode=ro',uri=True) as db:
            verify_mirror(db)
        print('Read-only inspection mirror verified:',a.verify)
    else:
        dest=export_postgres(a.host,a.port,a.user,a.database,a.output,
                             a.sslmode,a.sslrootcert,a.allow_insecure_local)
        print('SQLite INSPECTION-ONLY mirror created:',dest)
        print('Do NOT use as a production Smartphone Store database.')

if __name__=='__main__':
    main()
