"""Isolated SQLite accounting feasibility pilot, NOT used by the production backend.

Only Python standard library is needed for the developer/CI tests. In a real
desktop build SQLite would be embedded, with no Python runtime dependency.
"""
from decimal import Decimal, InvalidOperation
from pathlib import Path
import sqlite3

SCALE = 10_000
MAX_UNITS = 999_999_999_999_999_999

SCHEMA = """
CREATE TABLE accounts (
    code TEXT PRIMARY KEY,
    kind TEXT NOT NULL CHECK(kind IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE'))
) STRICT;

CREATE TABLE journal_entries (
    id TEXT PRIMARY KEY,
    source_type TEXT NOT NULL,
    source_id TEXT NOT NULL,
    accounting_date TEXT NOT NULL CHECK(length(accounting_date)=10),
    status TEXT NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','POSTED')),
    UNIQUE(source_type,source_id)
) STRICT;

CREATE TABLE journal_lines (
    id INTEGER PRIMARY KEY,
    entry_id TEXT NOT NULL REFERENCES journal_entries(id),
    account_code TEXT NOT NULL REFERENCES accounts(code),
    debit_units INTEGER NOT NULL DEFAULT 0,
    credit_units INTEGER NOT NULL DEFAULT 0,
    CHECK ((debit_units>0 AND credit_units=0) OR (credit_units>0 AND debit_units=0))
) STRICT;

CREATE INDEX journal_by_date ON journal_entries(accounting_date,id);
CREATE INDEX lines_by_entry ON journal_lines(entry_id);

CREATE TRIGGER journal_balance_before_post
BEFORE UPDATE OF status ON journal_entries WHEN NEW.status='POSTED'
BEGIN
    SELECT RAISE(ABORT,'UNBALANCED_JOURNAL')
    WHERE (SELECT count(*) FROM journal_lines WHERE entry_id=NEW.id)<2
       OR (SELECT coalesce(sum(debit_units-credit_units),0)
           FROM journal_lines WHERE entry_id=NEW.id)<>0;
END;

CREATE TRIGGER immutable_posted_header
BEFORE UPDATE ON journal_entries WHEN OLD.status='POSTED'
BEGIN SELECT RAISE(ABORT,'POSTED_JOURNAL_IMMUTABLE'); END;

CREATE TRIGGER immutable_posted_header_delete
BEFORE DELETE ON journal_entries WHEN OLD.status='POSTED'
BEGIN SELECT RAISE(ABORT,'POSTED_JOURNAL_IMMUTABLE'); END;

CREATE TRIGGER prohibit_lines_after_post
BEFORE INSERT ON journal_lines
WHEN (SELECT status FROM journal_entries WHERE id=NEW.entry_id)='POSTED'
BEGIN SELECT RAISE(ABORT,'POSTED_LINES_IMMUTABLE'); END;

CREATE TRIGGER immutable_journal_lines_update
BEFORE UPDATE ON journal_lines
BEGIN SELECT RAISE(ABORT,'POSTED_LINES_IMMUTABLE'); END;

CREATE TRIGGER immutable_journal_lines_delete
BEFORE DELETE ON journal_lines
BEGIN SELECT RAISE(ABORT,'POSTED_LINES_IMMUTABLE'); END;
"""

def to_units(value):
    """Convert a decimal amount to exact four-place signed 64-bit units.

    Floating-point inputs are forbidden. This mirrors the current backend's
    DECIMAL(18,4) conventions without SQLite REAL arithmetic.
    """
    if isinstance(value, (float, bool)) or value is None:
        raise ValueError("INVALID_MONEY_TYPE")
    try:
        amount = Decimal(str(value))
        if (not amount.is_finite() or amount < 0 or
                amount > Decimal("99999999999999.9999") or
                amount != amount.quantize(Decimal("0.0001"))):
            raise ValueError("INVALID_MONEY_AMOUNT")
        units = int(amount * SCALE)
        if units > MAX_UNITS:
            raise ValueError("INVALID_MONEY_AMOUNT")
        return units
    except (InvalidOperation, TypeError, ValueError) as exc:
        raise ValueError("INVALID_MONEY_AMOUNT") from exc

def open_database(filename):
    """Use a database on a LOCAL disk only; never on a network share."""
    location = Path(filename)
    location.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(location, timeout=5, isolation_level=None)
    conn.execute("PRAGMA foreign_keys=ON")
    conn.execute("PRAGMA busy_timeout=5000")
    conn.execute("PRAGMA journal_mode=WAL")
    conn.execute("PRAGMA synchronous=FULL")
    if conn.execute("PRAGMA foreign_keys").fetchone()[0] != 1:
        conn.close()
        raise RuntimeError("SQLITE_FOREIGN_KEYS_DISABLED")
    return conn

def initialize(conn):
    conn.executescript(SCHEMA)
    conn.executemany("INSERT INTO accounts(code,kind) VALUES (?,?)", [
        ("1000", "ASSET"), ("1200", "ASSET"), ("3000", "EQUITY"), ("4000", "REVENUE"),
        ("5000", "EXPENSE"), ("5100", "EXPENSE")
    ])

def post_journal(conn, *, entry_id, source_type, source_id, accounting_date, lines):
    """Post a balanced journal atomically; never expose a partially posted entry.

    Each line is (account_code, debit as decimal string, credit as decimal string).
    A unique (source_type, source_id) prevents replay of the same transaction.
    """
    conn.execute("BEGIN IMMEDIATE")
    try:
        conn.execute(
            "INSERT INTO journal_entries(id,source_type,source_id,accounting_date) VALUES (?,?,?,?)",
            (entry_id, source_type, source_id, accounting_date))
        for account, debit, credit in lines:
            conn.execute(
                "INSERT INTO journal_lines(entry_id,account_code,debit_units,credit_units)"
                " VALUES (?,?,?,?)",
                (entry_id, account, to_units(debit), to_units(credit)))
        conn.execute("UPDATE journal_entries SET status='POSTED' WHERE id=?", (entry_id,))
        conn.execute("COMMIT")
    except Exception:
        conn.execute("ROLLBACK")
        raise

def profit_units(conn, start, end):
    """Period-based financial indicator calculated from POSTED ledger balances."""
    row = conn.execute("""
        SELECT
          coalesce(sum(CASE WHEN l.account_code='4000'
              THEN l.credit_units-l.debit_units ELSE 0 END),0),
          coalesce(sum(CASE WHEN l.account_code='5000'
              THEN l.debit_units-l.credit_units ELSE 0 END),0),
          coalesce(sum(CASE WHEN l.account_code='5100'
              THEN l.debit_units-l.credit_units ELSE 0 END),0)
        FROM journal_entries e JOIN journal_lines l ON l.entry_id=e.id
        WHERE e.status='POSTED' AND e.accounting_date>=? AND e.accounting_date<?
    """, (start, end)).fetchone()
    revenue, cogs, expenses = row
    return {"net_revenue": revenue, "net_cogs": cogs,
            "gross_profit": revenue-cogs, "expenses": expenses,
            "profit_after_expenses": revenue-cogs-expenses}

def verified_backup(conn, filename):
    """Use SQLite's backup API, not a raw .db copy during WAL transactions."""
    dest = sqlite3.connect(filename)
    try:
        conn.backup(dest)
        result = dest.execute("PRAGMA integrity_check").fetchone()[0]
        if result != "ok":
            raise RuntimeError("SQLITE_BACKUP_INTEGRITY_FAILURE")
        return result
    finally:
        dest.close()
