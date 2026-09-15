package com.smartphonestore.sales;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;

@RestController
@RequestMapping("/api/v1")
public class SalesAftercareController {
    private final SalesAftercareService service;
    public SalesAftercareController(SalesAftercareService service){this.service=service;}

    @GetMapping("/sales")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public Page<SaleSummary> sales(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.sales(q,page,size);}

    @GetMapping("/sales/{id}")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public SaleDetail sale(@PathVariable UUID id){return service.detail(id);}

    @PostMapping("/sales/{id}/returns") @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SALE_RETURN') and hasAuthority('INVENTORY_VIEW')")
    public SaleReturnResult returnSale(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody SaleReturnRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.returnSale(id,key,request,actor);}

    @GetMapping("/customers/{id}/balances")
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public List<CustomerBalance> balances(@PathVariable UUID id){return service.balances(id);}

    @GetMapping("/customers/{id}/statement")
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public Page<CustomerStatementEntry> statement(@PathVariable UUID id,@RequestParam String currency,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){return service.statement(id,currency,page,size);}

    @PostMapping("/customers/{id}/payments") @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SALE_CREATE') and hasAuthority('CUSTOMER_VIEW')")
    public CustomerPaymentResult collect(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody CustomerPaymentRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.collect(id,key,request,actor);}
}
