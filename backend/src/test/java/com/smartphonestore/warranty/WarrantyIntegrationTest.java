package com.smartphonestore.warranty;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.sales.SaleService;
import com.smartphonestore.sales.SalesAftercareService;
import com.smartphonestore.user.UserRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static com.smartphonestore.catalog.CatalogDtos.*;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;
import static com.smartphonestore.warranty.WarrantyDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class WarrantyIntegrationTest {
    @DynamicPropertySource static void db(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));}
    @Autowired CatalogService catalog; @Autowired com.smartphonestore.inventory.InventoryService inventory; @Autowired SaleService sales; @Autowired SalesAftercareService aftercare; @Autowired WarrantyService warranty; @Autowired UserRepository users; @Autowired JdbcTemplate jdbc;
    AuthenticatedUser actor; UUID cash;
    @BeforeEach void setup(){var u=users.findAll().stream().findFirst().orElseThrow();actor=new AuthenticatedUser(u.getId(),u.getUsername(),u.getDisplayName(),Set.of());cash=jdbc.queryForObject("SELECT id FROM payment_methods WHERE code='CASH'",UUID.class);}
    record Fixture(Variant variant,UUID warehouse,UUID serial){}
    static String imei(){String base="35"+String.format("%012d",ThreadLocalRandom.current().nextLong(1_000_000_000_000L));int sum=0;for(int i=0;i<14;i++){int n=base.charAt(i)-'0';if(i%2==1){n*=2;if(n>9)n-=9;}sum+=n;}return base+(10-sum%10)%10;}
    Fixture phone(int warrantyDays){String t=UUID.randomUUID().toString();var w=catalog.createName("warehouses",new NameRequest("Warranty "+t),actor);var p=catalog.createProduct(new ProductRequest("Phone "+t,null,null,Tracking.SERIALIZED),actor);var v=catalog.createVariant(p.id(),new VariantRequest("Default",t,new BigDecimal("500"),new BigDecimal("100"),0,warrantyDays),actor);inventory.open(UUID.randomUUID(),new OpeningRequest(v.id(),w.id(),1,null,"Opening",List.of(new SerialInput(imei(),null,"SN"+t.substring(0,8).toUpperCase(),new BigDecimal("250")))),actor);UUID serial=jdbc.queryForObject("SELECT id FROM inventory_serial_items WHERE variant_id=?",UUID.class,v.id());return new Fixture(v,w.id(),serial);}
    record Sold(Fixture fixture,SaleResult sale,UUID saleItem){}
    Sold sell(int warrantyDays){Fixture f=phone(warrantyDays);var sale=sales.complete(UUID.randomUUID(),new SaleRequest(f.warehouse(),null,"USD",BigDecimal.ZERO,"",List.of(new SaleLineInput(f.variant().id(),1,new BigDecimal("500"),List.of(f.serial()))),List.of(new SalePaymentInput(cash,new BigDecimal("500"),""))),actor);UUID item=jdbc.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());return new Sold(f,sale,item);}

    @Test void saleSnapshotsWarrantyAndSerializedCaseIsIdempotent(){Sold x=sell(365);LocalDate until=jdbc.queryForObject("SELECT warranty_until FROM sale_items WHERE id=?",LocalDate.class,x.saleItem());assertNotNull(until);assertFalse(until.isBefore(LocalDate.now().plusDays(360)));var eligible=warranty.eligible(x.sale().documentNumber());assertTrue(eligible.stream().anyMatch(e->x.fixture().serial().equals(e.serialItemId())&&e.underWarranty()));UUID key=UUID.randomUUID();var input=new CreateCase(x.saleItem(),x.fixture().serial(),CaseType.WARRANTY,1,"الشاشة لا تعمل","الجهاز سليم ظاهريًا","عميل نقدي","+41790000000",null);var first=warranty.create(key,input,actor);var again=warranty.create(key,input,actor);assertEquals(first.summary().id(),again.summary().id());assertEquals("OPEN",first.summary().status());assertEquals(1,first.events().size());}

    @Test void warrantyWithoutConfiguredCoverageIsRejectedButPaidServiceAllowed(){Sold x=sell(0);var in=new CreateCase(x.saleItem(),x.fixture().serial(),CaseType.WARRANTY,1,"عطل","","عميل","+41790000000",null);ApiException ex=assertThrows(ApiException.class,()->warranty.create(UUID.randomUUID(),in,actor));assertEquals("WARRANTY_EXPIRED_OR_NOT_CONFIGURED",ex.getCode());var service=warranty.create(UUID.randomUUID(),new CreateCase(x.saleItem(),x.fixture().serial(),CaseType.SERVICE,1,"صيانة مدفوعة","","عميل","+41790000000",null),actor);assertEquals("SERVICE",service.summary().type());}

    @Test void returnedDeviceCannotOpenCase(){Sold x=sell(365);aftercare.returnSale(x.sale().id(),UUID.randomUUID(),new SaleReturnRequest(false,cash,"",List.of(new SaleReturnLineInput(x.saleItem(),1,List.of(x.fixture().serial())))),actor);ApiException ex=assertThrows(ApiException.class,()->warranty.create(UUID.randomUUID(),new CreateCase(x.saleItem(),x.fixture().serial(),CaseType.WARRANTY,1,"عطل","","عميل","+41790000000",null),actor));assertEquals("SALE_NOT_SERVICEABLE",ex.getCode());}

    @Test void transitionUsesOptimisticVersionAndTerminalCaseCannotChange(){Sold x=sell(365);var c=warranty.create(UUID.randomUUID(),new CreateCase(x.saleItem(),x.fixture().serial(),CaseType.WARRANTY,1,"عطل","","عميل","+41790000000",null),actor);var diagnosing=warranty.transition(c.summary().id(),new TransitionCase(c.summary().version(),CaseStatus.DIAGNOSING,"فحص اللوحة",null,"بدأ الفحص",null),actor);assertEquals("DIAGNOSING",diagnosing.summary().status());ApiException stale=assertThrows(ApiException.class,()->warranty.transition(c.summary().id(),new TransitionCase(c.summary().version(),CaseStatus.READY,null,null,"",null),actor));assertEquals("STALE_VERSION",stale.getCode());var closed=warranty.transition(c.summary().id(),new TransitionCase(diagnosing.summary().version(),CaseStatus.CLOSED,null,"تم الإصلاح", "تسليم العميل",null),actor);assertEquals("CLOSED",closed.summary().status());assertNotNull(closed.closedAt());ApiException terminal=assertThrows(ApiException.class,()->warranty.transition(c.summary().id(),new TransitionCase(closed.summary().version(),CaseStatus.DIAGNOSING,null,null,"",null),actor));assertEquals("WARRANTY_CASE_CLOSED",terminal.getCode());}
}
