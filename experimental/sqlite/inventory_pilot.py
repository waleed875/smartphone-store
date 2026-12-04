"""Single-PC SQLite stock/IMEI feasibility model, NOT the production inventory service.

All mutation + financial postings happen inside one SQLite BEGIN IMMEDIATE transaction.
Never use this module on a client's live database or as a production replacement.
"""
import sqlite3
from decimal import Decimal, ROUND_HALF_UP
from pilot import to_units, SCALE, MAX_UNITS

INVENTORY_SCHEMA = """
CREATE TABLE pilot_variants (
    id TEXT PRIMARY KEY,
    tracking TEXT NOT NULL CHECK(tracking IN ('QUANTITY','SERIALIZED'))
) STRICT;
CREATE TABLE pilot_stock_balances (
    variant_id TEXT NOT NULL REFERENCES pilot_variants(id),
    warehouse_id TEXT NOT NULL,
    quantity INTEGER NOT NULL CHECK(quantity>=0),
    cost_units INTEGER NOT NULL CHECK(cost_units>=0),
    PRIMARY KEY(variant_id,warehouse_id)
) STRICT;
CREATE TABLE pilot_serial_items (
    id TEXT PRIMARY KEY,
    variant_id TEXT NOT NULL REFERENCES pilot_variants(id),
    warehouse_id TEXT NOT NULL,
    cost_units INTEGER NOT NULL CHECK(cost_units>0),
    status TEXT NOT NULL CHECK(status IN ('AVAILABLE','SOLD','RETURNED_PENDING_INSPECTION')),
    sale_id TEXT,
    CHECK ((status='AVAILABLE' AND sale_id IS NULL) OR status<>'AVAILABLE')
) STRICT;
CREATE TABLE pilot_serial_identifiers (
    id INTEGER PRIMARY KEY,
    serial_item_id TEXT NOT NULL REFERENCES pilot_serial_items(id),
    kind TEXT NOT NULL CHECK(kind IN ('IMEI','SERIAL')),
    slot INTEGER NOT NULL,
    value TEXT NOT NULL,
    CHECK (
      (kind='IMEI' AND slot IN (1,2) AND length(value)=15 AND
       value NOT GLOB '*[^0-9]*') OR
      (kind='SERIAL' AND slot=1 AND value=upper(trim(value)) AND length(value)>0)
    ),
    UNIQUE(serial_item_id,kind,slot),
    UNIQUE(kind,value)
) STRICT;
CREATE TABLE pilot_stock_movements (
    id INTEGER PRIMARY KEY,
    source_type TEXT NOT NULL,
    source_id TEXT NOT NULL,
    variant_id TEXT NOT NULL REFERENCES pilot_variants(id),
    warehouse_id TEXT NOT NULL,
    serial_item_id TEXT REFERENCES pilot_serial_items(id),
    quantity_delta INTEGER NOT NULL CHECK(quantity_delta<>0),
    cost_delta_units INTEGER NOT NULL,
    CHECK(serial_item_id IS NULL OR abs(quantity_delta)=1)
) STRICT;
CREATE INDEX pilot_movements_stock ON pilot_stock_movements(variant_id,warehouse_id);
CREATE TABLE pilot_sales (
    id TEXT PRIMARY KEY,
    variant_id TEXT NOT NULL REFERENCES pilot_variants(id),
    warehouse_id TEXT NOT NULL,
    quantity INTEGER NOT NULL CHECK(quantity>0),
    revenue_units INTEGER NOT NULL CHECK(revenue_units>0),
    cost_units INTEGER NOT NULL CHECK(cost_units>=0),
    returned_qty INTEGER NOT NULL DEFAULT 0 CHECK(returned_qty>=0 AND returned_qty<=quantity),
    returned_revenue_units INTEGER NOT NULL DEFAULT 0 CHECK(returned_revenue_units>=0 AND returned_revenue_units<=revenue_units),
    returned_cost_units INTEGER NOT NULL DEFAULT 0 CHECK(returned_cost_units>=0 AND returned_cost_units<=cost_units)
) STRICT;
CREATE TABLE pilot_returns (
    id TEXT PRIMARY KEY,
    sale_id TEXT NOT NULL REFERENCES pilot_sales(id),
    quantity INTEGER NOT NULL CHECK(quantity>0),
    refund_units INTEGER NOT NULL CHECK(refund_units>0),
    recovered_cost_units INTEGER NOT NULL CHECK(recovered_cost_units>=0)
) STRICT;
CREATE TABLE pilot_return_serials (
    return_id TEXT NOT NULL REFERENCES pilot_returns(id),
    serial_item_id TEXT NOT NULL REFERENCES pilot_serial_items(id),
    PRIMARY KEY(return_id,serial_item_id)
) STRICT;

CREATE TRIGGER pilot_movements_no_update BEFORE UPDATE ON pilot_stock_movements
BEGIN SELECT RAISE(ABORT,'STOCK_MOVEMENT_IMMUTABLE'); END;
CREATE TRIGGER pilot_movements_no_delete BEFORE DELETE ON pilot_stock_movements
BEGIN SELECT RAISE(ABORT,'STOCK_MOVEMENT_IMMUTABLE'); END;
CREATE TRIGGER pilot_returns_no_update BEFORE UPDATE ON pilot_returns
BEGIN SELECT RAISE(ABORT,'POSTED_RETURN_IMMUTABLE'); END;
CREATE TRIGGER pilot_returns_no_delete BEFORE DELETE ON pilot_returns
BEGIN SELECT RAISE(ABORT,'POSTED_RETURN_IMMUTABLE'); END;
CREATE TRIGGER pilot_sales_immutable BEFORE UPDATE ON pilot_sales
WHEN NEW.id<>OLD.id OR NEW.variant_id<>OLD.variant_id OR NEW.warehouse_id<>OLD.warehouse_id
 OR NEW.quantity<>OLD.quantity OR NEW.revenue_units<>OLD.revenue_units OR NEW.cost_units<>OLD.cost_units
 OR NEW.returned_qty<OLD.returned_qty OR NEW.returned_revenue_units<OLD.returned_revenue_units
 OR NEW.returned_cost_units<OLD.returned_cost_units
BEGIN SELECT RAISE(ABORT,'POSTED_SALE_IMMUTABLE'); END;
CREATE TRIGGER pilot_sales_no_delete BEFORE DELETE ON pilot_sales
BEGIN SELECT RAISE(ABORT,'POSTED_SALE_IMMUTABLE'); END;
CREATE TRIGGER pilot_serial_identifiers_no_update BEFORE UPDATE ON pilot_serial_identifiers
BEGIN SELECT RAISE(ABORT,'IMEI_IMMUTABLE'); END;
CREATE TRIGGER pilot_serial_identifiers_no_delete BEFORE DELETE ON pilot_serial_identifiers
BEGIN SELECT RAISE(ABORT,'IMEI_IMMUTABLE'); END;
"""

