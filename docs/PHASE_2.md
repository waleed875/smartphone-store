# Phase 2 implementation notes

## Implemented source

- Catalog masters: brands, flat categories, warehouses. Create/list; no destructive deletes.
- Products and variants, fixed tracking mode, SKU, sale price, minimum price, low-stock threshold.
- Multiple barcodes per variant. Exact lookup via SKU, product barcode, IMEI or serial.
- Variant update uses optimistic version comparison and returns HTTP 409 on a stale edit.
- Accessory quantities versus individually tracked devices.
- One normalized `serial_identifiers` table for both IMEI slots, with UNIQUE(kind,value).
- IMEI: 15 digits plus Luhn check, Arabic/Persian numeral normalization, leading zero retention.
- Serial numbers: case-insensitive normalization; alphanumeric serials remain strings.
- Opening inventory: one batch per variant/warehouse; not general purchasing or adjustment.
- Opening batches are transactional, idempotent and serialized against concurrent stock changes.
- Opening posting writes quantities, individual devices, identifiers, append-only movements,
  two journal lines (debit inventory / credit opening equity), and audit in one transaction.
- PostgreSQL deferred balance constraints reject unbalanced opening journals.
- Opening costs must be strictly positive, at most four decimal places; a future free-stock
  policy needs an explicit design instead of silently assigning zero cost.
- Cost-aware projections are selected on the server. The cashier gets no cost fields.
- Arabic RTL working screens: catalog, editing, masters, balances, serials, movements,
  opening form, real inventory summary. No fabricated sales/revenue figures.
- ZXing camera component in barcode and serial forms; manual and USB HID input fallbacks.
  Camera starts only after a click, decodes locally, and closes its stream on exit.
- Enter from HID scanners is blocked in serial-entry fields to prevent accidental submission.
- Built frontend can be served by Spring Boot from the same origin used by Electron.

## Baseline corrections

- Added Spring Boot's Flyway starter, rather than relying only on `flyway-core`.
- Audit logging now joins the enclosing transaction instead of committing separately.
- Refresh-token rotation now locks the session row.
- Added `vite/client` typings and corrected the TypeScript node project `noEmit` setting.
- Vite development only: remove the production CSP meta to allow the HMR preamble.
  Production build keeps the original strict script policy; do not expose the Vite dev server.
- Added Arabic API error handling for input, permission and data-integrity failures.
- Public static resources are allowed; all catalog and inventory APIs still require auth.
- Existing Flyway V1 migration remains byte-for-byte unchanged.

## Role boundaries

OWNER: all seeded permissions, including INVENTORY_OPENING and PRODUCT_VIEW_COST.
MANAGER: opening inventory plus costs.
INVENTORY: catalog/movement access, no cost projection or opening posting by default.
CASHIER: catalog/movement read access, no mutation permissions or costs.
ACCOUNTANT: retains the foundation permissions; further report screens are not implemented.

The opening-stock endpoint requires BOTH INVENTORY_OPENING and PRODUCT_VIEW_COST.
UI hiding supplements server authorization; it is not the authorization boundary.
The foundation role seeder still resets standard role permissions on restart; custom-role
administration must be redesigned before supporting custom editable roles in production.

## Data entry limits and assumptions

A single store, one accounting currency, integer piece counts. No tax engine, exchange
rates, purchase invoices, sales, returns, supplier/customer balances, transfers, stocktake
adjustments or full financial reporting in v0.2. No currency is inferred from the user's location.
The UI currently displays monetary values without choosing a currency symbol.
Opening inventory postings are an accounting nucleus, not a complete accounting module.

The product model dropdown is capped at 500 models. Variant lists are paginated at up to
100 records; the opening-stock selector has a search and a 100-result window.
An opening serial batch supports up to 500 devices. Each entry may contain IMEI1, IMEI2,
serial, or a valid combination; at least one identifier is required.
A product and its first variant are two explicit saves: if the second save fails, the model
remains selectable and is not duplicated on retry within the form.

## Remaining verification and release blockers

Full Maven/npm build and PostgreSQL integration tests have NOT run in this environment.
Device camera decoding, browser/device compatibility, keyboard-only interaction, actual RTL
layout, screen-reader behavior, real Windows launch/printing and remote HTTPS are unverified.
Audit immutability against a database administrator is not provided. Login rate limiting,
stronger bootstrap validation, MFA, remote-access provisioning, backups/recovery and
release signing remain production blockers. This is development source, not a deployable
accounting replacement for the shop's current records.

## Next development phase

Purchasing: suppliers, purchase invoice/receipt separation, batch IMEI receiving, payment
allocation, supplier payable accounts, automatic balanced entries, returns to supplier,
and tests for concurrent receipt, duplicate receipt and partial failure. This must reuse
the existing stock posting boundaries; do not allow ad hoc quantity updates from the UI.
