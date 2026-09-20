package com.smartphonestore.inventory;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.*;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

import static com.smartphonestore.inventory.InventoryDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class InventoryAdjustmentIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
        r.add("app.bootstrap.admin-username",()->"adjustment-owner");
        r.add("app.bootstrap.admin-password",()->"test-only-"+UUID.randomUUID());
    }

    @Autowired CatalogService catalog;
    @Autowired InventoryService inventory;
    @Autowired InventoryAdjustmentService adjustments;
    @Autowired JdbcTemplate db;
    AuthenticatedUser actor;

    @BeforeEach void actor(){
        UUID preferredId=UUID.nameUUIDFromBytes("adjustment-owner".getBytes(StandardCharsets.UTF_8));
        db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true) ON CONFLICT (username) DO NOTHING",
                preferredId,"adjustment-owner","Inventory Adjustment Test","test-only");
        UUID userId=db.queryForObject("SELECT id FROM app_users WHERE username='adjustment-owner'",UUID.class);
        actor=new AuthenticatedUser(userId,"adjustment-owner","Inventory Adjustment Test",Set.of("PRODUCT_VIEW_COST","INVENTORY_OPENING"));
    }

    record Fixture(Variant variant, UUID warehouseId){}
    Fixture fixture(Tracking tracking){
        String tag=UUID.randomUUID().toString();
        var warehouse=catalog.createName("warehouses",new NameRequest("Adjustment "+tag),actor);
        var product=catalog.createProduct(new ProductRequest("Product "+tag,null,null,tracking),actor);
        var variant=catalog.createVariant(product.id(),new VariantRequest("Default",tag,new BigDecimal("100"),BigDecimal.ZERO,2),actor);
        return new Fixture(variant,warehouse.id());
    }

    @Test void adjustmentAddsQuantityAndRecalculatesWeightedAverage(){
        var f=fixture(Tracking.QUANTITY);
        inventory.open(UUID.randomUUID(),new OpeningRequest(f.variant.id(),f.warehouseId,10,new BigDecimal("10"),"Opening",java.util.List.of()),actor);
        var result=adjustments.add(UUID.randomUUID(),new AdjustmentInRequest(f.variant.id(),f.warehouseId,5,new BigDecimal("16"),"تصحيح جرد"),actor);
        assertEquals(5,result.quantity());
        assertEquals(15,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,f.variant.id(),f.warehouseId));
        assertEquals(0,new BigDecimal("12.00000000").compareTo(db.queryForObject("SELECT average_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=?",BigDecimal.class,f.variant.id(),f.warehouseId)));
        assertEquals(1,db.queryForObject("SELECT count(*) FROM stock_movements WHERE variant_id=? AND warehouse_id=? AND movement_type='ADJUSTMENT_IN'",Integer.class,f.variant.id(),f.warehouseId));
        assertEquals(0,db.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,result.journalId()).signum());
    }

    @Test void retryWithSameKeyDoesNotDuplicateStock(){
        var f=fixture(Tracking.QUANTITY);UUID key=UUID.randomUUID();
        var req=new AdjustmentInRequest(f.variant.id(),f.warehouseId,3,new BigDecimal("7.5"),"تسوية مخزون");
        var first=adjustments.add(key,req,actor);var second=adjustments.add(key,req,actor);
        assertEquals(first.id(),second.id());
        assertEquals(3,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,f.variant.id(),f.warehouseId));
    }

    @Test void serializedProductIsRejected(){
        var f=fixture(Tracking.SERIALIZED);
        var error=assertThrows(ApiException.class,()->adjustments.add(UUID.randomUUID(),new AdjustmentInRequest(f.variant.id(),f.warehouseId,1,new BigDecimal("50"),"تصحيح جرد"),actor));
        assertEquals("QUANTITY_ONLY_ADJUSTMENT",error.getCode());
    }

    @Test void arbitraryReasonIsRejected(){
        var f=fixture(Tracking.QUANTITY);
        var error=assertThrows(ApiException.class,()->adjustments.add(UUID.randomUUID(),new AdjustmentInRequest(f.variant.id(),f.warehouseId,1,new BigDecimal("50"),"سبب حر"),actor));
        assertEquals("INVALID_INVENTORY_ADJUSTMENT_REASON",error.getCode());
    }
}