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
@RequestMapping("/api/v1/purchase-drafts")
public class PurchaseDraftController {
    private final PurchaseDraftService service;
    public PurchaseDraftController(PurchaseDraftService service) { this.service=service; }
    @GetMapping @PreAuthorize("hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public Page<DraftHeader> list(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) { return service.list(q,status,page,size); }
    @GetMapping("/{id}") @PreAuthorize("hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public Draft get(@PathVariable UUID id) { return service.get(id); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PURCHASE_CREATE') and hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public Draft create(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody DraftInput r,
        @AuthenticationPrincipal AuthenticatedUser actor) { return service.create(key,r,actor); }
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PURCHASE_CREATE') and hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public Draft update(@PathVariable UUID id,@Valid @RequestBody DraftUpdate r,
        @AuthenticationPrincipal AuthenticatedUser actor) { return service.update(id,r,actor); }
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('PURCHASE_CREATE') and hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public Draft cancel(@PathVariable UUID id,@Valid @RequestBody CancelInput r,
        @AuthenticationPrincipal AuthenticatedUser actor) { return service.cancel(id,r,actor); }
}
