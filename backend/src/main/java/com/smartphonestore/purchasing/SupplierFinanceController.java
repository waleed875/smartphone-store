package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;
import static com.smartphonestore.purchasing.SupplierFinanceDtos.*;

@RestController
@RequestMapping("/api/v1")
public class SupplierFinanceController {
    private final SupplierFinanceService service;
    public SupplierFinanceController(SupplierFinanceService service){this.service=service;}

    @GetMapping("/payment-methods")
    @PreAuthorize("hasAuthority('SUPPLIER_VIEW')")
    public List<PaymentMethod> methods(){return service.methods();}

    @GetMapping("/suppliers/{id}/balances")
    @PreAuthorize("hasAuthority('SUPPLIER_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public List<SupplierBalance> balances(@PathVariable UUID id){return service.balances(id);}

    @GetMapping("/suppliers/{id}/statement")
    @PreAuthorize("hasAuthority('SUPPLIER_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public Page<StatementEntry> statement(@PathVariable UUID id,@RequestParam String currency,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.statement(id,currency,page,size);}

    @PostMapping("/suppliers/{id}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CASH_MANAGE') and hasAuthority('SUPPLIER_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public PaymentResult pay(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
        @Valid @RequestBody PaymentRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.pay(id,key,request,actor);}
}
