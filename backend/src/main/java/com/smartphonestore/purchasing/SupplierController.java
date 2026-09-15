package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.smartphonestore.purchasing.PurchasingDtos.*;

@RestController
@RequestMapping("/api/v1/suppliers")
public class SupplierController {
    private final SupplierService service;
    public SupplierController(SupplierService service) { this.service=service; }
    @GetMapping @PreAuthorize("hasAuthority('SUPPLIER_VIEW')")
    public Page<Supplier> list(@RequestParam(defaultValue="") String q,@RequestParam(required=false) Boolean active,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) { return service.list(q,active,page,size); }
    @GetMapping("/{id}") @PreAuthorize("hasAuthority('SUPPLIER_VIEW')")
    public Supplier get(@PathVariable UUID id) { return service.get(id); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    public Supplier create(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody SupplierInput r,
        @AuthenticationPrincipal AuthenticatedUser actor) { return service.create(key,r,actor); }
    @PutMapping("/{id}") @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    public Supplier update(@PathVariable UUID id,@Valid @RequestBody SupplierUpdate r,
        @AuthenticationPrincipal AuthenticatedUser actor) { return service.update(id,r,actor); }
}
