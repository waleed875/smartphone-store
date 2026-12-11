package com.smartphonestore.inventory;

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
import java.util.*;
import java.util.concurrent.*;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class CatalogInventoryIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
        r.add("app.bootstrap.admin-username",()->"integration-owner");
        r.add("app.bootstrap.admin-password",()->"test-only-"+UUID.randomUUID());
    }
    @Autowired CatalogService catalog;
    @Autowired InventoryService inventory;
    @Autowired JdbcTemplate db;
    AuthenticatedUser actor;
    @BeforeEach void actor(){UUID preferredId=UUID.nameUUIDFromBytes("integration-owner".getBytes(StandardCharsets.UTF_8));db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true) ON CONFLICT (username) DO NOTHING",preferredId,"integration-owner","Integration Owner","test-only");UUID userId=db.queryForObject("SELECT id FROM app_users WHERE username='integration-owner'",UUID.class);actor=new AuthenticatedUser(userId,"integration-owner","Integration Owner",Set.of("PRODUCT_VIEW_COST","INVENTORY_OPENING"));}
    record Fixture(Variant v,UUID w){}
    Fixture fixture(Tracking tracking){
        String tag=UUID.randomUUID().toString();
        var warehouse=catalog.createName("warehouses",new NameRequest("Warehouse "+tag),actor);
        var product=catalog.createProduct(new ProductRequest("Device "+tag,null,null,tracking),actor);
        var variant=catalog.createVariant(product.id(),new VariantRequest("Default",tag,new BigDecimal("100"),BigDecimal.ZERO,2),actor);
        return new Fixture(variant,warehouse.id());
    }
    OpeningRequest quantity(Fixture f){return new OpeningRequest(f.v.id(),f.w,10,new BigDecimal("12.50"),"Initial physical count",List.of());}
    static String imei(){String base="35"+String.format("%012d",ThreadLocalRandom.current().nextLong(1_000_000_000_000L));int sum=0;for(int i=0;i<14;i++){int n=base.charAt(i)-'0';if(i%2==1){n*=2;if(n>9)n-=9;}sum+=n;}return base+(10-sum%10)%10;}
    OpeningRequest serialized(Fixture f,String one,String two){return new OpeningRequest(f.v.id(),f.w,1,null,"Counted device",List.of(new SerialInput(one,two,null,new BigDecimal("80"))));}
    long movements(UUID variant){return db.queryForObject("SELECT count(*) FROM stock_movements WHERE variant_id=?",Long.class,variant);}

    @Test void inventorySummaryMatchesExactStockCostLedger(){
        var f=fixture(Tracking.QUANTITY);
        inventory.open(UUID.randomUUID(),new OpeningRequest(f.v.id(),f.w,3,
            new BigDecimal("0.3333"),"Exact cost check",List.of()),actor);
        BigDecimal expected=db.queryForObject("SELECT coalesce(sum(total_cost),0) FROM stock_balances",BigDecimal.class);
        assertEquals(0,expected.compareTo(new BigDecimal(inventory.summary(true).inventoryValue())));
    }

    @Test void quantityOpeningPostsStockJournalAndAuditAtomically(){
        var f=fixture(Tracking.QUANTITY);var result=inventory.open(UUID.randomUUID(),quantity(f),actor);
        assertEquals(10,result.quantity());assertEquals(0,new BigDecimal("125").compareTo(new BigDecimal(result.totalCost())));
        assertEquals(1,movements(f.v.id()));
        assertEquals(10,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,f.v.id()));
        assertEquals(0,db.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,result.journalId()).signum());
        assertEquals(1,db.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='OPENING_STOCK'",Integer.class,result.id().toString()));
    }
    @Test void retryReturnsSameBatchWithoutDuplicatingStock(){var f=fixture(Tracking.QUANTITY);UUID key=UUID.randomUUID();var req=quantity(f);var a=inventory.open(key,req,actor);var b=inventory.open(key,req,actor);assertEquals(a.id(),b.id());assertEquals(1,movements(f.v.id()));}
    @Test void sameKeyDifferentPayloadRejected(){var f=fixture(Tracking.QUANTITY);UUID key=UUID.randomUUID();inventory.open(key,quantity(f),actor);var req=new OpeningRequest(f.v.id(),f.w,12,new BigDecimal("12.50"),"Changed count",List.of());var e=assertThrows(ApiException.class,()->inventory.open(key,req,actor));assertEquals("IDEMPOTENCY_CONFLICT",e.getCode());}
    @Test void secondOpeningForSameStockRejected(){var f=fixture(Tracking.QUANTITY);inventory.open(UUID.randomUUID(),quantity(f),actor);assertEquals("OPENING_ALREADY_EXISTS",assertThrows(ApiException.class,()->inventory.open(UUID.randomUUID(),quantity(f),actor)).getCode());}
    @Test void imeiCannotAppearInEitherSlotOfAnotherDeviceAndFailedBatchRollsBack(){
        var a=fixture(Tracking.SERIALIZED);String common=imei();inventory.open(UUID.randomUUID(),serialized(a,common,null),actor);
        var b=fixture(Tracking.SERIALIZED);assertThrows(DataIntegrityViolationException.class,()->inventory.open(UUID.randomUUID(),serialized(b,null,common),actor));
        assertEquals(0,movements(b.v.id()));assertEquals(0,db.queryForObject("SELECT count(*) FROM opening_batches WHERE variant_id=?",Integer.class,b.v.id()));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM inventory_serial_items WHERE variant_id=?",Integer.class,b.v.id()));
    }
    @Test void duplicateSlotsWithinOneDeviceRejected(){var f=fixture(Tracking.SERIALIZED);String value=imei();assertEquals("DUPLICATE_IMEI",assertThrows(ApiException.class,()->inventory.open(UUID.randomUUID(),serialized(f,value,value),actor)).getCode());assertEquals(0,movements(f.v.id()));}
    @Test void identifierIsRequired(){var f=fixture(Tracking.SERIALIZED);assertEquals("IDENTIFIER_REQUIRED",assertThrows(ApiException.class,()->inventory.open(UUID.randomUUID(),serialized(f,null,null),actor)).getCode());}
    @Test void barcodeKeepsLeadingZeroAndFindsVariant(){var f=fixture(Tracking.QUANTITY);String code="00"+UUID.randomUUID();catalog.addBarcode(f.v.id(),new BarcodeRequest(code),actor);assertEquals(f.v.id(),catalog.lookup(code).id());}
    @Test void createVariantCanAttachBarcodeAtomically(){String tag=UUID.randomUUID().toString();String code="00"+UUID.randomUUID();var product=catalog.createProduct(new ProductRequest("Scanned "+tag,null,null,Tracking.QUANTITY),actor);var variant=catalog.createVariant(product.id(),new VariantRequest("Default",tag,new BigDecimal("100"),BigDecimal.ZERO,2,0,code),actor);assertEquals(List.of(code),variant.barcodes());assertEquals(variant.id(),catalog.lookup(code).id());}
    @Test void staleUpdateRejected(){var f=fixture(Tracking.QUANTITY);var req=new VariantUpdate("Updated",new BigDecimal("150"),BigDecimal.ZERO,1,true,0);catalog.updateVariant(f.v.id(),req,actor);assertEquals("STALE_VERSION",assertThrows(ApiException.class,()->catalog.updateVariant(f.v.id(),req,actor)).getCode());}
    @Test void costsAreAbsentInNonCostProjection(){var f=fixture(Tracking.SERIALIZED);String value=imei();inventory.open(UUID.randomUUID(),serialized(f,value,null),actor);assertNull(inventory.serials(value,0,25,false).items().getFirst().actualCost());assertNull(inventory.summary(false).inventoryValue());}
    @Test void ledgerCannotBeOverwritten(){var f=fixture(Tracking.QUANTITY);inventory.open(UUID.randomUUID(),quantity(f),actor);assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE stock_movements SET quantity_delta=99 WHERE variant_id=?",f.v.id()));}
    @Test void concurrentRetryCreatesOneBatch() throws Exception {
        var f=fixture(Tracking.QUANTITY);UUID key=UUID.randomUUID();var req=quantity(f);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->inventory.open(key,req,actor));var b=pool.submit(()->inventory.open(key,req,actor));
            assertEquals(a.get(20,TimeUnit.SECONDS).id(),b.get(20,TimeUnit.SECONDS).id());assertEquals(1,movements(f.v.id()));
        }
    }
}
