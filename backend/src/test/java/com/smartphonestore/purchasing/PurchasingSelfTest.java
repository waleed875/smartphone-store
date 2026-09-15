package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import com.smartphonestore.common.ApiException;
import jakarta.validation.Validation;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static com.smartphonestore.purchasing.PurchasingDtos.*;

/** Runs without a database. Real Bean Validation and Spring method-security proxies are used.
 * Test service doubles below do NOT exercise SQL, HTTP routing or transaction behavior.
 */
public final class PurchasingSelfTest {
    private static int count;
    private static void check(boolean ok) { if (!ok) throw new AssertionError("Check "+(count+1)); count++; }
    private static void rejects(Class<? extends Throwable> type,Runnable action) {
        try { action.run(); } catch (Throwable error) { check(type.isInstance(error)); return; }
        throw new AssertionError("Expected "+type.getSimpleName());
    }
    private static BigDecimal n(String s) { return new BigDecimal(s); }
    private static PurchaseMath.Totals calc(int quantity,String cost,String discount) {
        return PurchaseMath.calculate(List.of(new PurchaseMath.Line(quantity,n(cost))),n(discount));
    }
    public static void main(String[] args) {
        count=0;
        check(calc(3,"0.1","0").total().compareTo(n("0.3"))==0);
        check(calc(3,"12.3456","0.0001").total().compareTo(n("37.0367"))==0);
        check(calc(1,"10","10").total().signum()==0);
        check(calc(1000000,"0.0001","0").total().compareTo(n("100"))==0);
        check(PurchaseMath.money(n("99999999999999.9999"),false).precision()==18);
        rejects(IllegalArgumentException.class,()->calc(0,"1","0"));
        rejects(IllegalArgumentException.class,()->calc(1000001,"1","0"));
        rejects(IllegalArgumentException.class,()->calc(1,"0","0"));
        rejects(IllegalArgumentException.class,()->calc(1,"-1","0"));
        rejects(IllegalArgumentException.class,()->calc(1,"0.00001","0"));
        rejects(IllegalArgumentException.class,()->calc(1,"10","10.0001"));
        rejects(IllegalArgumentException.class,()->calc(1,"10","-1"));
        rejects(IllegalArgumentException.class,()->calc(2,"99999999999999.9999","0"));
        rejects(IllegalArgumentException.class,()->PurchaseMath.calculate(List.of(),BigDecimal.ZERO));
        rejects(IllegalArgumentException.class,()->PurchaseMath.calculate(Collections.nCopies(101,new PurchaseMath.Line(1,BigDecimal.ONE)),BigDecimal.ZERO));
        check(PurchaseMath.calculate(Collections.nCopies(100,new PurchaseMath.Line(1,BigDecimal.ONE)),BigDecimal.ZERO).total().compareTo(n("100"))==0);
        check(PurchasingSupport.phone(" +41 (79) 123-45-67 ").equals("+41791234567"));
        check(PurchasingSupport.phone("٠٩٩١٢٣٤٥٦٧").equals("0991234567"));
        check(PurchasingSupport.phone(null).isEmpty());
        rejects(ApiException.class,()->PurchasingSupport.phone("123"));
        rejects(ApiException.class,()->PurchasingSupport.phone("12xyz789"));
        check(!PurchasingSupport.fingerprint("ab","c").equals(PurchasingSupport.fingerprint("a","bc")));
        check(!PurchasingSupport.fingerprint("a:1","b").equals(PurchasingSupport.fingerprint("a","1:b")));
        check(PurchasingSupport.fingerprint("same","").equals(PurchasingSupport.fingerprint("same","")));
        rejects(ApiException.class,()->PurchasingSupport.page("",-1,25));
        rejects(ApiException.class,()->PurchasingSupport.page("",0,101));
        rejects(ApiException.class,()->PurchasingSupport.page("a".repeat(161),0,25));
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var validator=factory.getValidator();
            check(validator.validate(new SupplierInput("Supplier",null,null,"",null,null)).isEmpty());
            check(!validator.validate(new SupplierInput(" ",null,null,"not-an-email",null,null)).isEmpty());
            var good=new DraftInput(UUID.randomUUID(),"",UUID.randomUUID(),LocalDate.of(2026,9,15),"USD",BigDecimal.ZERO,"",
                List.of(new DraftLineInput(UUID.randomUUID(),1,n("3.12"))));
            check(validator.validate(good).isEmpty());
            var bad=new DraftInput(good.supplierId(),"",good.warehouseId(),good.documentDate(),"USD",BigDecimal.ZERO,"",
                List.of(new DraftLineInput(good.lines().getFirst().variantId(),0,n("0.00001"))));
            check(!validator.validate(new DraftUpdate(bad,0)).isEmpty());
            check(!validator.validate(new CancelInput(0,"  ")).isEmpty());
        }
        try(var context=new AnnotationConfigApplicationContext(Guards.class)) {
            var drafts=context.getBean(PurchaseDraftController.class);
            var suppliers=context.getBean(SupplierController.class);
            SecurityContextHolder.clearContext();
            rejects(AuthenticationCredentialsNotFoundException.class,()->drafts.list("","",0,25));
            authenticate("PRODUCT_VIEW");
            rejects(AccessDeniedException.class,()->suppliers.list("",null,0,25));
            rejects(AccessDeniedException.class,()->drafts.list("","",0,25));
            authenticate("PURCHASE_VIEW");
            rejects(AccessDeniedException.class,()->drafts.list("","",0,25));
            authenticate("PRODUCT_VIEW_COST");
            rejects(AccessDeniedException.class,()->drafts.list("","",0,25));
            authenticate("PURCHASE_VIEW","PRODUCT_VIEW_COST");
            check(drafts.list("","",0,25).total()==0);
            rejects(AccessDeniedException.class,()->drafts.create(UUID.randomUUID(),null,null));
            rejects(AccessDeniedException.class,()->drafts.update(UUID.randomUUID(),null,null));
            rejects(AccessDeniedException.class,()->drafts.cancel(UUID.randomUUID(),null,null));
            authenticate("PURCHASE_VIEW","PRODUCT_VIEW_COST","PURCHASE_CREATE");
            check(drafts.create(UUID.randomUUID(),null,null)==null);
            authenticate("SUPPLIER_VIEW");
            check(suppliers.list("",null,0,25).total()==0);
            rejects(AccessDeniedException.class,()->suppliers.create(UUID.randomUUID(),null,null));
            authenticate("SUPPLIER_MANAGE");
            check(suppliers.create(UUID.randomUUID(),null,null)==null);
        } finally { SecurityContextHolder.clearContext(); }
        System.out.println("PASS: "+count+" purchasing arithmetic, validation and method-security checks.");
    }
    private static void authenticate(String... permissions) {
        var principal=new AuthenticatedUser(UUID.randomUUID(),"test","Test",Set.of(permissions));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,"not-a-password",
            Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
    }
    @EnableMethodSecurity
    public static class Guards {
        @Bean public SupplierController suppliers() {
            return new SupplierController(new SupplierService(null,null,null) {
                @Override public Page<Supplier> list(String q,Boolean active,int page,int size){return new Page<>(List.of(),0,page,size);}
                @Override public Supplier create(UUID key,SupplierInput r,AuthenticatedUser actor){return null;}
            });
        }
        @Bean public PurchaseDraftController drafts() {
            return new PurchaseDraftController(new PurchaseDraftService(null,null,null) {
                @Override public Page<DraftHeader> list(String q,String status,int page,int size){return new Page<>(List.of(),0,page,size);}
                @Override public Draft create(UUID key,DraftInput r,AuthenticatedUser actor){return null;}
            });
        }
    }
}
