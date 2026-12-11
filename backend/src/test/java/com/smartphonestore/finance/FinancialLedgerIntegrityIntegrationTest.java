package com.smartphonestore.finance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Accounting invariants that must hold for all existing posted transactions
 * in the isolated integration-test database.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class FinancialLedgerIntegrityIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
    }
    @Autowired JdbcTemplate db;

    @Test void everyJournalHasBalancedDebitAndCreditAndAtLeastTwoLines(){
        Integer violations=db.queryForObject("""
            SELECT count(*) FROM (
                SELECT j.id FROM journal_entries j
                LEFT JOIN journal_entry_lines l ON l.entry_id=j.id
                GROUP BY j.id
                HAVING count(l.id)<2
                    OR coalesce(sum(l.debit),0)<>coalesce(sum(l.credit),0)
            ) unbalanced
            """,Integer.class);
        assertEquals(0,violations,"All posted journals must balance and have at least two lines");
    }

    @Test void saleHeaderTotalsEqualTheSumOfDiscountedLineAmounts(){
        Integer violations=db.queryForObject("""
            SELECT count(*) FROM sales s
            WHERE s.subtotal<>coalesce((SELECT sum(i.gross_total) FROM sale_items i WHERE i.sale_id=s.id),0)
              OR s.discount<>coalesce((SELECT sum(i.discount_share) FROM sale_items i WHERE i.sale_id=s.id),0)
              OR s.total<>coalesce((SELECT sum(i.net_total) FROM sale_items i WHERE i.sale_id=s.id),0)
            """,Integer.class);
        assertEquals(0,violations,"Sale headers must reconcile with individual line discounts");
    }

    @Test void returnedRevenueAndRestockedCostReconcileWithReturnLines(){
        Integer violations=db.queryForObject("""
            SELECT count(*) FROM sale_returns r
            WHERE r.total<>coalesce((SELECT sum(l.amount) FROM sale_return_lines l WHERE l.return_id=r.id),0)
              OR r.cost_total<>coalesce((SELECT sum(l.cost_amount) FROM sale_return_lines l WHERE l.return_id=r.id),0)
            """,Integer.class);
        assertEquals(0,violations,"Sales returns must reconcile by amount and actual returned cost");
    }

    @Test void inventoryQuantitiesMatchEveryPostedStockMovement(){
        Integer violations=db.queryForObject("""
            SELECT count(*) FROM stock_balances b
            WHERE b.quantity<>coalesce((
                SELECT sum(m.quantity_delta) FROM stock_movements m
                WHERE m.variant_id=b.variant_id AND m.warehouse_id=b.warehouse_id
            ),0) OR b.quantity<0 OR b.total_cost<0
            """,Integer.class);
        assertEquals(0,violations,"Inventory balances must match the immutable stock movement ledger");
    }

    @Test void allExpensesHaveMatchingBalancedJournalDebits(){
        Integer violations=db.queryForObject("""
            SELECT count(*) FROM expenses e
            WHERE e.amount<>(SELECT coalesce(sum(l.debit),0)
                FROM journal_entries j JOIN journal_entry_lines l ON l.entry_id=j.id
                JOIN expense_categories c ON c.id=e.category_id
                WHERE j.source_type='EXPENSE' AND j.source_id=e.id AND l.account_code=c.account_code)
               OR 1<>(SELECT count(*) FROM journal_entries j
                WHERE j.source_type='EXPENSE' AND j.source_id=e.id)
            """,Integer.class);
        assertEquals(0,violations,"Every expense must post exactly once to its category account");
    }
}
