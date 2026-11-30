# Financial acceptance gate — Smartphone Store (single Windows PC)

**Status: PRE-RELEASE / NOT APPROVED FOR CLIENT INSTALLATION.** Automated checks are
necessary but not sufficient. The current supported operational database is **local PostgreSQL**.
SQLite is still an isolated test/migration path and must not replace the live database.

## Mandatory automated gates (block the installer)

A tagged or manually triggered Windows release now runs the
`financial-gate` workflow job **before** the installer job. A failed test aborts
installer creation. No credentials or client database are used: the job starts a
fresh PostgreSQL 18 CI instance and runs:

1. All backend JUnit + PostgreSQL integration tests via `mvn verify`;
2. Exact frontend monetary formatting/aggregation tests;
3. All experimental SQLite accounting and migration tests;
4. The separate CI workflow additionally verifies snapshot-mirror integrity and
   profit-report parity between PostgreSQL and SQLite.

The financial assertions explicitly cover invoice totals vs item totals; discounts;
total payments vs paid and credit balance; one posting per sale; original COGS;
refund quantities and monetary caps; revenue and COGS reversals; receivables;
general-ledger debit/credit equality; expense postings; stock quantities; and
the relationship between partial/full returns and invoice status.

### Recent additional regression coverage

- Discounted per-unit price is compared **exactly** against the minimum price,
  never after per-unit rounding.
- Every returned piece has a positive refund amount, including amounts of
  **0.0001** in the shop currency; all partial returns must sum to the original
  discounted line total, regardless of batch size or order.
- Property tests explore thousands of refund partitions with different
  quantities and fractional values.
- A three-partial-return integration test verifies refunds, exact COGS reversal,
  return status, restored inventory, balanced journal and idempotent retries.

## Before installing on a real customer's device

The following tests need to pass **on a disposable clone of the actual
customer's PostgreSQL data**, with a second recoverable backup held aside:

| Area | Acceptance test | Pass criterion |
| --- | --- | --- |
| Opening balances | Import actual stock, including IMEI1/IMEI2 | Each identifier unique; total stock cost matches source |
| Cash sale | Scan and sell one serialized phone | One invoice and journal, correct actual IMEI cost and margin |
| Multiple products | Three items with 4-decimal discount | Header, line totals and discount allocations reconcile exactly |
| Mixed payments | Card + cash | Payment rows equal invoice paid value, no duplicate receipts |
| Credit sale | Partially paid customer invoice | Customer balance and journal receivable match |
| Customer collection | Collect portion, then remaining | No negative customer balance or double collection |
| Cash refund | Partial return of fully paid sale | Actual stock cost and cash reversal are exact |
| Credit refund | Return against outstanding receivable | No unintended cash payout, no negative balance |
| Tiny amounts | Repeated partial returns / 0.0001 precision | Every returned unit has positive refund; all sums exact |
| Sales from prior period | Return in a later period | Original sale stays in earlier period; return reduces current period revenue |
| Split return | Repeated returns in different quantities | Refunded total and cost never exceed original line |
| IMEI | Return and attempt resale | Inspect and verify accepted device condition before resale |
| Expenses | Register by each payment method | Exact expense amount in journal and profit |
| Cash close | Reconcile register after sales/refunds | Cash expected, counted and variance are explainable |
| Date and currency | Run same reports across date boundaries | Separate currencies, accurate local-day groupings |
| Idempotency | Re-submit same sale/return/payment key | One financial transaction only |
| Interruptions | Kill application during database write on test clone | No half-posted sale, return, stock or journal |
| Backup | Back up, restore, and compare balances | All counts, ledger totals and IMEIs match |
| Printing | 58 mm / 80 mm receipt on real printer | Correct item discounts, paid, remaining due and refund labels |
| Hardware | USB barcode scanner and restart | No duplicate scan-sale, stable restart and re-login |
| Security | Employee without profit permission | Unit costs and profit remain hidden, even via API |

These are required **acceptance cases**, not a claim that they have all been
executed on store hardware. Record date, version/commit, operator, sample
inputs, observed values and a screenshot/receipt for each case.

## Known release blockers and limitations

- PostgreSQL-to-SQLite application service replacement is **not complete**.
- A customer ledger currently records collections by **customer/currency**, not
  allocated to a **specific invoice**. Returns of credit sales involving
  multiple unpaid invoices need dedicated acceptance tests and a deliberately
  designed invoice-allocation model before claiming per-invoice settlement.
- Returned IMEI/serial devices now enter `RETURNED_PENDING_INSPECTION` and
  cannot be sold before authorized `INVENTORY_ADJUST` staff record a positive
  physical inspection with a written note. The audit trail records the release.
  Migration V17 quarantines older AVAILABLE devices whose latest sale/return
  movement is a return. Verify this against a disposable copy of each historical
  database, especially if staff used manual workarounds for past inspections.
  Physical inspection quality and real-device workflow still require acceptance.
- Reports labeled “profit after expenses” subtract **recorded expenses**; they
  are **not** statutory net profit or tax-adjusted profit and omit unrecorded
  charges and unrelated manual accounting adjustments.
- Currency conversion/FX is not implemented; do not net different currencies.
- Automated CI cannot establish the condition of the client's printer, scanner,
  Windows permissions, power-failure recovery, or historical data quality.

**Release approval requires** all workflow checks green, zero unresolved
critical financial defects, successful controlled restore, completion of the
customer-specific acceptance matrix, and explicit human review. Do not merge
the draft PR or replace production data merely because CI is green.
