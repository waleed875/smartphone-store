package com.smartphonestore.purchasing;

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
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.smartphonestore.purchasing.PurchasingDtos.*;
import static com.smartphonestore.purchasing.PurchaseReceiptDtos.*;
import static com.smartphonestore.purchasing.SupplierFinanceDtos.*;
import static com.smartphonestore.purchasing.PurchaseReturnDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SupplierFinanceReturnIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
        r.add("app.bootstrap.admin-username",()->"integration-owner");
        r.add("app.bootstrap.admin-password",()->"test-only-"+UUID.randomUUID());
    }
    @Autowired SupplierService suppliers; @Autowired PurchaseDraftService drafts; @Autowired PurchaseReceiptService receipts;
    @Autowired SupplierFinanceService finance; @Autowired PurchaseReturnService returns; @Autowired CatalogService catalog;
    @Autowired JdbcTemplate db;
    AuthenticatedUser actor;
    @BeforeEach void actor(){UUID preferredId=UUID.nameUUIDFromBytes("integration-owner".getBytes(StandardCharsets.UTF_8));db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true) ON CONFLICT (username) DO NOTHING",preferredId,"integration-owner","Integration Owner","test-only");UUID userId=db.queryForObject("SELECT id FROM app_users WHERE username='integration-owner'",UUID.class);actor=new AuthenticatedUser(userId,"integration-owner","Integration Owner",Set.of());}
    record Fixture(PurchasingDtos.Supplier supplier,Variant variant,UUID warehouse){}
    record Received(Fixture fixture,ReceiptResult receipt,UUID line){}
    Fixture fixture(Tracking tracking){String tag=UUID.randomUUID().toString();
        var supplier=suppliers.create(UUID.randomUUID(),new SupplierInput("Supplier "+tag,"","+41791234567","","",""),actor);
        var wh=catalog.createName("warehouses",new NameRequest("Warehouse "+tag),actor);
        var product=catalog.createProduct(new ProductRequest("Product "+tag,null,null,tracking),actor);
        var variant=catalog.createVariant(product.id(),new VariantRequest("Default",tag,new BigDecimal("200"),BigDecimal.ZERO,1),actor);
        return new Fixture(supplier,variant,wh.id());}
    DraftInput draft(Fixture f,int qty,BigDecimal cost){return new DraftInput(f.supplier.id(),"",f.warehouse,LocalDate.of(2026,9,15),"USD",BigDecimal.ZERO,"",
        List.of(new DraftLineInput(f.variant.id(),qty,cost)));}
    Received quantity(int qty,BigDecimal cost){var f=fixture(Tracking.QUANTITY);var d=drafts.create(UUID.randomUUID(),draft(f,qty,cost),actor);var r=receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of()),actor);
        UUID line=db.queryForObject("SELECT id FROM purchase_receipt_lines WHERE receipt_id=?",UUID.class,r.id());return new Received(f,r,line);}
    static String imei(){String base="35"+String.format("%012d",ThreadLocalRandom.current().nextLong(1_000_000_000_000L));int sum=0;for(int i=0;i<14;i++){int n=base.charAt(i)-'0';if(i%2==1){n*=2;if(n>9)n-=9;}sum+=n;}return base+(10-sum%10)%10;}
    Received serialized(int qty){var f=fixture(Tracking.SERIALIZED);var d=drafts.create(UUID.randomUUID(),draft(f,qty,new BigDecimal("100")),actor);var units=new ArrayList<SerialUnit>();for(int i=0;i<qty;i++)units.add(new SerialUnit(imei(),null,"SN"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase()));
        var r=receipts.receive(d.header().id(),UUID.randomUUID(),new ReceiveRequest(0,List.of(new SerialLine(f.variant.id(),units))),actor);UUID line=db.queryForObject("SELECT id FROM purchase_receipt_lines WHERE receipt_id=?",UUID.class,r.id());return new Received(f,r,line);}
    BigDecimal balance(UUID supplier){return db.queryForObject("SELECT coalesce(sum(credit-debit),0) FROM supplier_ledger_entries WHERE supplier_id=? AND currency='USD'",BigDecimal.class,supplier);}

    @Test void supplierPaymentReducesPayableAndPostsBalancedJournal(){var x=quantity(4,new BigDecimal("25"));var method=finance.methods().stream().filter(m->m.code().equals("CASH")).findFirst().orElseThrow();UUID key=UUID.randomUUID();
        var request=new PaymentRequest(method.id(),"USD",new BigDecimal("40"),"REF","Part payment");var a=finance.pay(x.fixture.supplier.id(),key,request,actor);var b=finance.pay(x.fixture.supplier.id(),key,request,actor);
        assertEquals(a.id(),b.id());assertEquals(0,new BigDecimal("60.0000").compareTo(balance(x.fixture.supplier.id())));
        UUID journal=db.queryForObject("SELECT id FROM journal_entries WHERE source_type='SUPPLIER_PAYMENT' AND source_id=?",UUID.class,a.id());
        assertEquals(0,db.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,journal).signum());}

    @Test void supplierPaymentCannotExceedOutstanding(){var x=quantity(2,new BigDecimal("10"));var method=finance.methods().getFirst();var e=assertThrows(ApiException.class,()->finance.pay(x.fixture.supplier.id(),UUID.randomUUID(),new PaymentRequest(method.id(),"USD",new BigDecimal("21"),"",""),actor));assertEquals("PAYMENT_EXCEEDS_BALANCE",e.getCode());}

    @Test void quantityReturnReducesStockPayableAndPostsReversal(){var x=quantity(4,new BigDecimal("25"));var result=returns.create(x.receipt.id(),UUID.randomUUID(),new ReturnRequest("Two pieces",List.of(new ReturnLineInput(x.line,2,List.of()))),actor);
        assertEquals("POSTED",result.status());assertEquals(2,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,x.fixture.variant.id(),x.fixture.warehouse));
        assertEquals(0,new BigDecimal("50.0000").compareTo(balance(x.fixture.supplier.id())));
        UUID journal=db.queryForObject("SELECT id FROM journal_entries WHERE source_type='PURCHASE_RETURN' AND source_id=?",UUID.class,result.id());assertEquals(0,db.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,journal).signum());}

    @Test void returnCannotExceedOriginalReceipt(){var x=quantity(2,new BigDecimal("10"));returns.create(x.receipt.id(),UUID.randomUUID(),new ReturnRequest("first",List.of(new ReturnLineInput(x.line,1,List.of()))),actor);
        var e=assertThrows(ApiException.class,()->returns.create(x.receipt.id(),UUID.randomUUID(),new ReturnRequest("too much",List.of(new ReturnLineInput(x.line,2,List.of()))),actor));assertEquals("RETURN_EXCEEDS_RECEIPT",e.getCode());}

    @Test void serializedReturnUsesExactReceivedDevice(){var x=serialized(2);var serials=db.queryForList("SELECT id FROM inventory_serial_items WHERE purchase_receipt_line_id=? ORDER BY id",UUID.class,x.line);UUID chosen=serials.getFirst();
        returns.create(x.receipt.id(),UUID.randomUUID(),new ReturnRequest("device return",List.of(new ReturnLineInput(x.line,1,List.of(chosen)))),actor);
        assertEquals("RETURNED_TO_SUPPLIER",db.queryForObject("SELECT status FROM inventory_serial_items WHERE id=?",String.class,chosen));
        assertEquals(1,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,x.fixture.variant.id(),x.fixture.warehouse));
        assertEquals("SERIAL_NOT_RETURNABLE",assertThrows(ApiException.class,()->returns.create(x.receipt.id(),UUID.randomUUID(),new ReturnRequest("again",List.of(new ReturnLineInput(x.line,1,List.of(chosen)))),actor)).getCode());}

    @Test void serialFromAnotherReceiptIsRejectedWithoutMutation(){var a=serialized(1);var b=serialized(1);UUID foreign=db.queryForObject("SELECT id FROM inventory_serial_items WHERE purchase_receipt_line_id=?",UUID.class,b.line);
        var e=assertThrows(ApiException.class,()->returns.create(a.receipt.id(),UUID.randomUUID(),new ReturnRequest("wrong",List.of(new ReturnLineInput(a.line,1,List.of(foreign)))),actor));assertEquals("SERIAL_NOT_FROM_RECEIPT",e.getCode());
        assertEquals(1,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",Integer.class,a.fixture.variant.id(),a.fixture.warehouse));}

    @Test void statementRunningBalanceMatchesLedger(){var x=quantity(3,new BigDecimal("20"));var method=finance.methods().getFirst();finance.pay(x.fixture.supplier.id(),UUID.randomUUID(),new PaymentRequest(method.id(),"USD",new BigDecimal("10"),"",""),actor);
        var page=finance.statement(x.fixture.supplier.id(),"USD",0,25);assertEquals(2,page.total());assertEquals("60.0000",page.items().getFirst().balance());assertEquals("50.0000",page.items().getLast().balance());}
}
