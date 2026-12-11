# Typed SQLite staging from a verified PostgreSQL mirror

**Experimental, not a runnable application database.** This is an intermediate
conversion step toward a real single-PC SQLite release, with zero impact on the
existing Java/PostgreSQL application and no production data writes.

The original `mirror_export.py` makes a read-only inspection mirror containing
source-exact TEXT cells. `typed_stage.py` takes that **verified** mirror and
creates **a separate SQLite file** containing a STRICT table for every mirrored
PostgreSQL table. It converts `numeric(18,4)` to exact signed INTEGER units
(1 unit = 0.0001) and PostgreSQL integer/boolean fields to SQLite INTEGER.
`numeric(24,8)` and other higher-precision fields remain lossless TEXT,
not floats. JSON, UUID, timestamps and Arabic text are retained as TEXT.

The converter rejects nonfinite, overprecision and out-of-range financial
values and invalid integers/booleans rather than silently rounding. Each
staged record and its table catalog are independently compared to the mirror;
both files can be verified again. Output is created with exclusive no-overwrite
publication, including a concurrent destination-file race.

## Isolated migration workstation / CI usage

```bash
python3 experimental/sqlite/typed_stage.py \
  --mirror /secure/store-inspection.sqlite3 \
  --output /secure/store-typed-staging.sqlite3
python3 experimental/sqlite/typed_stage.py \
  --mirror /secure/store-inspection.sqlite3 \
  --verify /secure/store-typed-staging.sqlite3
```

**Important limits**: The output tables are deliberately named `staged__*`,
with metadata marked `TYPED_STAGING_ONLY_NOT_APPLICATION_DATABASE`. This is
not the actual application's relational schema. Foreign keys, unique
constraints, business triggers, indexes, PostgreSQL-specific SQL, Spring
wiring and service operations still require a separately designed and tested
SQLite backend. Do not copy this file into the live app directory, switch
`DB_URL`, delete PostgreSQL or attempt a production migration.

Next: define a fully compatible STRICT relational application schema, replace
PostgreSQL-specific queries/locking/transactions, then move real services
incrementally and run full API/CI parity and restored-store acceptance tests.
