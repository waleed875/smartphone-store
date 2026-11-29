"""Accounting and IMEI life-cycle acceptance tests for isolated SQLite pilot."""
import sqlite3
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from pilot import initialize, open_database, profit_units, to_units, verified_backup
from inventory_pilot import (
    add_variant, receive, sell, return_sale, reconcile_stock, setup_inventory,
)


class InventorySQLiteTests(unittest.TestCase):
    def setUp(self):
        self.tmp=TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.db=open_database(Path(self.tmp.name)/"pilot.sqlite3")
        self.addCleanup(self.db.close)
        initialize(self.db)
        setup_inventory(self.db)
        add_variant(self.db,"accessory","QUANTITY")
        add_variant(self.db,"phone","SERIALIZED")

    def qty_cost(self,variant):
        return self.db.execute(
            "SELECT quantity,cost_units FROM pilot_stock_balances WHERE variant_id=? AND warehouse_id='shop'",
            (variant,)).fetchone()

    def assert_ledger_ok(self):
        self.assertEqual([],reconcile_stock(self.db))
        self.assertEqual([],self.db.execute("""
            SELECT e.id FROM journal_entries e LEFT JOIN journal_lines l ON l.entry_id=e.id
            GROUP BY e.id HAVING e.status<>'POSTED' OR count(l.id)<2
                OR sum(l.debit_units)<>sum(l.credit_units)
        """).fetchall())
        self.assertEqual("ok",self.db.execute("PRAGMA integrity_check").fetchone()[0])

    def test_partial_discounts_and_returns_preserve_stock_and_profits(self):
        self.assertEqual(to_units("120"),receive(
            self.db,key="opening",variant="accessory",warehouse="shop",
            quantity=3,unit_cost="40"))
        self.assertEqual((3,to_units("120")),self.qty_cost("accessory"))
        revenue,cogs=sell(self.db,key="sale",variant="accessory",warehouse="shop",
                          quantity=2,unit_price="90",discount="20")
        self.assertEqual((to_units("160"),to_units("80")),(revenue,cogs))
        self.assertEqual((1,to_units("40")),self.qty_cost("accessory"))
        refund,cost=return_sale(self.db,key="return",sale_id="sale",quantity=1)
        self.assertEqual((to_units("80"),to_units("40")),(refund,cost))
        self.assertEqual((2,to_units("80")),self.qty_cost("accessory"))
        result=profit_units(self.db,"2026-11-29","2026-11-30")
        self.assertEqual(to_units("80"),result["net_revenue"])
        self.assertEqual(to_units("40"),result["net_cogs"])
        self.assertEqual(to_units("40"),result["gross_profit"])
        self.assert_ledger_ok()

    def test_last_unit_sells_exact_remainder_no_rounded_stock_residue(self):
        receive(self.db,key="opening",variant="accessory",warehouse="shop",
                quantity=3,unit_cost="0.3333")
        first=sell(self.db,key="sale-1",variant="accessory",warehouse="shop",
                   quantity=2,unit_price="10")
        last=sell(self.db,key="sale-2",variant="accessory",warehouse="shop",
                  quantity=1,unit_price="10")
        self.assertEqual((0,0),self.qty_cost("accessory"))
        self.assertEqual(to_units("0.9999"),first[1]+last[1])
        return_sale(self.db,key="return-last",sale_id="sale-2",quantity=1)
        self.assertEqual(last[1],self.qty_cost("accessory")[1])
        self.assert_ledger_ok()

    def test_double_sale_and_double_return_rejected_atomically(self):
        receive(self.db,key="opening",variant="accessory",warehouse="shop",
                quantity=2,unit_cost="40")
        sell(self.db,key="sale",variant="accessory",warehouse="shop",
             quantity=2,unit_price="100")
        with self.assertRaises(ValueError):
            sell(self.db,key="sale-again",variant="accessory",warehouse="shop",
                 quantity=1,unit_price="100")
        return_sale(self.db,key="return",sale_id="sale",quantity=1)
        with self.assertRaises(ValueError):
            return_sale(self.db,key="too-many",sale_id="sale",quantity=2)
        with self.assertRaises(sqlite3.IntegrityError):
            return_sale(self.db,key="return",sale_id="sale",quantity=1)
        self.assertEqual((1,to_units("40")),self.qty_cost("accessory"))
        self.assertEqual(1,self.db.execute("SELECT count(*) FROM pilot_returns").fetchone()[0])
        self.assert_ledger_ok()

    def test_imei_slots_share_global_uniqueness_namespace(self):
        receive(self.db,key="phone-open",variant="phone",warehouse="shop",devices=(
            {"id":"unit1","cost":"101.1234","imei1":"123456789012345",
             "imei2":"123456789012346","serial":"SERIAL001"},
        ))
        with self.assertRaises(sqlite3.IntegrityError):
            receive(self.db,key="duplicated-imei",variant="phone",warehouse="shop",devices=(
                {"id":"unit2","cost":"70","imei2":"123456789012345"},
            ))
        self.assertEqual((1,to_units("101.1234")),self.qty_cost("phone"))
        self.assertEqual(1,self.db.execute("SELECT count(*) FROM pilot_serial_items").fetchone()[0])
        self.assert_ledger_ok()

    def test_invalid_imei_or_serial_rejected_without_partial_write(self):
        for key,device in [
            ("bad-imei",{"id":"x1","cost":"30","imei1":"12345"}),
            ("lowercase",{"id":"x2","cost":"30","serial":"low-case"}),
            ("no-identifier",{"id":"x3","cost":"30"}),
            ("duplicate-slots",{"id":"x4","cost":"30","imei1":"123456789012345","imei2":"123456789012345"}),
        ]:
            with self.subTest(key=key),self.assertRaises((sqlite3.IntegrityError,ValueError)):
                receive(self.db,key=key,variant="phone",warehouse="shop",devices=(device,))
        self.assertEqual(0,self.db.execute("SELECT count(*) FROM pilot_serial_items").fetchone()[0])
        self.assert_ledger_ok()

    def test_serial_cost_and_return_inspection_prevent_reselling(self):
        receive(self.db,key="phones",variant="phone",warehouse="shop",devices=(
            {"id":"s1","cost":"125.1111","imei1":"123456789012345"},
            {"id":"s2","cost":"152.9876","imei1":"123456789012346"},
        ))
        result=sell(self.db,key="phone-sale",variant="phone",warehouse="shop",
                    quantity=1,unit_price="230",discount="10",serial_ids=("s2",))
        self.assertEqual((to_units("220"),to_units("152.9876")),result)
        returned=return_sale(self.db,key="phone-return",sale_id="phone-sale",
                             quantity=1,serial_ids=("s2",))
        self.assertEqual(result,returned)
        self.assertEqual("RETURNED_PENDING_INSPECTION",self.db.execute(
            "SELECT status FROM pilot_serial_items WHERE id='s2'").fetchone()[0])
        with self.assertRaises(ValueError):
            sell(self.db,key="resell-pending",variant="phone",warehouse="shop",
                 quantity=1,unit_price="230",serial_ids=("s2",))
        self.assertEqual((2,to_units("278.0987")),self.qty_cost("phone"))
        self.assert_ledger_ok()

    def test_serial_cannot_be_returned_to_wrong_sale(self):
        receive(self.db,key="phones",variant="phone",warehouse="shop",devices=(
            {"id":"s1","cost":"100","imei1":"123456789012345"},
            {"id":"s2","cost":"110","imei1":"123456789012346"},
        ))
        sell(self.db,key="sale-1",variant="phone",warehouse="shop",quantity=1,
             unit_price="200",serial_ids=("s1",))
        sell(self.db,key="sale-2",variant="phone",warehouse="shop",quantity=1,
             unit_price="200",serial_ids=("s2",))
        with self.assertRaises(ValueError):
            return_sale(self.db,key="wrong-return",sale_id="sale-1",quantity=1,serial_ids=("s2",))
        self.assertEqual("SOLD",self.db.execute(
            "SELECT status FROM pilot_serial_items WHERE id='s2'").fetchone()[0])
        self.assertEqual(0,self.db.execute("SELECT count(*) FROM pilot_returns").fetchone()[0])
        self.assert_ledger_ok()

    def test_rollback_if_journal_posting_fails(self):
        receive(self.db,key="opening",variant="accessory",warehouse="shop",
                quantity=1,unit_cost="10")
        # Source id collides with opening transaction; this would break the journal
        # and must leave the stock, sale and ledger unchanged.
        with self.assertRaises(sqlite3.IntegrityError):
            sell(self.db,key="opening",variant="accessory",warehouse="shop",
                 quantity=1,unit_price="20")
        self.assertEqual((1,to_units("10")),self.qty_cost("accessory"))
        self.assertEqual(0,self.db.execute("SELECT count(*) FROM pilot_sales").fetchone()[0])
        self.assert_ledger_ok()

    def test_non_negative_stock_and_immutable_movement_history(self):
        receive(self.db,key="opening",variant="accessory",warehouse="shop",
                quantity=1,unit_cost="10")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("UPDATE pilot_stock_movements SET quantity_delta=-1")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("DELETE FROM pilot_stock_movements")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("""UPDATE pilot_stock_balances SET quantity=-1
                WHERE variant_id='accessory'""")
        self.assert_ledger_ok()

    def test_backup_with_stock_and_serial_history(self):
        receive(self.db,key="phone-open",variant="phone",warehouse="shop",devices=(
            {"id":"s1","cost":"110.5555","imei1":"123456789012345"},
        ))
        sell(self.db,key="phone-sale",variant="phone",warehouse="shop",
             quantity=1,unit_price="200",serial_ids=("s1",))
        backup_path=Path(self.tmp.name)/"backup.sqlite3"
        self.assertEqual("ok",verified_backup(self.db,backup_path))
        restored=sqlite3.connect(backup_path)
        self.addCleanup(restored.close)
        for table in ["pilot_stock_balances","pilot_stock_movements",
                      "pilot_serial_identifiers","pilot_sales","journal_lines"]:
            self.assertEqual(self.db.execute(f"SELECT count(*) FROM {table}").fetchone(),
                             restored.execute(f"SELECT count(*) FROM {table}").fetchone())
        self.assert_ledger_ok()

if __name__=="__main__":
    unittest.main()
