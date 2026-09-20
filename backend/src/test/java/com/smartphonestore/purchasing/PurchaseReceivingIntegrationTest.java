package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.*;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.user.UserRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static com.smartphonestore.purchasing.PurchaseReceiptDtos.*;
import static com.smartphonestore.purchasing.PurchasingDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class PurchaseReceivingIntegrationTest {
 @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));r.add("app.bootstrap.admin-username",()->"integration-owner");r.add("app.bootstrap.admin-password",()->"test-only-"+UUID.randomUUID());}
 @Autowired SupplierService suppliers;@Autowired PurchaseDraftService drafts;@Autowired PurchaseReceiptService receipts;@Autowired CatalogService catalog;@Autowired JdbcTemplate db;@Autowired UserRepository users;AuthenticatedUser actor;
 @BeforeEach void actor(){var u=users.findByUsername("integration-owner").orElseThrow();actor=new AuthenticatedUser(u.getId(),u.getUsername(),u.getDisplayName(),Set.of("PURCHASE_CREATE","PURCHASE_APPROVE","PRODUCT_VIEW_COST"));}
 record F(Supplier supplier,Variant variant,UUID warehouse){}
 F fixture(Tracking tracking){String tag=UUID.randomUUID().toString();var s=suppliers.create(UUID.randomUUID(),new SupplierInput("Supplier "+tag,"","+41791234567","","",""),actor);var w=catalog.createName("warehouses",new NameRequest("Warehouse "+tag),actor);var p=catalog.createProduct(new ProductRequest("Product "+tag,null,null,tracking),actor);var v=catalog.createVariant(p.id(),new VariantRequest("Default",tag,new BigDecimal("100"),BigDecimal.ZERO,1),actor);return new F(s,v,w.id());}
 Draft draft(F f,int qty,BigDecimal discount){return drafts.create(UUID.randomUUID(),new DraftInput(f.supplier.id(),"",f.warehouse,LocalDate.of(2026,9,15),"USD",discount,"Receipt test",List.of(new DraftLineInput(f.variant.id(),qty,new BigDecimal("12.50")))),actor);}
 static String imei(){String base="35"+String.format("%012d",Math.abs(new Random().nextLong())%1_000_000_000_000L);int sum=0;for(int i=0;i<14;i++){int n=base.charAt(i)-'0';if(i%2==1){n*=2;if(n>9)n-=9;}sum+=n;}return base+(10-sum%10)%10;}
 @Test void quantityReceiptPostsStockPayableAndBalancedJournal(){var f=fixture(Tracking.QUANTITY);var d=draft(f,10,new BigDecimal("1.00"));var r=receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of()),actor);assertEquals("RECEIVED",r.status());assertEquals("124.0000",r.total());assertEquals(10,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,f.variant.id(),f.warehouse));assertEquals(new BigDecimal("124.0000"),db.queryForObject("SELECT total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=?",BigDecimal.class,f.variant.id(),f.warehouse));assertEquals(new BigDecimal("124.0000"),db.queryForObject("SELECT credit FROM supplier_ledger_entries WHERE source_id=?",BigDecimal.class,r.id()));UUID j=db.queryForObject("SELECT id FROM journal_entries WHERE source_id=?",UUID.class,r.id());assertEquals(0,db.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,j).signum());}
 @Test void serializedReceiptRequiresExactUnitsAndCreatesDevices(){var f=fixture(Tracking.SERIALIZED);var d=draft(f,2,BigDecimal.ZERO);String a=imei(),b=imei();var req=new ReceiveRequest(0,List.of(new SerialLine(f.variant.id(),List.of(new SerialUnit(a,null,"SER-A"),new SerialUnit(b,null,"SER-B")))));var r=receipts.receive(d.header().id(),UUID.randomUUID(),req,actor);assertEquals(2,db.queryForObject("SELECT count(*) FROM inventory_serial_items WHERE variant_id=?",Integer.class,f.variant.id()));assertEquals(2,db.queryForObject("SELECT count(*) FROM stock_movements WHERE variant_id=? AND movement_type='PURCHASE'",Integer.class,f.variant.id()));assertEquals("25.0000",r.total());}
 @Test void retryDoesNotDoubleReceive(){var f=fixture(Tracking.QUANTITY);var d=draft(f,3,BigDecimal.ZERO);UUID key=UUID.randomUUID();var req=new ReceiveRequest(0,List.of());var a=receipts.receive(d.header().id(),key,req,actor);var b=receipts.receive(d.header().id(),key,req,actor);assertEquals(a.id(),b.id());assertEquals(3,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,f.variant.id()));assertEquals(1,db.queryForObject("SELECT count(*) FROM purchase_receipts WHERE draft_id=?",Integer.class,d.header().id()));}
 @Test void secondDifferentReceiptRejected(){var f=fixture(Tracking.QUANTITY);var d=draft(f,1,BigDecimal.ZERO);receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of()),actor);assertEquals("DRAFT_NOT_RECEIVABLE",assertThrows(ApiException.class,()->receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(1,List.of()),actor)).getCode());}
 @Test void missingSerialsRollBackEverything(){var f=fixture(Tracking.SERIALIZED);var d=draft(f,2,BigDecimal.ZERO);assertEquals("SERIAL_COUNT_MISMATCH",assertThrows(ApiException.class,()->receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of()),actor)).getCode());assertEquals(0,db.queryForObject("SELECT count(*) FROM purchase_receipts WHERE draft_id=?",Integer.class,d.header().id()));assertEquals(0,db.queryForObject("SELECT count(*) FROM stock_balances WHERE variant_id=?",Integer.class,f.variant.id()));}
 @Test void duplicateExistingImeiRollsBackReceipt(){var f=fixture(Tracking.SERIALIZED);var d1=draft(f,1,BigDecimal.ZERO);String value=imei();receipts.receive(d1.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of(new SerialLine(f.variant.id(),List.of(new SerialUnit(value,null,null))))),actor);var d2=draft(f,1,BigDecimal.ZERO);assertThrows(DataIntegrityViolationException.class,()->receipts.receive(d2.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of(new SerialLine(f.variant.id(),List.of(new SerialUnit(null,value,null))))),actor));assertEquals("DRAFT",drafts.get(d2.header().id()).header().status());assertEquals(1,db.queryForObject("SELECT count(*) FROM inventory_serial_items WHERE variant_id=?",Integer.class,f.variant.id()));}
 @Test void legacyForeignCurrencyDraftCannotPostToAccounting(){var f=fixture(Tracking.QUANTITY);var d=draft(f,2,BigDecimal.ZERO);db.update("UPDATE purchase_drafts SET currency='EUR' WHERE id=?",d.header().id());assertEquals("PURCHASE_CURRENCY_MUST_MATCH_STORE",assertThrows(ApiException.class,()->receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of()),actor)).getCode());assertEquals(0,db.queryForObject("SELECT count(*) FROM purchase_receipts WHERE draft_id=?",Integer.class,d.header().id()));assertEquals(0,db.queryForObject("SELECT count(*) FROM stock_balances WHERE variant_id=?",Integer.class,f.variant.id()));}

 @Test void postedPurchaseRecordsAreImmutable(){var f=fixture(Tracking.QUANTITY);var d=draft(f,1,BigDecimal.ZERO);var r=receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of()),actor);assertThrows(DataIntegrityViolationException.class,()->db.update("DELETE FROM purchase_receipts WHERE id=?",r.id()));assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE supplier_ledger_entries SET credit=1 WHERE source_id=?",r.id()));}
}
