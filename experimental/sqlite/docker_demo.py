"""Persistent synthetic SQLite smoke demo. Never use on a real store database."""
import argparse
import json
import os
from pathlib import Path
import sqlite3
from tempfile import TemporaryDirectory

from inventory_pilot import add_variant, receive, sell, return_sale, reconcile_stock, setup_inventory
from pilot import initialize, open_database, profit_units, to_units

MARKER = "SMARTPHONE_STORE_SQLITE_DEMO_ONLY_V1"
DATE = "2026-11-29"

def verify(path):
    path = Path(path)
    if not path.is_file():
        raise FileNotFoundError("DEMO_DATABASE_MISSING")
    db = sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)
    try:
        db.execute("BEGIN")
        if db.execute("SELECT kind FROM demo_info").fetchall() != [(MARKER,)]:
            raise ValueError("NOT_A_SQLITE_LAB_DEMO")
        if db.execute("PRAGMA integrity_check").fetchall() != [("ok",)]:
            raise ValueError("SQLITE_INTEGRITY_FAILED")
        if db.execute("PRAGMA foreign_key_check").fetchall() or reconcile_stock(db):
            raise ValueError("SQLITE_STOCK_OR_FOREIGN_KEY_FAILED")
        if db.execute("""SELECT e.id FROM journal_entries e
            LEFT JOIN journal_lines l ON l.entry_id=e.id
            GROUP BY e.id HAVING e.status<>'POSTED' OR count(l.id)<2
            OR sum(l.debit_units)<>sum(l.credit_units)""").fetchall():
            raise ValueError("SQLITE_JOURNAL_FAILED")
        profit = profit_units(db, DATE, "2026-11-30")
        expected = {"net_revenue":to_units("80"),"net_cogs":to_units("40"),
                    "gross_profit":to_units("40"),"expenses":0,
                    "profit_after_expenses":to_units("40")}
        if profit != expected:
            raise ValueError("DEMO_PROFIT_MISMATCH")
        if db.execute("SELECT status FROM pilot_serial_items WHERE id='demo-phone'").fetchall() != [
            ("RETURNED_PENDING_INSPECTION",)]:
            raise ValueError("DEMO_IMEI_QUARANTINE_MISMATCH")
        return {"mode":MARKER,"integrity":"ok","money_scale":10000,**profit}
    finally:
        db.close()

def create(path):
    target = Path(path).resolve()
    if target.exists():
        raise FileExistsError("DESTINATION_EXISTS")
    if not target.parent.is_dir():
        raise FileNotFoundError("DESTINATION_DIRECTORY_REQUIRED")
    with TemporaryDirectory(prefix=".sqlite-demo-", dir=target.parent) as tmp:
        temp = Path(tmp)/"demo.sqlite3"
        db = open_database(temp)
        try:
            initialize(db)
            setup_inventory(db)
            db.execute("CREATE TABLE demo_info(kind TEXT NOT NULL) STRICT")
            db.execute("INSERT INTO demo_info VALUES (?)",(MARKER,))
            add_variant(db,"accessory","QUANTITY")
            add_variant(db,"phone","SERIALIZED")
            receive(db,key="opening",variant="accessory",warehouse="shop",
                    quantity=3,unit_cost="40",date=DATE)
            sell(db,key="sale",variant="accessory",warehouse="shop",
                 quantity=2,unit_price="90",discount="20",date=DATE)
            return_sale(db,key="return",sale_id="sale",quantity=1,date=DATE)
            receive(db,key="phone-opening",variant="phone",warehouse="shop",
                    devices=({"id":"demo-phone","cost":"125.1111","serial":"DEMO001"},),date=DATE)
            sell(db,key="phone-sale",variant="phone",warehouse="shop",
                 quantity=1,unit_price="230",serial_ids=("demo-phone",),date=DATE)
            return_sale(db,key="phone-return",sale_id="phone-sale",
                        quantity=1,serial_ids=("demo-phone",),date=DATE)
            # Publish a self-contained database only after WAL checkpoint + close.
            if db.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()[0] != 0:
                raise ValueError("SQLITE_CHECKPOINT_FAILED")
            if db.execute("PRAGMA journal_mode=DELETE").fetchone()[0] != "delete":
                raise ValueError("SQLITE_JOURNAL_MODE_FAILED")
        finally:
            db.close()
        result = verify(temp)
        os.chmod(temp,0o600)
        os.link(temp,target)  # atomic no-overwrite within this volume
        return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    cmd=p.add_mutually_exclusive_group(required=True)
    cmd.add_argument("--create",type=Path)
    cmd.add_argument("--verify",type=Path)
    a=p.parse_args()
    result=create(a.create) if a.create else verify(a.verify)
    print(json.dumps(result,indent=2))

if __name__=="__main__":
    main()
