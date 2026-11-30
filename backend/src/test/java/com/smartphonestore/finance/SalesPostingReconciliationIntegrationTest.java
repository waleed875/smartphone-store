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
 * Independent, SQL-backed assertions over EVERY posted sale and return in the
 * isolated CI database. These intentionally do not reuse Java business logic.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SalesPostingReconciliationIntegrationTest {
 @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
  r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
  r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
  r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
 }
 @Autowired JdbcTemplate db;

 private void zero(String sql,String message){
  assertEquals(0,db.queryForObject(sql,Integer.class),message);
 }

 @Test void salePaymentsAndInvoiceBalancesReconcileExactly(){
  zero("""
   SELECT count(*) FROM sales s WHERE
      s.paid<>coalesce((SELECT sum(p.amount) FROM sale_payments p WHERE p.sale_id=s.id),0)
      OR s.balance<>s.total-s.paid
      OR s.total<>s.subtotal-s.discount
   ""","Invoice header, payment rows and balance must reconcile");
 }

 @Test void eachSalePostsExactlyOneRevenueAndCostJournal(){
  zero("""
   SELECT count(*) FROM sales s
   WHERE (SELECT count(*) FROM journal_entries j
          WHERE j.source_type='SALE' AND j.source_id=s.id)<>1
     OR s.total<>coalesce((
        SELECT sum(l.credit-l.debit) FROM journal_entries j
        JOIN journal_entry_lines l ON l.entry_id=j.id
        WHERE j.source_type='SALE' AND j.source_id=s.id
          AND l.account_code='4000'),0)
     OR coalesce((SELECT sum(i.cost_total) FROM sale_items i WHERE i.sale_id=s.id),0)
          <>coalesce((SELECT sum(l.debit-l.credit) FROM journal_entries j
            JOIN journal_entry_lines l ON l.entry_id=j.id
            WHERE j.source_type='SALE' AND j.source_id=s.id
              AND l.account_code='5000'),0)
     OR coalesce((SELECT sum(i.cost_total) FROM sale_items i WHERE i.sale_id=s.id),0)
          <>coalesce((SELECT sum(l.credit-l.debit) FROM journal_entries j
            JOIN journal_entry_lines l ON l.entry_id=j.id
            WHERE j.source_type='SALE' AND j.source_id=s.id
              AND l.account_code='1200'),0)
   ""","Each invoice must post its sale price and actual COGS once");
 }

 @Test void everyRefundReversesBothRevenueAndTheExactOriginalInventoryCost(){
  zero("""
   SELECT count(*) FROM sale_returns r
   WHERE (SELECT count(*) FROM journal_entries j
          WHERE j.source_type='SALE_RETURN' AND j.source_id=r.id)<>1
     OR r.total<>coalesce((
        SELECT sum(l.debit-l.credit) FROM journal_entries j
        JOIN journal_entry_lines l ON l.entry_id=j.id
        WHERE j.source_type='SALE_RETURN' AND j.source_id=r.id
          AND l.account_code='4000'),0)
     OR r.cost_total<>coalesce((
        SELECT sum(l.credit-l.debit) FROM journal_entries j
        JOIN journal_entry_lines l ON l.entry_id=j.id
        WHERE j.source_type='SALE_RETURN' AND j.source_id=r.id
          AND l.account_code='5000'),0)
     OR r.cost_total<>coalesce((
        SELECT sum(l.debit-l.credit) FROM journal_entries j
        JOIN journal_entry_lines l ON l.entry_id=j.id
        WHERE j.source_type='SALE_RETURN' AND j.source_id=r.id
          AND l.account_code='1200'),0)
   ""","Returns must reverse revenue and actual cost without creating profit");
 }

 @Test void partialReturnsNeverExceedQuantityDiscountedRevenueOrOriginalCost(){
  zero("""
   SELECT count(*) FROM sale_items s
   JOIN (SELECT sale_item_id,sum(quantity) quantity,sum(amount) amount,
                sum(cost_amount) cost
         FROM sale_return_lines GROUP BY sale_item_id) r ON r.sale_item_id=s.id
   WHERE r.quantity>s.quantity OR r.amount>s.net_total OR r.cost>s.cost_total
   ""","Multiple partial refunds cannot over-return inventory or money");
 }

 @Test void invoiceStatusMustAgreeWithActualQuantityReturned(){
  zero("""
   SELECT count(*) FROM sales s
   JOIN LATERAL (
     SELECT coalesce(sum(si.quantity),0) sold,
            coalesce((SELECT sum(rl.quantity) FROM sale_items item
                 JOIN sale_return_lines rl ON rl.sale_item_id=item.id
                 WHERE item.sale_id=s.id),0) returned
     FROM sale_items si WHERE si.sale_id=s.id
   ) qty ON true
   WHERE s.status<>'VOIDED' AND (
       (qty.returned=0 AND s.status<>'COMPLETED')
       OR (qty.returned>0 AND qty.returned<qty.sold AND s.status<>'PARTIALLY_RETURNED')
       OR (qty.returned=qty.sold AND s.status<>'RETURNED')
       OR qty.returned>qty.sold
   )
   ""","Completion/partial/full return status must reflect actual returned units");
 }

 @Test void noSaleReceivableExistsWithoutSameCurrencyAndMatchingInvoiceBalance(){
  zero("""
   SELECT count(*) FROM sales s WHERE s.balance>0 AND (
     SELECT count(*) FROM customer_ledger_entries l
     WHERE l.source_type='SALE' AND l.source_id=s.id
       AND l.customer_id=s.customer_id AND l.currency=s.currency
       AND l.debit=s.balance AND l.credit=0
   )<>1
   ""","Every credit sale must create one exact receivable entry");
  zero("""
   SELECT count(*) FROM customer_ledger_entries l WHERE l.source_type='SALE'
   AND NOT EXISTS(SELECT 1 FROM sales s WHERE s.id=l.source_id
      AND s.customer_id=l.customer_id AND s.currency=l.currency
      AND s.balance=l.debit AND l.credit=0)
   ""","No extra or mismatched sale receivable is allowed");
 }
}
