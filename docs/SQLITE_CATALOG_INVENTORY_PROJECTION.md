# SQLite relational catalog + IMEI projection (experimental, read-only)

This is the next reversible milestone after the verified PostgreSQL inspection
mirror and its exact-money typed stage. The new \`catalog_inventory_projection.py\`
creates **10 linked STRICT SQLite tables** (brands, categories, warehouses,
products, variants, barcodes, stock balances, serialized units, identifiers,
and stock movements). It is **NOT an application-compatible SQLite schema**.

The export preserves record identities and Arabic strings, requires valid
foreign keys, unique SKU/barcode/IMEI values across both SIM slots, valid
movement types, correct stock totals and existing serial identifiers.
Sale/minimum price values are integer units of 0.0001; 8-decimal inventory
costs remain validated decimal **TEXT**, never SQLite floating point. Inventory
balances include physically returned units but a returned IMEI remains marked
\`RETURNED_PENDING_INSPECTION\` and is not approved for resale.

To run on a **disposable snapshot on an isolated migration workstation**:

\`\`\`bash
python3 experimental/sqlite/mirror_export.py --verify /secure/inspection.sqlite3
python3 experimental/sqlite/typed_stage.py \
  --mirror /secure/inspection.sqlite3 --output /secure/stage.sqlite3
python3 experimental/sqlite/catalog_inventory_projection.py \
  --mirror /secure/inspection.sqlite3 \
  --stage /secure/stage.sqlite3 \
  --output /secure/catalog-inventory.sqlite3
python3 experimental/sqlite/catalog_inventory_projection.py \
  --mirror /secure/inspection.sqlite3 \
  --stage /secure/stage.sqlite3 \
  --verify /secure/catalog-inventory.sqlite3
\`\`\`

All inputs are read only. The output is a NEW file with exclusive publication:
existing files cannot be overwritten even during concurrent creation. CI runs
the above from a disposable PostgreSQL 18 instance, along with fail-closed
unit tests. Keep all generated databases private: they may hold customer data.

**Remaining blockers:** all other tables and foreign keys, financial ledger
posting triggers, real Java Spring service compatibility, write transactions,
lock/sequence replacement, full offline backup/restore and a customer-specific
migration rehearsal. Existing production PostgreSQL remains authoritative.
Do not connect a store application to this projection or delete PostgreSQL.
