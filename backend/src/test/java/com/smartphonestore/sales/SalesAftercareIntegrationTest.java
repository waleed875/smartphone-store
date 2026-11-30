package com.smartphonestore.sales;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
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
import static com.smartphonestore.catalog.CatalogDtos.*;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static com.smartphonestore.sales.CustomerDtos.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SalesAftercareIntegrationTest {
 @DynamicPropertySource static void db(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));}
 @Autowired CatalogService catalog; @Autowired com.smartphonestore.inventory.InventoryService inventory; @Autowired SaleService sales; @Autowired CustomerService customers; @Autowired SalesAftercareService aftercare; @Autowired UserRepository users; @Autowired JdbcTemplate jdbc;
 AuthenticatedUser actor; UUID cash;
 @BeforeEach void setup(){var u=users.findAll().stream().findFirst().orElseThrow();actor=new AuthenticatedUser(u.getId(),u.getUsername(),u.getDisplayName(),Set.of());cash=jdbc.queryForObject("SELECT id FROM payment_methods WHERE code='CASH'",UUID.class);}
 record F(Variant variant,UUID warehouse){}
 F qty(){String t=UUID.randomUUID().toString();var w=catalog.createName("warehouses",new NameRequest("R "+t),actor);var p=catalog.createProduct(new ProductRequest("Return "+t,null,null,Tracking.QUANTITY),actor);var v=catalog.createVariant(p.id(),new VariantRequest("Default",t,new BigDecimal("100"),new BigDecimal("10"),0),actor);inventory.open(UUID.randomUUID(),new OpeningRequest(v.id(),w.id(),4,new BigDecimal("20"),"Opening",List.of()),actor);return new F(v,w.id());}
 F tinyQuantity(){
    String tag=UUID.randomUUID().toString();
    var w=catalog.createName("warehouses",new NameRequest("Tiny "+tag),actor);
    var product=catalog.createProduct(
        new ProductRequest("Tiny "+tag,null,null,Tracking.QUANTITY),actor);
    var variant=catalog.createVariant(product.id(),
        new VariantRequest("Default",tag,new BigDecimal("0.0002"),BigDecimal.ZERO,0),actor);
    inventory.open(UUID.randomUUID(),
        new OpeningRequest(variant.id(),w.id(),4,new BigDecimal("0.0001"),"Opening",List.of()),actor);
    return new F(variant,w.id());
 }
 static String imei(){String base="35"+String.format("%012d",ThreadLocalRandom.current().nextLong(1_000_000_000_000L));int sum=0;for(int i=0;i<14;i++){int n=base.charAt(i)-'0';if(i%2==1){n*=2;if(n>9)n-=9;}sum+=n;}return base+(10-sum%10)%10;}
 F serial(){String t=UUID.randomUUID().toString();var w=catalog.createName("warehouses",new NameRequest("S "+t),actor);var p=catalog.createProduct(new ProductRequest("Phone "+t,null,null,Tracking.SERIALIZED),actor);var v=catalog.createVariant(p.id(),new VariantRequest("Default",t,new BigDecimal("500"),new BigDecimal("100"),0),actor);inventory.open(UUID.randomUUID(),new OpeningRequest(v.id(),w.id(),1,null,"Opening",List.of(new SerialInput(imei(),null,"SN"+t.substring(0,8).toUpperCase(),new BigDecimal("250")))),actor);return new F(v,w.id());}

 @Test void alteredReturnPayloadUsingSameKeyNeverReversesASecondTime(){
    var fixture=qty();
    var sale=sales.complete(UUID.randomUUID(),new SaleRequest(
        fixture.warehouse(),null,"USD",BigDecimal.ZERO,"",
        List.of(new SaleLineInput(fixture.variant().id(),2,new BigDecimal("50"),List.of())),
        List.of(new SalePaymentInput(cash,new BigDecimal("100"),""))),actor);
    UUID item=jdbc.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());
    UUID key=UUID.randomUUID();
    var original=new SaleReturnRequest(false,cash,"Original",
        List.of(new SaleReturnLineInput(item,1,List.of())));
    var completed=aftercare.returnSale(sale.id(),key,original,actor);
    var altered=new SaleReturnRequest(false,cash,"Altered",
        List.of(new SaleReturnLineInput(item,1,List.of())));
    var error=assertThrows(ApiException.class,
        ()->aftercare.returnSale(sale.id(),key,altered,actor));
    assertEquals("IDEMPOTENCY_CONFLICT",error.getCode());
    assertEquals(1,jdbc.queryForObject(
        "SELECT count(*) FROM sale_returns WHERE idempotency_key=?",Integer.class,key));
    assertEquals(3,jdbc.queryForObject(
        "SELECT quantity FROM stock_balances WHERE variant_id=?",Integer.class,fixture.variant().id()));
    assertEquals(0,new BigDecimal("50").compareTo(new BigDecimal(completed.total())));
 }

 @Test void tinyReturnsStayPositiveAndExactlyReconcileAllTheWayToLastUnit(){
    var fixture=tinyQuantity();
    var sold=sales.complete(UUID.randomUUID(),new SaleRequest(
        fixture.warehouse(),null,"USD",new BigDecimal("0.0002"),"",
        List.of(new SaleLineInput(fixture.variant().id(),3,new BigDecimal("0.0002"),List.of())),
        List.of(new SalePaymentInput(cash,new BigDecimal("0.0004"),""))),actor);
    UUID item=jdbc.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sold.id());
    BigDecimal refunded=BigDecimal.ZERO;
    BigDecimal reversedCost=BigDecimal.ZERO;
    for(int index=0;index<3;index++){
        UUID key=UUID.randomUUID();
        var request=new SaleReturnRequest(false,cash,"",
            List.of(new SaleReturnLineInput(item,1,List.of())));
        var refund=aftercare.returnSale(sold.id(),key,request,actor);
        assertTrue(new BigDecimal(refund.total()).signum()>0,"refund must never be zero");
        refunded=refunded.add(new BigDecimal(refund.total()));
        reversedCost=reversedCost.add(new BigDecimal(refund.costTotal()));
        var duplicate=aftercare.returnSale(sold.id(),key,request,actor);
        assertEquals(refund.id(),duplicate.id(),"retry cannot duplicate the refund");
        assertEquals(index+1,jdbc.queryForObject("""
           SELECT count(*) FROM sale_return_lines WHERE sale_item_id=?
           """,Integer.class,item));
    }
    assertEquals(0,refunded.compareTo(new BigDecimal("0.0004")));
    assertEquals(0,reversedCost.compareTo(new BigDecimal("0.0003")));
    assertEquals(4,jdbc.queryForObject(
        "SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
        Integer.class,fixture.variant().id(),fixture.warehouse()));
    assertEquals("RETURNED",jdbc.queryForObject(
        "SELECT status FROM sales WHERE id=?",String.class,sold.id()));
    var error=assertThrows(ApiException.class,
        ()->aftercare.returnSale(sold.id(),UUID.randomUUID(),
            new SaleReturnRequest(false,cash,"",
                List.of(new SaleReturnLineInput(item,1,List.of()))),actor));
    assertEquals("SALE_NOT_RETURNABLE",error.getCode());
    assertEquals(3,jdbc.queryForObject(
        "SELECT count(*) FROM sale_returns WHERE sale_id=?",Integer.class,sold.id()));
    assertEquals(0,jdbc.queryForObject("""
       SELECT coalesce(sum(l.debit-l.credit),0) FROM journal_entries j
       JOIN journal_entry_lines l ON l.entry_id=j.id
       WHERE j.source_id=? OR j.source_id IN
           (SELECT id FROM sale_returns WHERE sale_id=?)
       """,BigDecimal.class,sold.id(),sold.id()).signum());
 }

 @Test void customerCollectionReducesReceivable(){var f=qty();var c=customers.create(UUID.randomUUID(),new CustomerInput("Debtor "+UUID.randomUUID(),"","","",""),actor);var sale=sales.complete(UUID.randomUUID(),new SaleRequest(f.warehouse,c.id(),"USD",BigDecimal.ZERO,"",List.of(new SaleLineInput(f.variant.id(),1,new BigDecimal("50"),List.of())),List.of(new SalePaymentInput(cash,new BigDecimal("10"),""))),actor);assertEquals("40.0000",sale.balance());var payment=aftercare.collect(c.id(),UUID.randomUUID(),new CustomerPaymentRequest(cash,"USD",new BigDecimal("15"),"",""),actor);assertEquals("15.0000",payment.amount());assertEquals("25.0000",aftercare.balances(c.id()).stream().filter(x->x.currency().equals("USD")).findFirst().orElseThrow().balance());}

 @Test void quantityReturnRestoresStockAndPostsReversal(){var f=qty();var sale=sales.complete(UUID.randomUUID(),new SaleRequest(f.warehouse,null,"USD",BigDecimal.ZERO,"",List.of(new SaleLineInput(f.variant.id(),2,new BigDecimal("50"),List.of())),List.of(new SalePaymentInput(cash,new BigDecimal("100"),""))),actor);UUID item=jdbc.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());var ret=aftercare.returnSale(sale.id(),UUID.randomUUID(),new SaleReturnRequest(false,cash,"",List.of(new SaleReturnLineInput(item,1,List.of()))),actor);assertEquals("PARTIALLY_RETURNED",ret.status());assertEquals(3,jdbc.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,f.variant.id(),f.warehouse));UUID j=jdbc.queryForObject("SELECT id FROM journal_entries WHERE source_type='SALE_RETURN' AND source_id=?",UUID.class,ret.id());assertEquals(0,jdbc.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,j).signum());}

 @Test void creditSaleReturnMustReduceReceivableBeforeCashRefund(){var f=qty();var c=customers.create(UUID.randomUUID(),new CustomerInput("Credit return "+UUID.randomUUID(),"","","",""),actor);var sale=sales.complete(UUID.randomUUID(),new SaleRequest(f.warehouse,c.id(),"USD",BigDecimal.ZERO,"",List.of(new SaleLineInput(f.variant.id(),2,new BigDecimal("50"),List.of())),List.of(new SalePaymentInput(cash,new BigDecimal("10"),""))),actor);UUID item=jdbc.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());var error=assertThrows(ApiException.class,()->aftercare.returnSale(sale.id(),UUID.randomUUID(),new SaleReturnRequest(false,cash,"",List.of(new SaleReturnLineInput(item,1,List.of()))),actor));assertEquals("OUTSTANDING_RECEIVABLE_REQUIRES_CREDIT_RETURN",error.getCode());var ret=aftercare.returnSale(sale.id(),UUID.randomUUID(),new SaleReturnRequest(true,null,"",List.of(new SaleReturnLineInput(item,1,List.of()))),actor);assertEquals("PARTIALLY_RETURNED",ret.status());assertEquals("40.0000",aftercare.balances(c.id()).stream().filter(x->x.currency().equals("USD")).findFirst().orElseThrow().balance());}

 @Test void serializedReturnRequiresDocumentedInspectionBeforeResale(){
    var f=serial();
    UUID device=jdbc.queryForObject("SELECT id FROM inventory_serial_items WHERE variant_id=?",UUID.class,f.variant.id());
    var request=new SaleRequest(f.warehouse,null,"USD",BigDecimal.ZERO,"",
        List.of(new SaleLineInput(f.variant.id(),1,new BigDecimal("500"),List.of(device))),
        List.of(new SalePaymentInput(cash,new BigDecimal("500"),"")));
    var sale=sales.complete(UUID.randomUUID(),request,actor);
    UUID item=jdbc.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());
    var ret=aftercare.returnSale(sale.id(),UUID.randomUUID(),
        new SaleReturnRequest(false,cash,"",
            List.of(new SaleReturnLineInput(item,1,List.of(device)))),actor);
    assertEquals("RETURNED",ret.status());
    assertEquals("RETURNED_PENDING_INSPECTION",jdbc.queryForObject(
        "SELECT status FROM inventory_serial_items WHERE id=?",String.class,device));
    assertEquals(1,jdbc.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
        Integer.class,f.variant.id(),f.warehouse));
    var balance=inventory.balances(f.variant.sku(),0,25,false).items().stream()
        .filter(b->b.variantId().equals(f.variant.id()) && b.warehouseId().equals(f.warehouse))
        .findFirst().orElseThrow();
    assertEquals(0,balance.sellableQuantity());
    assertEquals(1,balance.pendingInspectionQuantity());
    var failedResale=assertThrows(ApiException.class,
        ()->sales.complete(UUID.randomUUID(),request,actor));
    assertEquals("SERIAL_NOT_AVAILABLE",failedResale.getCode());
    var badInspection=assertThrows(ApiException.class,
        ()->inventory.releaseAfterInspection(device,
            new SerialInspectionRequest(false,"لم يتم فحص الجهاز"),actor));
    assertEquals("INSPECTION_CONFIRMATION_REQUIRED",badInspection.getCode());
    inventory.releaseAfterInspection(device,
        new SerialInspectionRequest(true,"تم فحص الشاشة والبطارية والجهاز صالح للبيع"),actor);
    assertEquals("AVAILABLE",jdbc.queryForObject(
        "SELECT status FROM inventory_serial_items WHERE id=?",String.class,device));
    assertEquals(1,jdbc.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
        Integer.class,f.variant.id(),f.warehouse));
    assertEquals(1,jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE entity_type='INVENTORY_SERIAL_ITEM' AND entity_id=? AND action='SERIAL_INSPECTION_RELEASE'",
        Integer.class,device.toString()));
    var repeated=assertThrows(ApiException.class,
        ()->inventory.releaseAfterInspection(device,new SerialInspectionRequest(true,"إعادة محاولة اعتماد الجهاز"),actor));
    assertEquals("SERIAL_NOT_PENDING_INSPECTION",repeated.getCode());
    var resale=sales.complete(UUID.randomUUID(),request,actor);
    assertEquals("COMPLETED",resale.status());
    assertEquals("SOLD",jdbc.queryForObject("SELECT status FROM inventory_serial_items WHERE id=?",String.class,device));
 }
}