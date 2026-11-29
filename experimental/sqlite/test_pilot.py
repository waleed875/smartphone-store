"""Isolated migration acceptance checks; run: python -m unittest discover -s experimental/sqlite -v"""
from decimal import Decimal
from pathlib import Path
from tempfile import TemporaryDirectory
import sqlite3
import unittest

from pilot import (to_units, open_database, initialize, post_journal,
                   profit_units, verified_backup)


class SQLiteAccountingPilotTests(unittest.TestCase):
    def setUp(self):
        self.tmp = TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.filename = Path(self.tmp.name) / "shop.sqlite3"
        self.db = open_database(self.filename)
        self.addCleanup(self.db.close)
        initialize(self.db)

    def post(self, key, source, lines, date="2026-11-29"):
        post_journal(self.db, entry_id=key, source_type=source,
                     source_id=key, accounting_date=date, lines=lines)

    def test_money_exact_to_4_decimal_places(self):
        self.assertEqual(1, to_units("0.0001"))
        self.assertEqual(123456789, to_units(Decimal("12345.6789")))
        self.assertEqual(999999999999999999, to_units("99999999999999.9999"))
        self.assertEqual(0, to_units("0"))
        for bad in ["0.00001", "NaN", "Infinity", "-1", "999999999999999.9999", 0.1, None, True]:
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                to_units(bad)

    def test_discount_return_and_expense_post_correct_profit(self):
        # Sale: 2 * 90 less 20 discount; COGS 2 * 40.
        self.post("sale-1", "SALE", [
            ("1000", "160", "0"), ("4000", "0", "160"),
            ("5000", "80", "0"), ("1200", "0", "80")
        ])
        # Return 1 item: sale reversal 80, restores 40 inventory cost.
        self.post("return-1", "SALE_RETURN", [
            ("4000", "80", "0"), ("1000", "0", "80"),
            ("1200", "40", "0"), ("5000", "0", "40")
        ])
        self.post("expense-1", "EXPENSE", [
            ("5100", "15", "0"), ("1000", "0", "15")
        ])
        p = profit_units(self.db, "2026-11-29", "2026-11-30")
        self.assertEqual(to_units("80"), p["net_revenue"])
        self.assertEqual(to_units("40"), p["net_cogs"])
        self.assertEqual(to_units("40"), p["gross_profit"])
        self.assertEqual(to_units("15"), p["expenses"])
        self.assertEqual(to_units("25"), p["profit_after_expenses"])

    def test_return_in_different_period_reverses_only_return_date(self):
        self.post("sale-1", "SALE", [
            ("1000", "160", "0"), ("4000", "0", "160"),
            ("5000", "80", "0"), ("1200", "0", "80")
        ], "2026-10-20")
        self.post("return-1", "SALE_RETURN", [
            ("4000", "80", "0"), ("1000", "0", "80"),
            ("1200", "40", "0"), ("5000", "0", "40")
        ], "2026-11-29")
        november = profit_units(self.db, "2026-11-01", "2026-12-01")
        self.assertEqual(-to_units("80"), november["net_revenue"])
        self.assertEqual(-to_units("40"), november["net_cogs"])
        self.assertEqual(-to_units("40"), november["gross_profit"])

    def test_unbalanced_journal_rolled_back_entirely(self):
        with self.assertRaisesRegex(sqlite3.IntegrityError, "UNBALANCED_JOURNAL"):
            self.post("unbalanced", "SALE", [
                ("1000", "10", "0"), ("4000", "0", "9")])
        self.assertEqual(0, self.db.execute(
            "SELECT count(*) FROM journal_entries WHERE id='unbalanced'").fetchone()[0])

    def test_incomplete_journal_rejected(self):
        with self.assertRaisesRegex(sqlite3.IntegrityError, "UNBALANCED_JOURNAL"):
            self.post("only-one", "SALE", [("1000", "10", "0")])

    def test_double_post_is_rejected(self):
        self.post("sale-1", "SALE", [("1000", "10", "0"), ("4000", "0", "10")])
        with self.assertRaises(sqlite3.IntegrityError):
            post_journal(self.db, entry_id="other-id", source_type="SALE",
                         source_id="sale-1", accounting_date="2026-11-29",
                         lines=[("1000", "10", "0"), ("4000", "0", "10")])
        self.assertEqual(1, self.db.execute("SELECT count(*) FROM journal_entries").fetchone()[0])

    def test_immutability_of_posted_headers_and_lines(self):
        self.post("sale-1", "SALE", [("1000", "10", "0"), ("4000", "0", "10")])
        statements = [
            "UPDATE journal_entries SET accounting_date='2026-12-31' WHERE id='sale-1'",
            "DELETE FROM journal_entries WHERE id='sale-1'",
            "UPDATE journal_lines SET debit_units=1000 WHERE entry_id='sale-1'",
            "DELETE FROM journal_lines WHERE entry_id='sale-1'",
            "INSERT INTO journal_lines(entry_id,account_code,debit_units) VALUES ('sale-1','1000',1000)"
        ]
        for sql in statements:
            with self.subTest(sql=sql), self.assertRaises(sqlite3.IntegrityError):
                self.db.execute(sql)

    def test_foreign_keys_are_always_enabled(self):
        self.assertEqual(1, self.db.execute("PRAGMA foreign_keys").fetchone()[0])
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO journal_lines(entry_id,account_code,debit_units) VALUES ('unknown','1000',10)")

    def test_backup_restores_exact_balances_and_integrity(self):
        self.post("sale-1", "SALE", [("1000", "10.1234", "0"), ("4000", "0", "10.1234")])
        backup_path = Path(self.tmp.name) / "backup.sqlite3"
        self.assertEqual("ok", verified_backup(self.db, backup_path))
        restored = sqlite3.connect(backup_path)
        self.addCleanup(restored.close)
        self.assertEqual("ok", restored.execute("PRAGMA integrity_check").fetchone()[0])
        self.assertEqual(self.db.execute("SELECT sum(debit_units),sum(credit_units) FROM journal_lines").fetchone(),
                         restored.execute("SELECT sum(debit_units),sum(credit_units) FROM journal_lines").fetchone())

    def test_no_partial_import_on_invalid_precision(self):
        with self.assertRaises(ValueError):
            self.post("bad-amount", "SALE", [("1000", "0.00001", "0"), ("4000", "0", "0.00001")])
        self.assertEqual(0, self.db.execute("SELECT count(*) FROM journal_entries").fetchone()[0])


if __name__ == "__main__":
    unittest.main()