def setup_inventory(conn):
    conn.executescript(INVENTORY_SCHEMA)

def add_variant(conn, variant_id, tracking):
    conn.execute("INSERT INTO pilot_variants(id,tracking) VALUES (?,?)", (variant_id,tracking))

def _begin(conn):
    conn.execute("BEGIN IMMEDIATE")

def _rollback(conn):
    if conn.in_transaction:
        conn.execute("ROLLBACK")

def _guard_units(units):
    if not isinstance(units,int) or not (0<=units<=MAX_UNITS):
        raise ValueError("MONEY_OVERFLOW")
    return units

def _money(units):
    return str(Decimal(units)/SCALE)

def _journal(conn, source, key, entries, date):
    """Post double entry *inside* the surrounding inventory transaction."""
    conn.execute(
        "INSERT INTO journal_entries(id,source_type,source_id,accounting_date) VALUES (?,?,?,?)",
        ("journal-"+key,source,key,date))
    for account,debit,credit in entries:
        assert debit>=0 and credit>=0
        conn.execute("INSERT INTO journal_lines(entry_id,account_code,debit_units,credit_units) VALUES (?,?,?,?)",
            ("journal-"+key,account,debit,credit))
    conn.execute("UPDATE journal_entries SET status='POSTED' WHERE id=?", ("journal-"+key,))

def _balance(conn, variant, warehouse):
    r=conn.execute("SELECT quantity,cost_units FROM pilot_stock_balances WHERE variant_id=? AND warehouse_id=?",
                   (variant,warehouse)).fetchone()
    return (0,0) if r is None else tuple(r)

def _set_balance(conn, variant, warehouse, quantity, cost):
    if quantity<0 or cost<0: raise ValueError("NEGATIVE_STOCK")
    _guard_units(cost)
    conn.execute("""INSERT INTO pilot_stock_balances(variant_id,warehouse_id,quantity,cost_units)
      VALUES (?,?,?,?) ON CONFLICT(variant_id,warehouse_id)
      DO UPDATE SET quantity=excluded.quantity,cost_units=excluded.cost_units""",
      (variant,warehouse,quantity,cost))

def _tracking(conn, variant):
    r=conn.execute("SELECT tracking FROM pilot_variants WHERE id=?", (variant,)).fetchone()
    if not r: raise ValueError("UNKNOWN_VARIANT")
    return r[0]

