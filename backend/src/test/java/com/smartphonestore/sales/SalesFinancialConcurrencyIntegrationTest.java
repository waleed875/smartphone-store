package com.smartphonestore.sales;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.inventory.InventoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static com.smartphonestore.catalog.CatalogDtos.*;
import static com.smartphonestore.sales.CustomerDtos.*;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Concurrency checks: no duplicate financial posting when cashier or scanner
 * retries a request while another transaction is still committing.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SalesFinancialConcurrencyIntegrationTest {
 @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
    r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
    r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
 }
 @Autowired CatalogService catalog;
 @Autowired InventoryService inventory;
 @Autowired SaleService sales;
 @Autowired SalesAftercareService aftercare;
 @Autowired CustomerService customers;
 @Autowired JdbcTemplate db;

 private record Fixture(UUID warehouse, UUID variant, UUID payment, AuthenticatedUser actor){}

 private Fixture fixture() {
    UUID actorId=UUID.randomUUID();
    String tag=actorId.toString();
    String username="finance-race-"+tag.substring(0,12);
    db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true)",
              actorId,username,"Financial Race Test","test-only");
    var actor=new AuthenticatedUser(actorId,username,"Financial Race Test",Set.of());
    var warehouse=catalog.createName("warehouses",new NameRequest("Race "+tag),actor);
    var product=catalog.createProduct(new ProductRequest("Race product "+tag,null,null,Tracking.QUANTITY),actor);
    var variant=catalog.createVariant(product.id(),new VariantRequest(
         "Default",tag,new BigDecimal("50"),new BigDecimal("1"),0),actor);
    inventory.open(UUID.randomUUID(),new OpeningRequest(variant.id(),warehouse.id(),2,
                  new BigDecimal("10"),"Opening",List.of()),actor);
    UUID cash=db.queryForObject("SELECT id FROM payment_methods WHERE code='CASH'",UUID.class);
    return new Fixture(warehouse.id(),variant.id(),cash,actor);
 }

 private SaleRequest request(Fixture f){
    String currency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);
    return new SaleRequest(f.warehouse(),null,currency,BigDecimal.ZERO,"",
       List.of(new SaleLineInput(f.variant(),1,new BigDecimal("50"),List.of())),
       List.of(new SalePaymentInput(f.payment(),new BigDecimal("50"),"")));
 }

 @Test void simultaneousIdenticalSaleRetriesProduceOneSaleOneJournalOneStockMovement() throws Exception {
    var f=fixture();var request=request(f);UUID key=UUID.randomUUID();
    var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
    try(var pool=Executors.newFixedThreadPool(2)) {
       var action=(java.util.concurrent.Callable<UUID>)()->{
          ready.countDown();
          if(!start.await(20,TimeUnit.SECONDS))throw new IllegalStateException("TEST_TIMEOUT");
          return sales.complete(key,request,f.actor()).id();
       };
       var first=pool.submit(action);
       var second=pool.submit(action);
       assertTrue(ready.await(20,TimeUnit.SECONDS),"Concurrent workers did not start");
       start.countDown();
       UUID firstId=first.get(30,TimeUnit.SECONDS),secondId=second.get(30,TimeUnit.SECONDS);
       assertEquals(firstId,secondId);
       assertEquals(1,db.queryForObject(
          "SELECT count(*) FROM sales WHERE idempotency_key=?",Integer.class,key));
       assertEquals(1,db.queryForObject(
          "SELECT count(*) FROM journal_entries WHERE source_type='SALE' AND source_id=?",
          Integer.class,firstId));
       assertEquals(1,db.queryForObject(
          "SELECT count(*) FROM stock_movements WHERE sale_item_id IN (SELECT id FROM sale_items WHERE sale_id=?)",
          Integer.class,firstId));
       assertEquals(1,db.queryForObject(
          "SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
          Integer.class,f.variant(),f.warehouse()));
    }
 }

 @Test void twoInvoicesCannotConsumeOneRemainingCustomerReceivableSimultaneously() throws Exception {
    var fixture=fixture();
    var customer=customers.create(UUID.randomUUID(),
        new CustomerInput("Concurrency debtor "+UUID.randomUUID(),"","","",""),fixture.actor());
    String currency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);
    var credit=new SaleRequest(fixture.warehouse(),customer.id(),currency,BigDecimal.ZERO,"",
        List.of(new SaleLineInput(fixture.variant(),1,new BigDecimal("50"),List.of())),
        List.of(new SalePaymentInput(fixture.payment(),new BigDecimal("10"),"")));
    var first=sales.complete(UUID.randomUUID(),credit,fixture.actor());
    var second=sales.complete(UUID.randomUUID(),credit,fixture.actor());
    aftercare.collect(customer.id(),UUID.randomUUID(),
        new CustomerPaymentRequest(fixture.payment(),currency,new BigDecimal("30"),"",""),
        fixture.actor());
    var outstanding=aftercare.balances(customer.id()).stream()
        .filter(v->currency.equals(v.currency())).findFirst().orElseThrow();
    assertEquals(0,new BigDecimal("50").compareTo(new BigDecimal(outstanding.balance())));
    UUID firstItem=db.queryForObject(
        "SELECT id FROM sale_items WHERE sale_id=?",UUID.class,first.id());
    UUID secondItem=db.queryForObject(
        "SELECT id FROM sale_items WHERE sale_id=?",UUID.class,second.id());
    var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
    try(var pool=Executors.newFixedThreadPool(2)){
       var firstReturn=(java.util.concurrent.Callable<Object>)()->{
          ready.countDown();
          if(!start.await(20,TimeUnit.SECONDS))throw new IllegalStateException("TEST_TIMEOUT");
          try{return aftercare.returnSale(first.id(),UUID.randomUUID(),
              new SaleReturnRequest(true,null,"",
                  List.of(new SaleReturnLineInput(firstItem,1,List.of()))),fixture.actor()).id();}
          catch(ApiException error){return error.getCode();}
       };
       var secondReturn=(java.util.concurrent.Callable<Object>)()->{
          ready.countDown();
          if(!start.await(20,TimeUnit.SECONDS))throw new IllegalStateException("TEST_TIMEOUT");
          try{return aftercare.returnSale(second.id(),UUID.randomUUID(),
              new SaleReturnRequest(true,null,"",
                  List.of(new SaleReturnLineInput(secondItem,1,List.of()))),fixture.actor()).id();}
          catch(ApiException error){return error.getCode();}
       };
       var a=pool.submit(firstReturn);
       var b=pool.submit(secondReturn);
       assertTrue(ready.await(20,TimeUnit.SECONDS));
       start.countDown();
       Object x=a.get(30,TimeUnit.SECONDS),y=b.get(30,TimeUnit.SECONDS);
       assertEquals(1,(x instanceof UUID?1:0)+(y instanceof UUID?1:0));
       assertTrue("RETURN_EXCEEDS_RECEIVABLE".equals(x)||
                  "RETURN_EXCEEDS_RECEIVABLE".equals(y));
       var balance=aftercare.balances(customer.id()).stream()
           .filter(v->currency.equals(v.currency())).findFirst().orElseThrow();
       assertEquals(0,BigDecimal.ZERO.compareTo(new BigDecimal(balance.balance())));
       assertEquals(1,db.queryForObject("""
           SELECT count(*) FROM sale_returns WHERE sale_id IN (?,?)
           """,Integer.class,first.id(),second.id()));
       assertEquals(1,db.queryForObject(
           "SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
           Integer.class,fixture.variant(),fixture.warehouse()));
    }
 }

 @Test void twoSimultaneousReturnsOfSameLastUnitNeverDoubleRefund() throws Exception {
    var f=fixture();var sale=sales.complete(UUID.randomUUID(),request(f),f.actor());
    UUID item=db.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());
    var refund=new SaleReturnRequest(false,f.payment(),"",
        List.of(new SaleReturnLineInput(item,1,List.of())));
    var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
    try(var pool=Executors.newFixedThreadPool(2)){
       var action=(java.util.concurrent.Callable<Object>)()->{
          ready.countDown();
          if(!start.await(20,TimeUnit.SECONDS))throw new IllegalStateException("TEST_TIMEOUT");
          try{return aftercare.returnSale(sale.id(),UUID.randomUUID(),refund,f.actor()).id();}
          catch(ApiException error){return error.getCode();}
       };
       var a=pool.submit(action);
       var b=pool.submit(action);
       assertTrue(ready.await(20,TimeUnit.SECONDS));
       start.countDown();
       Object x=a.get(30,TimeUnit.SECONDS),y=b.get(30,TimeUnit.SECONDS);
       assertEquals(1,(x instanceof UUID?1:0)+(y instanceof UUID?1:0));
       assertTrue("SALE_NOT_RETURNABLE".equals(x)||"SALE_NOT_RETURNABLE".equals(y)||
                  "RETURN_QUANTITY_EXCEEDS_AVAILABLE".equals(x)||
                  "RETURN_QUANTITY_EXCEEDS_AVAILABLE".equals(y));
       assertEquals(1,db.queryForObject(
          "SELECT count(*) FROM sale_returns WHERE sale_id=?",Integer.class,sale.id()));
       assertEquals(2,db.queryForObject(
          "SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
          Integer.class,f.variant(),f.warehouse()));
       assertEquals("RETURNED",db.queryForObject(
          "SELECT status FROM sales WHERE id=?",String.class,sale.id()));
    }
 }
}
