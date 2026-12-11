"""Independent read-only financial consistency audit of a SQLite inspection mirror.

This does NOT certify source records or make the mirror runnable.
All arithmetic is Decimal; no floating-point financial calculations.
"""
import argparse
from collections import defaultdict
from decimal import Decimal, InvalidOperation
import json
from pathlib import Path
import sqlite3
from mirror_export import quoted, verify_mirror

def rows(db, table, columns):
    names={r[1] for r in db.execute(f'PRAGMA table_info({quoted("source__"+table)})')}
    if not set(columns)<=names:
        raise ValueError('AUDIT_COLUMN_MISSING: '+table)
    return db.execute('SELECT '+','.join(quoted(c) for c in columns)+
                      ' FROM '+quoted('source__'+table))

def number(value):
    try:
        n=Decimal(value or '0')
        if not n.is_finite(): raise ValueError('NONFINITE_LEDGER_AMOUNT')
        return n
    except InvalidOperation as exc:
        raise ValueError('INVALID_LEDGER_AMOUNT') from exc

def audit(db):
    """Return redacted consistency findings and inspected financial groups."""
    verify_mirror(db)
    tables={r[0] for r in db.execute('SELECT table_name FROM mirror_tables')}
    findings=[];checked=[]
    if {'journal_entries','journal_entry_lines'}<=tables:
        journal={row[0]:[Decimal(0),Decimal(0),0] for row in rows(db,'journal_entries',['id'])}
        for entry,debit,credit in rows(db,'journal_entry_lines',['entry_id','debit','credit']):
            if entry not in journal:
                findings.append('ORPHAN_JOURNAL_LINE')
                continue
            val=journal[entry]
            val[0]+=number(debit);val[1]+=number(credit);val[2]+=1
        for debit,credit,lines in journal.values():
            if lines<2 or debit!=credit: findings.append('UNBALANCED_JOURNAL')
        checked.append('journal_entries')
    if {'stock_balances','stock_movements'}<=tables:
        balances={}
        for variant,warehouse,quantity in rows(db,'stock_balances',
                                                ['variant_id','warehouse_id','quantity']):
            key=(variant,warehouse)
            if key in balances: findings.append('DUPLICATE_STOCK_BALANCE')
            balances[key]=int(quantity)
            if int(quantity)<0: findings.append('NEGATIVE_STOCK')
        movement=defaultdict(int)
        for variant,warehouse,delta in rows(db,'stock_movements',
                                            ['variant_id','warehouse_id','quantity_delta']):
            movement[(variant,warehouse)]+=int(delta)
        for key in balances.keys()|movement.keys():
            if balances.get(key,0)!=movement.get(key,0):
                findings.append('STOCK_MOVEMENT_MISMATCH')
        checked.append('stock_balances')
    if {'sales','sale_items'}<=tables:
        headers={id:(number(subtotal),number(discount),number(total))
                 for id,subtotal,discount,total in rows(db,'sales',
                     ['id','subtotal','discount','total'])}
        sums=defaultdict(lambda:[Decimal(0),Decimal(0),Decimal(0)])
        for sale,gross,share,net in rows(db,'sale_items',
                                        ['sale_id','gross_total','discount_share','net_total']):
            if sale not in headers: findings.append('ORPHAN_SALE_ITEM')
            val=sums[sale];val[0]+=number(gross);val[1]+=number(share);val[2]+=number(net)
        for key,expected in headers.items():
            if tuple(sums[key])!=expected: findings.append('SALE_TOTAL_MISMATCH')
        checked.append('sales')
    if {'sale_returns','sale_return_lines'}<=tables:
        headers={id:(number(total),number(cost)) for id,total,cost in rows(
            db,'sale_returns',['id','total','cost_total'])}
        sums=defaultdict(lambda:[Decimal(0),Decimal(0)])
        for ret,amount,cost in rows(db,'sale_return_lines',
                                    ['return_id','amount','cost_amount']):
            if ret not in headers: findings.append('ORPHAN_RETURN_LINE')
            sums[ret][0]+=number(amount);sums[ret][1]+=number(cost)
        for key,expected in headers.items():
            if tuple(sums[key])!=expected: findings.append('SALE_RETURN_MISMATCH')
        checked.append('sale_returns')
    if {'inventory_serial_items','serial_identifiers'}<=tables:
        serials={id for (id,) in rows(db,'inventory_serial_items',['id'])}
        with_identifier=set();identifiers=set()
        for item,kind,value in rows(db,'serial_identifiers',
                                    ['serial_item_id','kind','value']):
            if item not in serials: findings.append('ORPHAN_SERIAL_IDENTIFIER')
            with_identifier.add(item)
            key=(kind,value)
            if key in identifiers: findings.append('DUPLICATE_IMEI_OR_SERIAL')
            identifiers.add(key)
        if serials-with_identifier: findings.append('SERIAL_WITHOUT_IDENTIFIER')
        checked.append('serial_identifiers')
    return {'passed':not findings,'tables_checked':checked,
            'findings':sorted(set(findings)),'violations':len(findings)}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--verify',type=Path,required=True)
    args=p.parse_args()
    with sqlite3.connect(f'file:{args.verify.resolve()}?mode=ro',uri=True) as db:
        result=audit(db)
    print(json.dumps(result,ensure_ascii=False,indent=2))
    if not result['passed']: raise SystemExit(1)

if __name__=='__main__': main()