def _movement(conn, source, key, variant, warehouse, quantity, cost, serial_id=None):
    conn.execute("""INSERT INTO pilot_stock_movements(source_type,source_id,variant_id,
      warehouse_id,serial_item_id,quantity_delta,cost_delta_units) VALUES (?,?,?,?,?,?,?)""",
      (source,key,variant,warehouse,serial_id,quantity,cost))

def receive(conn, *, key, variant, warehouse, quantity=0, unit_cost=None,
            devices=(), date="2026-11-29"):
    """Receive stock and post opening equity in one ACID transaction.

    devices is a tuple of dicts with id/cost and optional imei1, imei2, serial.
    Each device must have at least one identifier; IMEI uniqueness spans both slots.
    """
    _begin(conn)
    try:
        tracking=_tracking(conn,variant)
        if tracking=="SERIALIZED":
            if quantity or unit_cost is not None or not devices: raise ValueError("SERIAL_COUNT_MISMATCH")
            quantity=len(devices)
            costs=[]
            for item in devices:
                cost=to_units(item["cost"])
                if not cost: raise ValueError("INVALID_COST")
                costs.append(cost)
                identifiers=[("IMEI",1,item.get("imei1")),("IMEI",2,item.get("imei2")),
                             ("SERIAL",1,item.get("serial"))]
                if not any(value for _,_,value in identifiers): raise ValueError("IDENTIFIER_REQUIRED")
                conn.execute("""INSERT INTO pilot_serial_items(id,variant_id,warehouse_id,cost_units,status)
                                VALUES (?,?,?,?,'AVAILABLE')""",
                             (item["id"],variant,warehouse,cost))
                for kind,slot,value in identifiers:
                    if value is not None:
                        conn.execute("""INSERT INTO pilot_serial_identifiers
                            (serial_item_id,kind,slot,value) VALUES (?,?,?,?)""",
                            (item["id"],kind,slot,value))
                _movement(conn,"OPENING_STOCK",key,variant,warehouse,1,cost,item["id"])
            total=_guard_units(sum(costs))
        else:
            if devices or not isinstance(quantity,int) or quantity<1: raise ValueError("INVALID_QUANTITY")
            cost=to_units(unit_cost)
            if not cost: raise ValueError("INVALID_COST")
            total=_guard_units(cost*quantity)
            _movement(conn,"OPENING_STOCK",key,variant,warehouse,quantity,total)
        old_qty,old_cost=_balance(conn,variant,warehouse)
        _set_balance(conn,variant,warehouse,old_qty+quantity,old_cost+total)
        _journal(conn,"OPENING_STOCK",key,[("1200",total,0),("3000",0,total)],date)
        conn.execute("COMMIT")
        return total
    except Exception:
        _rollback(conn)
        raise

def _allocate(units, part, whole):
    """Round the proportional amount once; the final return carries the remainder."""
    return int((Decimal(units)*part/whole).quantize(Decimal("1"),rounding=ROUND_HALF_UP))

def sell(conn, *, key, variant, warehouse, quantity, unit_price, discount="0",
         serial_ids=(), date="2026-11-29"):
    """Cash sale in one transaction, with inventory write and journal together."""
    _begin(conn)
    try:
        tracking=_tracking(conn,variant)
        old_qty,old_cost=_balance(conn,variant,warehouse)
        if not isinstance(quantity,int) or quantity<=0 or quantity>old_qty: raise ValueError("INSUFFICIENT_STOCK")
        gross=_guard_units(to_units(unit_price)*quantity)
        reduction=to_units(discount)
        if reduction>=gross: raise ValueError("INVALID_DISCOUNT")
        revenue=gross-reduction
        if tracking=="SERIALIZED":
            if len(serial_ids)!=quantity or len(set(serial_ids))!=quantity: raise ValueError("SERIAL_COUNT_MISMATCH")
            cogs=0
            for serial_id in serial_ids:
                row=conn.execute("""SELECT cost_units FROM pilot_serial_items
                    WHERE id=? AND variant_id=? AND warehouse_id=? AND status='AVAILABLE'""",
                    (serial_id,variant,warehouse)).fetchone()
                if row is None: raise ValueError("SERIAL_NOT_AVAILABLE")
                cogs+=row[0]
                conn.execute("UPDATE pilot_serial_items SET status='SOLD',sale_id=? WHERE id=?",
                             (key,serial_id))
                _movement(conn,"SALE",key,variant,warehouse,-1,-row[0],serial_id)
            _guard_units(cogs)
        else:
            if serial_ids: raise ValueError("UNEXPECTED_SERIAL")
            cogs=old_cost if quantity==old_qty else _allocate(old_cost,quantity,old_qty)
            _movement(conn,"SALE",key,variant,warehouse,-quantity,-cogs)
        _set_balance(conn,variant,warehouse,old_qty-quantity,old_cost-cogs)
        conn.execute("""INSERT INTO pilot_sales(id,variant_id,warehouse_id,quantity,revenue_units,cost_units)
            VALUES (?,?,?,?,?,?)""",(key,variant,warehouse,quantity,revenue,cogs))
        lines=[("1000",revenue,0),("4000",0,revenue)]
        if cogs: lines.extend([("5000",cogs,0),("1200",0,cogs)])
        _journal(conn,"SALE",key,lines,date)
        conn.execute("COMMIT")
        return revenue,cogs
    except Exception:
        _rollback(conn)
        raise

