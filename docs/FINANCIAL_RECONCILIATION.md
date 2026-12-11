# Financial reconciliation and acceptance checklist

Status: implementation and CI checks, not a certified accounting audit.

## Revenue, cost and reported profit

Reporting is **period-based**, not an all-time invoice profitability report.

- Gross sales revenue = sum of completed invoice totals in the selected period.
- Sales returns = sum of return totals **posted in the selected period**, even when the original sale was earlier.
- Net sales = gross sales revenue - sales returns.
- Sales cost = recorded `sale_items.cost_total` for invoices completed in the period.
- Returned cost = recorded `sale_returns.cost_total` for returns posted in the period.
- Net COGS = sales cost - returned cost.
- Gross profit = net sales - net COGS.
- Profit after recorded expenses = gross profit - `expenses.amount` posted in the period.

The last number is a **management operating indicator**, not certified statutory net income. It does not include unrecorded operating expenses, tax accruals, depreciation, FX gains/losses, owner draws, or cash overages/shortages booked in other accounts. Stock purchases are **not** automatically expenses at purchase date: cost is recognized when goods are sold. Receiving customer payments changes cash/receivables, **not revenue**.

## Example

| Event | Net revenue | Net cost | Gross profit |
| --- | ---: | ---: | ---: |
| Sell 2 items for 90 each, discount 20, each cost 40 | 160 | 80 | 80 |
| Return 1 item, refund 80 and restore cost 40 | -80 | -40 | -40 |
| Total for both events | 80 | 40 | 40 |

If the period also has 15 of recorded operating expenses, **profit after expenses is 25**. The new `ProfitScenarioIntegrationTest` checks the same scenario against persisted sale, return, expense, inventory, and journal data. It also checks that a return-only date range shows negative revenue and recovered COGS, without repeating the invoice.

## Accounting safeguards

- Sales currency is restricted to the configured store base currency because stock cost is not FX-converted.
- Once journal entries exist, changing the store base currency is rejected to avoid silently relabeling historical amounts.
- The POS displays that base currency read-only.
- Inventory dashboard valuation reads exact `stock_balances.total_cost` rather than re-multiplying rounded average cost.
- Profit summaries and invoice breakdown are restricted by `REPORT_PROFIT_VIEW`. Financial data is separated by currency.
- The invoiced amount and payment received are different: unpaid receivables remain part of recognized sales revenue.

## Before production acceptance

1. Back up and restore a **copy** of the actual store database in an isolated environment. Never run integration tests on production.
2. Reconcile a sample of invoice quantities, applied discounts, original cost, individual IMEIs, and partial/full returns with paper records.
3. Confirm cash receipt, credit sale, customer collection, expense payment, supplier settlement, and cash closing against journal debits/credits.
4. Verify opening stock, purchases, sales, adjustments, returned stock, and supplier returns against `stock_balances.total_cost` by warehouse and SKU.
5. Verify users without `REPORT_PROFIT_VIEW` cannot call either profit endpoint, including `/api/v1/reports/profit/sales`.
6. Run `npm run build` in `frontend` and `mvn verify` in `backend` with an isolated PostgreSQL 18 instance provided as `TEST_DB_URL`. Confirm integration suites are **not skipped**.
7. Test receipts, barcode/IMEI scanner, local network access, backup recovery and Windows installer on the actual equipment.
8. Review tax treatment, historic multi-currency transactions, non-expense journal lines, cash variances and any manually posted expenses before relying on the number as statutory net income.

Do not merge changes to production or migrate a client's live database until the above acceptance checks are signed off.
