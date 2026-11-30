package com.smartphonestore.finance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.inventory.InventoryService;
import com.smartphonestore.sales.SaleService;
import com.smartphonestore.sales.SalesAftercareService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static com.smartphonestore.catalog.CatalogDtos.*;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;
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
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SalesPostingReconciliationIntegrationTest {
 @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
  r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
  r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
  r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
 }
 @Autowired JdbcTemplate db;
 @Autowired CatalogService catalog;
 @Autowired InventoryService inventory;
 @Autowired SaleService sales;
 @Autowired SalesAftercareService aftercare;

 // Without this fixture, a ledger-wide audit can run before any other test
 // created sales and pass vacuously against an empty database.
 @BeforeAll void seedRealSaleAndPartialReturnForIndependentAudit(){
    UUID actorId=UUID.randomUUID();
    String tag=actorId.toString();
    String username="ledger-audit-"+tag.substring(0,12);
    db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true)",
        actorId,username,"Ledger Audit Actor","test-only");
    var actor=new AuthenticatedUser(actorId,username,"Ledger Audit Actor",Set.of());
    var warehouse=catalog.createName("warehouses",new NameRequest("Ledger "+tag),actor);
    var product=catalog.createProduct(new ProductRequest(
        "Ledger product "+tag,null,null,Tracking.QUANTITY),actor);
    var variant=catalog.createVariant(product.id(),
        new VariantRequest("Default",tag,new BigDecimal("30"),new BigDecimal("10"),0),actor);
    inventory.open(UUID.randomUUID(),new OpeningRequest(
        variant.id(),warehouse.id(),3,new BigDecimal("12.3456"),"Ledger opening",List.of()),actor);
    String currency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);
    UUID bank=db.queryForObject("SELECT id FROM payment_methods WHERE code='BANK_TRANSFER'",UUID.class);
    var completed=sales.complete(UUID.randomUUID(),new SaleRequest(
        warehouse.id(),null,currency,new BigDecimal("5.0000"),"",
        List.of(new SaleLineInput(variant.id(),2,new BigDecimal("30"),List.of())),
        List.of(new SalePaymentInput(bank,new BigDecimal("55.0000"),""))),actor);
    UUID item=db.queryForObject(
        "SELECT id FROM sale_items WHERE sale_id=?",UUID.class,completed.id());
    aftercare.returnSale(completed.id(),UUID.randomUUID(),
        new SaleReturnRequest(false,bank,"Ledger audit partial return",
            List.of(new SaleReturnLineInput(item,1,List.of()))),actor);
 }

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

 @Test void invoiceLineDiscountAndCostTotalsAlwaysReconcileWithHeader(){
  zero("""
   SELECT count(*) FROM sales s
   WHERE s.subtotal<>coalesce((
      SELECT sum(i.gross_total) FROM sale_items i WHERE i.sale_id=s.id),0)
      OR s.discount<>coalesce((
      SELECT sum(i.discount_share) FROM sale_items i WHERE i.sale_id=s.id),0)
      OR s.total<>coalesce((
      SELECT sum(i.net_total) FROM sale_items i WHERE i.sale_id=s.id),0)
      OR NOT EXISTS (SELECT 1 FROM sale_items i WHERE i.sale_id=s.id)
      OR EXISTS (
        SELECT 1 FROM sale_items i WHERE i.sale_id=s.id AND
        (i.gross_total<>i.unit_price*i.quantity
         OR i.net_total<>i.gross_total-i.discount_share
         OR i.discount_share<0 OR i.net_total<i.quantity*0.0001
         OR i.cost_total<0))
   ""","All invoice lines and discount shares must reconcile exactly");
 }

 @Test void returnLineRefundAndOriginalCostAlwaysReconcileWithReturnHeader(){
  zero("""
   SELECT count(*) FROM sale_returns r
   WHERE r.total<>coalesce((
      SELECT sum(rl.amount) FROM sale_return_lines rl WHERE rl.return_id=r.id),0)
      OR r.cost_total<>coalesce((
      SELECT sum(rl.cost_amount) FROM sale_return_lines rl WHERE rl.return_id=r.id),0)
      OR NOT EXISTS (SELECT 1 FROM sale_return_lines rl WHERE rl.return_id=r.id)
      OR EXISTS (
        SELECT 1 FROM sale_return_lines rl
        JOIN sale_items i ON i.id=rl.sale_item_id
        JOIN sales s ON s.id=i.sale_id
        WHERE rl.return_id=r.id AND
        (s.id<>r.sale_id OR s.currency<>r.currency
         OR rl.variant_id<>i.variant_id OR rl.amount<=0
         OR rl.cost_amount<0 OR rl.quantity<=0))
   ""","Refund must match its original invoice, currency, items, price and stock cost");
 }

 @Test void everyRefundSettlementMatchesCashOrCustomerReceivableAndJournal(){
  zero("""
   SELECT count(*) FROM sale_returns r
   WHERE (r.refund_to_receivable AND (
       r.customer_id IS NULL
       OR (SELECT count(*) FROM customer_ledger_entries l
           WHERE l.source_type='SALE_RETURN' AND l.source_id=r.id
             AND l.customer_id=r.customer_id AND l.currency=r.currency
             AND l.credit=r.total AND l.debit=0)<>1
       OR r.total<>coalesce((
           SELECT sum(l.credit-l.debit)
           FROM journal_entries j JOIN journal_entry_lines l ON l.entry_id=j.id
           WHERE j.source_type='SALE_RETURN' AND j.source_id=r.id
             AND l.account_code='1100'),0)
     ))
     OR (NOT r.refund_to_receivable AND (
       r.refund_method_id IS NULL
       OR EXISTS(SELECT 1 FROM customer_ledger_entries l
                 WHERE l.source_type='SALE_RETURN' AND l.source_id=r.id)
       OR r.total<>coalesce((
           SELECT sum(l.credit-l.debit)
           FROM journal_entries j JOIN journal_entry_lines l ON l.entry_id=j.id
           JOIN payment_methods m ON m.account_code=l.account_code
           WHERE j.source_type='SALE_RETURN' AND j.source_id=r.id
             AND m.id=r.refund_method_id),0)
     ))
   ""","Refund cash and customer-credit channels must match the ledger exactly");
 }

 @Test void salePaymentMethodsMatchJournalDebitsAndSourceAccount(){
  zero("""
   SELECT count(*) FROM sale_payments p
   JOIN payment_methods m ON m.id=p.payment_method_id
   WHERE NOT EXISTS (
     SELECT 1 FROM journal_entries j JOIN journal_entry_lines l ON l.entry_id=j.id
     WHERE j.source_type='SALE' AND j.source_id=p.sale_id
       AND l.account_code=m.account_code AND l.debit>=p.amount
   )
   ""","Every sale payment must have a matching financial account debit");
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