def return_sale(conn, *, key, sale_id, quantity, serial_ids=(), date="2026-11-29"):
    """Refund sale with original allocated cost and original discounted revenue.

    Serialized returned units are quarantined for inspection and cannot be sold
    again automatically. The balance includes these physically returned units.
    """
    _begin(conn)
    try:
        row=conn.execute("""SELECT variant_id,warehouse_id,quantity,revenue_units,cost_units,
                    returned_qty,returned_revenue_units,returned_cost_units
                    FROM pilot_sales WHERE id=?""",(sale_id,)).fetchone()
        if row is None: raise ValueError("UNKNOWN_SALE")
        variant,warehouse,sold,revenue,cogs,prior_qty,prior_revenue,prior_cost=row
        remaining=sold-prior_qty
        if not isinstance(quantity,int) or quantity<1 or quantity>remaining:
            raise ValueError("RETURN_EXCEEDS_SALE")
        refund=(revenue-prior_revenue) if quantity==remaining else _allocate(revenue,prior_qty+quantity,sold)-prior_revenue
        tracking=_tracking(conn,variant)
        if tracking=="SERIALIZED":
            if len(serial_ids)!=quantity or len(set(serial_ids))!=quantity: raise ValueError("SERIAL_COUNT_MISMATCH")
            cost=0
            for serial_id in serial_ids:
                one=conn.execute("""SELECT cost_units FROM pilot_serial_items
                    WHERE id=? AND variant_id=? AND warehouse_id=?
                    AND status='SOLD' AND sale_id=?""",(serial_id,variant,warehouse,sale_id)).fetchone()
                if one is None: raise ValueError("SERIAL_NOT_SOLD_ON_SALE")
                cost+=one[0]
                conn.execute("""UPDATE pilot_serial_items
                    SET status='RETURNED_PENDING_INSPECTION' WHERE id=?""",(serial_id,))
                _movement(conn,"SALE_RETURN",key,variant,warehouse,1,one[0],serial_id)
            _guard_units(cost)
        else:
            if serial_ids: raise ValueError("UNEXPECTED_SERIAL")
            cost=(cogs-prior_cost) if quantity==remaining else _allocate(cogs,prior_qty+quantity,sold)-prior_cost
            _movement(conn,"SALE_RETURN",key,variant,warehouse,quantity,cost)
        qty,stock_cost=_balance(conn,variant,warehouse)
        _set_balance(conn,variant,warehouse,qty+quantity,stock_cost+cost)
        conn.execute("""INSERT INTO pilot_returns(id,sale_id,quantity,refund_units,recovered_cost_units)
            VALUES (?,?,?,?,?)""",(key,sale_id,quantity,refund,cost))
        for serial_id in serial_ids:
            conn.execute("INSERT INTO pilot_return_serials(return_id,serial_item_id) VALUES (?,?)",
                         (key,serial_id))
        conn.execute("""UPDATE pilot_sales SET returned_qty=returned_qty+?,
            returned_revenue_units=returned_revenue_units+?,
            returned_cost_units=returned_cost_units+? WHERE id=?""",
            (quantity,refund,cost,sale_id))
        lines=[("4000",refund,0),("1000",0,refund)]
        if cost: lines.extend([("1200",cost,0),("5000",0,cost)])
        _journal(conn,"SALE_RETURN",key,lines,date)
        conn.execute("COMMIT")
        return refund,cost
    except Exception:
        _rollback(conn)
        raise

def reconcile_stock(conn):
    """Return cross-check mismatches; each aggregate must match immutable movement totals."""
    return conn.execute("""SELECT b.variant_id,b.warehouse_id
        FROM pilot_stock_balances b
        LEFT JOIN (SELECT variant_id,warehouse_id,sum(quantity_delta) qty,
            sum(cost_delta_units) cost FROM pilot_stock_movements
            GROUP BY variant_id,warehouse_id) m
        ON m.variant_id=b.variant_id AND m.warehouse_id=b.warehouse_id
        WHERE b.quantity<>coalesce(m.qty,0) OR b.cost_units<>coalesce(m.cost,0)
        """).fetchall()
