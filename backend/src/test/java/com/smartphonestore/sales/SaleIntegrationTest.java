package com.smartphonestore.sales;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.*;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.inventory.InventoryService;
import com.smartphonestore.user.UserRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static com.smartphonestore.sales.CustomerDtos.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SaleIntegrationTest {
    @DynamicPropertySource static void dbProps(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
        r.add("app.bootstrap.admin-username",()->"sales-owner");
        r.add("app.bootstrap.admin-password",()->"test-only-"+UUID.randomUUID());
    }
    @Autowired CatalogService catalog; @Autowired InventoryService inventory; @Autowired SaleService sales; @Autowired CustomerService customers;
    @Autowired JdbcTemplate db; @Autowired UserRepository users;
    AuthenticatedUser actor; UUID cash;
    @BeforeEach void setup(){var u=users.findAll().stream().findFirst().orElseThrow();actor=new AuthenticatedUser(u.getId(),u.getUsername(),u.getDisplayName(),Set.of());cash=db.queryForObject("SELECT id FROM payment_methods WHERE code='CASH'",UUID.class);}
    record F(Variant variant,UUID warehouse){}
    F quantity(int qty,String cost,String min){String tag=UUID.randomUUID().toString();var w=catalog.createName("warehouses",new NameRequest("W "+tag),actor);var p=catalog.createProduct(new ProductRequest("P "+tag,null,null,Tracking.QUANTITY),actor);var v=catalog.createVariant(p.id(),new VariantRequest("Default",tag,new BigDecimal("100"),new BigDecimal(min),0),actor);inventory.open(UUID.randomUUID(),new OpeningRequest(v.id(),w.id(),qty,new BigDecimal(cost),"Opening",List.of()),actor);return new F(v,w.id());}
    static String imei(){String base="35"+String.format("%012d",ThreadLocalRandom.current().nextLong(1_000_000_000_000L));int sum=0;for(int i=0;i<14;i++){int n=base.charAt(i)-'0';if(i%2==1){n*=2;if(n>9)n-=9;}sum+=n;}return base+(10-sum%10)%10;}
    F serialized(){String tag=UUID.randomUUID().toString();var w=catalog.createName("warehouses",new NameRequest("W "+tag),actor);var p=catalog.createProduct(new ProductRequest("Phone "+tag,null,null,Tracking.SERIALIZED),actor);var v=catalog.createVariant(p.id(),new VariantRequest("Default",tag,new BigDecimal("500"),new BigDecimal("300"),0),actor);inventory.open(UUID.randomUUID(),new OpeningRequest(v.id(),w.id(),1,null,"Opening",List.of(new SerialInput(imei(),null,"SN"+tag.substring(0,8).toUpperCase(),new BigDecimal("250")))),actor);return new F(v,w.id());}
    SaleRequest sale(F f,int qty,String price,UUID customer,List<UUID> serials,String paid){return new SaleRequest(f.warehouse,customer,"USD",BigDecimal.ZERO,"",List.of(new SaleLineInput(f.variant.id(),qty,new BigDecimal(price),serials)),new BigDecimal(paid).signum()==0?List.of():List.of(new SalePaymentInput(cash,new BigDecimal(paid),"")));}

    @Test void nonexistentSkuIsRejectedAsNotFoundBeforeSaleOrJournalChanges(){
        var fixture=quantity(2,"10","20");
        UUID missing=UUID.randomUUID();
        var request=new SaleRequest(fixture.warehouse(),null,"USD",BigDecimal.ZERO,"",
            List.of(new SaleLineInput(missing,1,new BigDecimal("50"),List.of())),
            List.of(new SalePaymentInput(cash,new BigDecimal("50"),"")));
        var error=assertThrows(ApiException.class,
            ()->sales.complete(UUID.randomUUID(),request,actor));
        assertEquals("NOT_FOUND",error.getCode());
        assertEquals(0,db.queryForObject(
            "SELECT count(*) FROM sales WHERE warehouse_id=?",Integer.class,fixture.warehouse()));
        assertEquals(2,db.queryForObject(
            "SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,fixture.variant().id()));
    }

    @Test void replayingSaleKeyWithDifferentFinancialPayloadCannotPostAgain(){
        var fixture=quantity(2,"10","20");
        UUID key=UUID.randomUUID();
        var first=sales.complete(key,sale(fixture,1,"50",null,List.of(),"50"),actor);
        var changed=sale(fixture,1,"60",null,List.of(),"60");
        var error=assertThrows(ApiException.class,()->sales.complete(key,changed,actor));
        assertEquals("IDEMPOTENCY_CONFLICT",error.getCode());
        assertEquals(1,db.queryForObject(
           "SELECT count(*) FROM sales WHERE idempotency_key=?",Integer.class,key));
        assertEquals(1,db.queryForObject(
           "SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,fixture.variant().id()));
        assertEquals(0,new BigDecimal("50").compareTo(
           db.queryForObject("SELECT total FROM sales WHERE id=?",BigDecimal.class,first.id())));
    }

    @Test void verySmallAccessoryKeepsPositiveNetValueWhenDiscountRoundsTowardLastLine(){
        var fixture=quantity(1,"0.0001","0");
        String tag=UUID.randomUUID().toString();
        var product=catalog.createProduct(
            new ProductRequest("Accessory "+tag,null,null,Tracking.QUANTITY),actor);
        var tiny=catalog.createVariant(product.id(),
            new VariantRequest("Default","ACC-"+tag,new BigDecimal("0.0002"),
                BigDecimal.ZERO,0),actor);
        inventory.open(UUID.randomUUID(),new OpeningRequest(
            tiny.id(),fixture.warehouse(),1,new BigDecimal("0.0001"),"Opening",List.of()),actor);
        var sale=sales.complete(UUID.randomUUID(),new SaleRequest(
            fixture.warehouse(),null,"USD",new BigDecimal("0.0035"),"",
            List.of(
                new SaleLineInput(fixture.variant().id(),1,new BigDecimal("0.0044"),List.of()),
                new SaleLineInput(tiny.id(),1,new BigDecimal("0.0002"),List.of())
            ),List.of(new SalePaymentInput(cash,new BigDecimal("0.0011"),""))),actor);
        assertEquals("0.0011",sale.total());
        var amounts=db.queryForList("""
           SELECT discount_share,net_total FROM sale_items WHERE sale_id=? ORDER BY line_number
           """,sale.id());
        assertEquals(0,new BigDecimal("0.0034").compareTo(
            (BigDecimal)amounts.get(0).get("discount_share")));
        assertEquals(0,new BigDecimal("0.0001").compareTo(
            (BigDecimal)amounts.get(1).get("discount_share")));
        assertEquals(0,new BigDecimal("0.0001").compareTo(
            (BigDecimal)amounts.get(1).get("net_total")));
        assertEquals(0,db.queryForObject("""
           SELECT coalesce(sum(l.debit-l.credit),0)
           FROM journal_entries j JOIN journal_entry_lines l ON l.entry_id=j.id
           WHERE j.source_type='SALE' AND j.source_id=?
           """,BigDecimal.class,sale.id()).signum());
    }

    @Test void mixedSkuSaleSplitsMultiLineDiscountWithoutCreatingOrLosingMoney(){
        var fixture=quantity(5,"1","0");
        String tag=UUID.randomUUID().toString();
        var product2=catalog.createProduct(new ProductRequest("Line2 "+tag,null,null,Tracking.QUANTITY),actor);
        var variant2=catalog.createVariant(product2.id(),
            new VariantRequest("Default","SECOND-"+tag,new BigDecimal("50"),BigDecimal.ZERO,0),actor);
        var product3=catalog.createProduct(new ProductRequest("Line3 "+tag,null,null,Tracking.QUANTITY),actor);
        var variant3=catalog.createVariant(product3.id(),
            new VariantRequest("Default","THIRD-"+tag,new BigDecimal("33.3333"),BigDecimal.ZERO,0),actor);
        inventory.open(UUID.randomUUID(),new OpeningRequest(
            variant2.id(),fixture.warehouse(),3,new BigDecimal("1.2345"),"Opening",List.of()),actor);
        inventory.open(UUID.randomUUID(),new OpeningRequest(
            variant3.id(),fixture.warehouse(),1,new BigDecimal("7.7777"),"Opening",List.of()),actor);
        var request=new SaleRequest(fixture.warehouse(),null,"USD",new BigDecimal("20.0001"),"",
            List.of(
                new SaleLineInput(fixture.variant().id(),2,new BigDecimal("100"),List.of()),
                new SaleLineInput(variant2.id(),3,new BigDecimal("50"),List.of()),
                new SaleLineInput(variant3.id(),1,new BigDecimal("33.3333"),List.of())
            ),List.of(new SalePaymentInput(cash,new BigDecimal("363.3332"),"")));
        var sale=sales.complete(UUID.randomUUID(),request,actor);
        assertEquals("383.3333",sale.subtotal());
        assertEquals("20.0001",sale.discount());
        assertEquals("363.3332",sale.total());
        var sums=db.queryForMap("""
            SELECT sum(gross_total) gross,sum(discount_share) discount,
                   sum(net_total) net,sum(cost_total) cost
            FROM sale_items WHERE sale_id=?
            """,sale.id());
        assertEquals(0,new BigDecimal("383.3333").compareTo((BigDecimal)sums.get("gross")));
        assertEquals(0,new BigDecimal("20.0001").compareTo((BigDecimal)sums.get("discount")));
        assertEquals(0,new BigDecimal("363.3332").compareTo((BigDecimal)sums.get("net")));
        assertEquals(0,new BigDecimal("13.4812").compareTo((BigDecimal)sums.get("cost")));
        assertEquals(3,db.queryForObject(
            "SELECT count(*) FROM sale_items WHERE sale_id=?",Integer.class,sale.id()));
        assertEquals(0,db.queryForObject("""
            SELECT coalesce(sum(l.debit-l.credit),0) FROM journal_entries j
            JOIN journal_entry_lines l ON l.entry_id=j.id
            WHERE j.source_type='SALE' AND j.source_id=?
            """,BigDecimal.class,sale.id()).signum());
        assertEquals(3,db.queryForObject(
            "SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,fixture.variant().id()));
        assertEquals(0,db.queryForObject(
            "SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,variant2.id()));
        assertEquals(0,db.queryForObject(
            "SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,variant3.id()));
    }

    @Test void roundingCannotHideNetUnitPriceBelowMinimum(){
        var fixture=quantity(2,"0.0001","0.0002");
        var input=new SaleRequest(fixture.warehouse(),null,"USD",new BigDecimal("0.0003"),"",
            List.of(new SaleLineInput(fixture.variant().id(),2,new BigDecimal("0.0003"),List.of())),
            List.of(new SalePaymentInput(cash,new BigDecimal("0.0003"),"")));
        var error=assertThrows(ApiException.class,
            ()->sales.complete(UUID.randomUUID(),input,actor));
        assertEquals("PRICE_BELOW_MINIMUM",error.getCode());
        assertEquals(2,db.queryForObject(
            "SELECT quantity FROM stock_balances WHERE variant_id=?",
            Integer.class,fixture.variant().id()));
        assertEquals(0,db.queryForObject(
            "SELECT count(*) FROM sales WHERE warehouse_id=?",
            Integer.class,fixture.warehouse()));
    }

    @Test void discountCannotLeaveLessThanMinimalRefundForEachSoldUnit(){
        var fixture=quantity(3,"0.0001","0");
        var request=new SaleRequest(fixture.warehouse(),null,"USD",new BigDecimal("0.0001"),"",
            List.of(new SaleLineInput(fixture.variant().id(),3,new BigDecimal("0.0001"),List.of())),
            List.of(new SalePaymentInput(cash,new BigDecimal("0.0002"),"")));
        var error=assertThrows(ApiException.class,
            ()->sales.complete(UUID.randomUUID(),request,actor));
        assertEquals("PRICE_BELOW_MINIMUM",error.getCode());
        assertEquals(3,db.queryForObject(
            "SELECT quantity FROM stock_balances WHERE variant_id=?",
            Integer.class,fixture.variant().id()));
    }

    @Test void foreignCurrencySaleIsRejectedBeforeStockChanges(){
        var f=quantity(2,"10","20");
        String base=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);
        String other="USD".equals(base)?"EUR":"USD";
        var request=new SaleRequest(f.warehouse,null,other,BigDecimal.ZERO,"",List.of(
            new SaleLineInput(f.variant.id(),1,new BigDecimal("30"),List.of())),
            List.of(new SalePaymentInput(cash,new BigDecimal("30"),"")));
        var error=assertThrows(ApiException.class,()->sales.complete(UUID.randomUUID(),request,actor));
        assertEquals("SALE_CURRENCY_MUST_MATCH_STORE",error.getCode());
        assertEquals(2,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,f.variant.id(),f.warehouse));
    }

    @Test void cashSaleReducesStockAndPostsBalancedJournal(){var f=quantity(5,"20","50");var result=sales.complete(UUID.randomUUID(),sale(f,2,"80",null,List.of(),"160"),actor);assertEquals("COMPLETED",result.status());assertEquals("0.0000",result.balance());assertEquals(3,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,f.variant.id(),f.warehouse));assertEquals(-2,db.queryForObject("SELECT sum(quantity_delta) FROM stock_movements WHERE sale_item_id IS NOT NULL AND variant_id=?",Integer.class,f.variant.id()));UUID j=db.queryForObject("SELECT id FROM journal_entries WHERE source_type='SALE' AND source_id=?",UUID.class,result.id());assertEquals(0,db.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,j).signum());}

    @Test void creditSaleRequiresCustomerAndCreatesReceivable(){var f=quantity(3,"10","20");assertEquals("CUSTOMER_REQUIRED_FOR_CREDIT",assertThrows(ApiException.class,()->sales.complete(UUID.randomUUID(),sale(f,1,"50",null,List.of(),"10"),actor)).getCode());var c=customers.create(UUID.randomUUID(),new CustomerInput("Credit customer","+41790000000","","",""),actor);var result=sales.complete(UUID.randomUUID(),sale(f,1,"50",c.id(),List.of(),"10"),actor);assertEquals("40.0000",result.balance());assertEquals(0,new BigDecimal("40.0000").compareTo(db.queryForObject("SELECT debit FROM customer_ledger_entries WHERE source_id=?",BigDecimal.class,result.id())));}

    @Test void serializedDeviceCannotBeSoldTwice(){var f=serialized();UUID item=db.queryForObject("SELECT id FROM inventory_serial_items WHERE variant_id=?",UUID.class,f.variant.id());sales.complete(UUID.randomUUID(),sale(f,1,"500",null,List.of(item),"500"),actor);assertEquals("SOLD",db.queryForObject("SELECT status FROM inventory_serial_items WHERE id=?",String.class,item));var e=assertThrows(ApiException.class,()->sales.complete(UUID.randomUUID(),sale(f,1,"500",null,List.of(item),"500"),actor));assertTrue(Set.of("INSUFFICIENT_STOCK","SERIAL_NOT_AVAILABLE").contains(e.getCode()));}

    @Test void priceBelowMinimumRejectedWithoutStockChange(){var f=quantity(2,"10","50");assertEquals("PRICE_BELOW_MINIMUM",assertThrows(ApiException.class,()->sales.complete(UUID.randomUUID(),sale(f,1,"49",null,List.of(),"49"),actor)).getCode());assertEquals(2,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,f.variant.id()));}

    @Test void insufficientStockRollsBack(){var f=quantity(1,"10","20");assertEquals("INSUFFICIENT_STOCK",assertThrows(ApiException.class,()->sales.complete(UUID.randomUUID(),sale(f,2,"30",null,List.of(),"60"),actor)).getCode());assertEquals(0,db.queryForObject("SELECT count(*) FROM sales WHERE warehouse_id=?",Integer.class,f.warehouse));}

    @Test void retryWithSameIdempotencyKeyReturnsSameSale(){var f=quantity(2,"10","20");UUID key=UUID.randomUUID();var req=sale(f,1,"30",null,List.of(),"30");var a=sales.complete(key,req,actor);var b=sales.complete(key,req,actor);assertEquals(a.id(),b.id());assertEquals(1,db.queryForObject("SELECT count(*) FROM sales WHERE idempotency_key=?",Integer.class,key));assertEquals(1,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,f.variant.id()));}
}
