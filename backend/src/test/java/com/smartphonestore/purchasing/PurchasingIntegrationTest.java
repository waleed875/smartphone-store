package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.*;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static com.smartphonestore.purchasing.PurchasingDtos.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real PostgreSQL tests. Set TEST_DB_URL to an isolated disposable database. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class PurchasingIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
        r.add("app.bootstrap.admin-username",()->"integration-owner");
        r.add("app.bootstrap.admin-password",()->"test-only-"+UUID.randomUUID());
    }
    @Autowired SupplierService suppliers;
    @Autowired PurchaseDraftService drafts;
    @Autowired CatalogService catalog;
    @Autowired JdbcTemplate db;
    AuthenticatedUser actor;
    @BeforeEach void actor() {
        UUID preferredId=UUID.nameUUIDFromBytes("integration-owner".getBytes(StandardCharsets.UTF_8));
        db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true) ON CONFLICT (username) DO NOTHING",
                preferredId,"integration-owner","Integration Owner","test-only");
        UUID userId=db.queryForObject("SELECT id FROM app_users WHERE username='integration-owner'",UUID.class);
        actor=new AuthenticatedUser(userId,"integration-owner","Integration Owner",Set.of("PURCHASE_CREATE","PRODUCT_VIEW_COST"));
    }
    SupplierInput input(String name){return new SupplierInput(name,"","+41791234567","","","");}
    record Fixture(Supplier supplier,Variant variant,UUID warehouse){}
    Fixture fixture(Tracking tracking) {
        String tag=UUID.randomUUID().toString();
        var supplier=suppliers.create(UUID.randomUUID(),input("Supplier "+tag),actor);
        var warehouse=catalog.createName("warehouses",new NameRequest("Warehouse "+tag),actor);
        var product=catalog.createProduct(new ProductRequest("Product "+tag,null,null,tracking),actor);
        var variant=catalog.createVariant(product.id(),new VariantRequest("Default",tag,new BigDecimal("100"),BigDecimal.ZERO,1),actor);
        return new Fixture(supplier,variant,warehouse.id());
    }
    DraftInput request(Fixture f,String invoice,int quantity) {
        return new DraftInput(f.supplier.id(),invoice,f.warehouse,LocalDate.of(2026,9,15),"USD",new BigDecimal("1"),"Draft notes",
            List.of(new DraftLineInput(f.variant.id(),quantity,new BigDecimal("12.50"))));
    }
    SupplierInput oldInput(Supplier s){return new SupplierInput(s.name(),s.contactName(),s.phone(),s.email(),s.address(),s.notes());}
    @Test void supplierRetryReturnsSameRowAndOneAudit() {
        UUID key=UUID.randomUUID();var req=input("Retry "+key);
        var first=suppliers.create(key,req,actor);var second=suppliers.create(key,req,actor);
        assertEquals(first.id(),second.id());
        assertEquals(1,db.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='SUPPLIER_CREATE'",Integer.class,first.id().toString()));
    }
    @Test void supplierKeyCannotBeReusedForOtherPayload() {
        UUID key=UUID.randomUUID();suppliers.create(key,input("First"),actor);
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(ApiException.class,()->suppliers.create(key,input("Second"),actor)).getCode());
    }
    @Test void supplierStaleEditRejected() {
        var s=suppliers.create(UUID.randomUUID(),input("Versioned"),actor);
        var req=new SupplierUpdate(input("Edited"),true,0);suppliers.update(s.id(),req,actor);
        assertEquals("STALE_VERSION",assertThrows(ApiException.class,()->suppliers.update(s.id(),req,actor)).getCode());
    }
    @Test void draftCreatesNoStockSerialsOrJournal() {
        var f=fixture(Tracking.SERIALIZED);var d=drafts.create(UUID.randomUUID(),request(f,"ABC",2),actor);
        assertEquals("DRAFT",d.header().status());assertEquals(new BigDecimal("24.0000"),new BigDecimal(d.header().total()));
        assertEquals(1,d.lines().size());
        assertEquals(0,db.queryForObject("SELECT count(*) FROM stock_balances WHERE variant_id=?",Integer.class,f.variant.id()));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM stock_movements WHERE variant_id=?",Integer.class,f.variant.id()));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM inventory_serial_items WHERE variant_id=?",Integer.class,f.variant.id()));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM journal_entries WHERE source_id=?",Integer.class,d.header().id()));
    }
    @Test void draftRetryReturnsOneDraft() {
        var f=fixture(Tracking.QUANTITY);var r=request(f,"",2);UUID key=UUID.randomUUID();
        var a=drafts.create(key,r,actor);var b=drafts.create(key,r,actor);assertEquals(a.header().id(),b.header().id());
        assertEquals(1,db.queryForObject("SELECT count(*) FROM purchase_drafts WHERE idempotency_key=?",Integer.class,key));
    }
    @Test void draftRetryWithDifferentQuantityRejected() {
        var f=fixture(Tracking.QUANTITY);UUID key=UUID.randomUUID();drafts.create(key,request(f,"",2),actor);
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(ApiException.class,()->drafts.create(key,request(f,"",3),actor)).getCode());
    }
    @Test void duplicateSupplierInvoiceRejectedCaseInsensitively() {
        var f=fixture(Tracking.QUANTITY);drafts.create(UUID.randomUUID(),request(f," Invoice-123 ",2),actor);
        assertEquals("DUPLICATE_SUPPLIER_INVOICE",assertThrows(ApiException.class,()->drafts.create(UUID.randomUUID(),request(f,"invoice-123",2),actor)).getCode());
    }
    @Test void inactiveSupplierRejected() {
        var f=fixture(Tracking.QUANTITY);suppliers.update(f.supplier.id(),new SupplierUpdate(oldInput(f.supplier),false,0),actor);
        assertEquals("INACTIVE_SUPPLIER",assertThrows(ApiException.class,()->drafts.create(UUID.randomUUID(),request(f,"",2),actor)).getCode());
    }
    @Test void inactiveVariantRejected() {
        var f=fixture(Tracking.QUANTITY);catalog.updateVariant(f.variant.id(),new VariantUpdate("Default",new BigDecimal("100"),BigDecimal.ZERO,1,false,0),actor);
        assertEquals("INACTIVE_PRODUCT",assertThrows(ApiException.class,()->drafts.create(UUID.randomUUID(),request(f,"",2),actor)).getCode());
    }
    @Test void updateChangesLinesAndRejectsStaleVersion() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"",2),actor);
        var change=new DraftUpdate(request(f,"",4),d.header().version());var edited=drafts.update(d.header().id(),change,actor);
        assertEquals(4,edited.lines().getFirst().quantity());assertEquals("49.0000",edited.header().total());assertEquals(1,edited.header().version());
        assertEquals("STALE_VERSION",assertThrows(ApiException.class,()->drafts.update(d.header().id(),change,actor)).getCode());
    }
    @Test void cancelRetainsLinesAndIsRetryable() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"",2),actor);
        var req=new CancelInput(0,"Supplier order changed");var cancelled=drafts.cancel(d.header().id(),req,actor);
        assertEquals("CANCELLED",cancelled.header().status());assertEquals(1,cancelled.lines().size());
        assertEquals(cancelled.header().version(),drafts.cancel(d.header().id(),req,actor).header().version());
        assertThrows(ApiException.class,()->drafts.update(d.header().id(),new DraftUpdate(request(f,"",3),1),actor));
    }
    @Test void cancelledLinesAndHeadersCannotBeMutatedThroughSql() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"",2),actor);
        drafts.cancel(d.header().id(),new CancelInput(0,"Cancelled"),actor);
        assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE purchase_draft_lines SET quantity=3 WHERE draft_id=?",d.header().id()));
        assertThrows(DataIntegrityViolationException.class,()->db.update("DELETE FROM purchase_drafts WHERE id=?",d.header().id()));
    }
    @Test void inconsistentDraftTotalsRejectedAtCommit() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"",2),actor);
        assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE purchase_drafts SET subtotal=999,total=998 WHERE id=?",d.header().id()));
        assertEquals("24.0000",drafts.get(d.header().id()).header().total());
    }
    @Test void cancellationReleasesDraftInvoiceReservation() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"INV-99",2),actor);
        drafts.cancel(d.header().id(),new CancelInput(0,"Wrong draft"),actor);
        assertNotEquals(d.header().id(),drafts.create(UUID.randomUUID(),request(f,"INV-99",3),actor).header().id());
    }
    @Test void receivedFilterIsAccepted() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"",2),actor);
        db.update("UPDATE purchase_drafts SET status='RECEIVED',version=version+1 WHERE id=?",d.header().id());
        var page=drafts.list("","RECEIVED",0,25);
        assertTrue(page.items().stream().anyMatch(x->x.id().equals(d.header().id())));
    }
    @Test void receivedSupplierInvoiceCannotBeReused() {
        var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),request(f,"INV-RECEIVED",2),actor);
        db.update("UPDATE purchase_drafts SET status='RECEIVED',version=version+1 WHERE id=?",d.header().id());
        assertEquals("DUPLICATE_SUPPLIER_INVOICE",assertThrows(ApiException.class,
            ()->drafts.create(UUID.randomUUID(),request(f,"inv-received",3),actor)).getCode());
    }
    @Test void purchaseCurrencyMustMatchStoreCurrency() {
        var f=fixture(Tracking.QUANTITY);var usd=request(f,"",2);
        var eur=new DraftInput(usd.supplierId(),usd.supplierInvoice(),usd.warehouseId(),usd.documentDate(),"EUR",usd.discount(),usd.notes(),usd.lines());
        assertEquals("PURCHASE_CURRENCY_MUST_MATCH_STORE",assertThrows(ApiException.class,
            ()->drafts.create(UUID.randomUUID(),eur,actor)).getCode());
    }

    @Test void concurrentRetryCreatesOnlyOneDraft() throws Exception {
        var f=fixture(Tracking.QUANTITY);var r=request(f,"",2);UUID key=UUID.randomUUID();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->drafts.create(key,r,actor));var b=pool.submit(()->drafts.create(key,r,actor));
            assertEquals(a.get(20,TimeUnit.SECONDS).header().id(),b.get(20,TimeUnit.SECONDS).header().id());
        }
        assertEquals(1,db.queryForObject("SELECT count(*) FROM purchase_drafts WHERE idempotency_key=?",Integer.class,key));
    }
}
