"""Fast, dependency-free validation of the PostgreSQL->SQLite inspection mirror."""
import csv
from decimal import Decimal
import json
from pathlib import Path
import sqlite3
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from mirror_export import (
    quoted, as_text, parse_row, write_mirror, verify_mirror, export_postgres,
)

CATALOG = [
    {'table': 'sales', 'columns': [
        {'name': 'id', 'type': 'uuid'},
        {'name': 'total', 'type': 'numeric(18,4)'},
        {'name': 'notes', 'type': 'text'},
        {'name': 'pending', 'type': 'boolean'},
        {'name': 'metadata', 'type': 'jsonb'},
    ]},
    {'table': 'journal_entry_lines', 'columns': [
        {'name': 'id', 'type': 'uuid'},
        {'name': 'debit', 'type': 'numeric(18,4)'},
        {'name': 'credit', 'type': 'numeric(18,4)'},
    ]},
]


class MirrorExportTests(unittest.TestCase):
    def setUp(self):
        self.dir = TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.path = Path(self.dir.name)
        self.output = self.path / 'store.sqlite3'
        self.csvdir = self.path / 'csv'
        self.csvdir.mkdir()
        self.write_csv(0, [
            '{"id":"s1","total":123.4567,"notes":"عربي, \\"quoted\\"\\nvalue","pending":true,"metadata":{"a":1}}',
            '{"id":"s2","total":0.0001,"notes":"","pending":false,"metadata":null}',
        ])
        self.write_csv(1, [
            '{"id":"l1","debit":123.4568,"credit":0.0000}',
            '{"id":"l2","debit":0.0000,"credit":123.4568}',
        ])

    def write_csv(self, idx, rows):
        with (self.csvdir / f'{idx:05d}.csv').open('w', encoding='utf-8', newline='') as f:
            writer = csv.writer(f)
            for row in rows:
                writer.writerow([row])

    def test_mirror_exact_decimal_and_unicode(self):
        write_mirror(self.csvdir, CATALOG, self.output)
        with sqlite3.connect(self.output) as db:
            self.assertTrue(verify_mirror(db))
            self.assertEqual('INSPECTION_ONLY_NOT_APPLICATION_DATABASE',
                             db.execute("SELECT value FROM mirror_info WHERE key='kind'").fetchone()[0])
            self.assertEqual([('123.4567',), ('0.0001',)],
                             db.execute('SELECT total FROM source__sales ORDER BY "__row_number"').fetchall())
            self.assertEqual('عربي, "quoted"\nvalue',
                             db.execute('SELECT notes FROM source__sales LIMIT 1').fetchone()[0])
            totals = json.loads(db.execute(
                "SELECT number_totals_json FROM mirror_tables WHERE table_name='sales'").fetchone()[0])
            self.assertEqual('123.4568', totals['total'])
            self.assertEqual(2, db.execute(
                "SELECT row_count FROM mirror_tables WHERE table_name='sales'").fetchone()[0])

    def test_verify_catches_mutated_amount(self):
        write_mirror(self.csvdir, CATALOG, self.output)
        with sqlite3.connect(self.output) as db:
            db.execute("UPDATE source__sales SET total='999.0000' WHERE id='s1'")
            with self.assertRaisesRegex(ValueError, 'MIRROR_RECONCILIATION_FAILED'):
                verify_mirror(db)

    def test_verify_fails_if_entire_table_is_removed_from_catalog(self):
        write_mirror(self.csvdir, CATALOG, self.output)
        with sqlite3.connect(self.output) as db:
            db.execute("DELETE FROM mirror_tables WHERE table_name='sales'")
            with self.assertRaisesRegex(ValueError, 'MIRROR_CATALOG_INCOMPLETE'):
                verify_mirror(db)

    def test_race_when_target_appears_before_final_publish_never_overwrites(self):
        original_link = __import__('os').link
        def target_appears(source,destination):
            Path(destination).write_text('precious data',encoding='utf-8')
            return original_link(source,destination)
        with patch('mirror_export.os.link',side_effect=target_appears):
            with self.assertRaises(FileExistsError):
                write_mirror(self.csvdir, CATALOG, self.output)
        self.assertEqual('precious data',self.output.read_text(encoding='utf-8'))

    def test_verify_catches_mutated_text_even_when_totals_identical(self):
        write_mirror(self.csvdir, CATALOG, self.output)
        with sqlite3.connect(self.output) as db:
            db.execute("UPDATE source__sales SET notes='forged' WHERE id='s1'")
            with self.assertRaisesRegex(ValueError, 'MIRROR_RECONCILIATION_FAILED'):
                verify_mirror(db)

    def test_corrupt_csv_never_creates_target(self):
        self.write_csv(1, ['{"id":"bad","debit":"not-a-number","credit":0}'])
        with self.assertRaises(ValueError):
            write_mirror(self.csvdir, CATALOG, self.output)
        self.assertFalse(self.output.exists())

    def test_existing_target_cannot_be_overwritten(self):
        self.output.write_text('precious data')
        with self.assertRaises(FileExistsError):
            write_mirror(self.csvdir, CATALOG, self.output)
        self.assertEqual('precious data', self.output.read_text())

    def test_empty_source_fails_closed(self):
        with self.assertRaises(ValueError):
            write_mirror(self.csvdir, [], self.output)
        self.assertFalse(self.output.exists())

    def test_identifiers_are_quoted(self):
        self.assertEqual('"a""b"', quoted('a"b'))
        with self.assertRaises(ValueError):
            quoted('a\x00b')

    def test_nonfinite_numeric_fails(self):
        with self.assertRaises(ValueError):
            as_text(Decimal('NaN'))

    def test_remote_tls_disabled_rejected_before_network(self):
        with patch('mirror_export.subprocess.run', side_effect=AssertionError('NETWORK_NOT_ALLOWED')):
            with self.assertRaisesRegex(ValueError, 'TLS_VERIFY_FULL_REQUIRED'):
                export_postgres('example.com', 5432, 'tester', 'shop',
                                self.output, sslmode='disable')
            with self.assertRaisesRegex(ValueError, 'INSECURE_MODE_REQUIRES_LOOPBACK'):
                export_postgres('example.com', 5432, 'tester', 'shop',
                                self.output, allow_insecure_local=True)


if __name__ == '__main__':
    unittest.main()
