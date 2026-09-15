package com.smartphonestore.sales;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.smartphonestore.sales.SaleDtos.*;

@RestController
@RequestMapping("/api/v1/sales")
public class SaleController {
    private final SaleService service;
    public SaleController(SaleService service){this.service=service;}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SALE_CREATE') and hasAuthority('PRODUCT_VIEW') and hasAuthority('INVENTORY_VIEW')")
    public SaleResult complete(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody SaleRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.complete(key,request,actor);}
}
