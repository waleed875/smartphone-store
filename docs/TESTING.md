# Verification status - 2026-09-15

## Actually executed locally

- Java 21 compilation and execution of 26 dependency-free domain checks: PASS.
- Java parser checks for all 43 Java source/test files: 0 syntax errors.
- TypeScript 5.8.3 transpile/parser checks for 18 TS/TSX files: 0 syntax errors.
- Electron `node --check` for main/preload: PASS.
- JSON/YAML and Maven XML structural parsing: PASS.
- Comparison of original Flyway V1 with attached foundation: unchanged.

Parser checks are NOT dependency-aware builds, typechecks, integration tests or UI tests.
They do not establish runtime correctness.

## Not executed

- Full Maven build: Maven unavailable; Maven Central host resolution failed.
- Full npm install/typecheck/Vite build: npm registry host resolution failed.
- Flyway execution and PostgreSQL transaction/constraint tests: no PostgreSQL server available.
- GitHub Actions: repository was not created/pushed from this session.
- Windows PowerShell execution/installer/Electron runtime, physical cameras and printers.

## Configured integration tests (12 scenarios; NOT reported as passed)

1. Quantity opening creates quantity, movement, balanced journal and audit.
2. Retrying the same key returns the same batch, without duplicate stock.
3. Same key with different content fails.
4. A second opening for the same variant/warehouse fails.
5. An IMEI cannot appear in either slot of another device; the failed batch rolls back.
6. Same IMEI in both slots of one device fails.
7. Serialized devices require an identifier.
8. Barcode leading zeros survive storage and lookup.
9. Stale optimistic update fails.
10. Non-cost projections have no cost/valuation fields.
11. Overwriting the stock ledger fails.
12. Concurrent same-key requests create only one opening batch.

Run dependency-free checks on Windows with `./scripts/Test-Domain.ps1`, or on Unix
with `sh scripts/test-domain.sh`.

For integration tests, create a DEDICATED empty test database and set TEST_DB_URL,
TEST_DB_USERNAME and TEST_DB_PASSWORD before running `mvn verify` inside backend.
NEVER point TEST_DB_URL at production: tests create users/catalog/stock/journal records.
If TEST_DB_URL is absent, JUnit skips integration tests; the GitHub workflow sets it.
Inspect Surefire's skipped count instead of interpreting a skipped suite as a pass.

## Evidence still required before release

A successful dependency-resolved CI run, independent PostgreSQL review, negative API
permission tests, browser type/runtime tests, visual desktop/phone checks, restart/offline
checks, audit/recovery tests and Windows service/installer acceptance.
