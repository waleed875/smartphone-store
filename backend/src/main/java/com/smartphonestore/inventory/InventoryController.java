package com.smartphonestore.inventory;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.smartphonestore.inventory.InventoryDtos.*;

@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {
    private final InventoryService service;
    private final InventoryAdjustmentService adjustmentService;
    public InventoryController(InventoryService service, InventoryAdjustmentService adjustmentService) { this.service=service; this.adjustmentService=adjustmentService; }
    private boolean cost(AuthenticatedUser user) { return user.authorities().contains("PRODUCT_VIEW_COST"); }
    @GetMapping("/summary") @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public Summary summary(@AuthenticationPrincipal AuthenticatedUser user) {return service.summary(cost(user));}
    @GetMapping("/balances") @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public Page<Balance> balances(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size,@AuthenticationPrincipal AuthenticatedUser user) {return service.balances(q,page,size,cost(user));}
    @GetMapping("/serials") @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public Page<SerialItem> serials(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size,@AuthenticationPrincipal AuthenticatedUser user) {return service.serials(q,page,size,cost(user));}
    @GetMapping("/movements") @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public Page<Movement> movements(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size,@AuthenticationPrincipal AuthenticatedUser user) {return service.movements(page,size,cost(user));}
    @PostMapping("/serials/{serialId}/release") @PreAuthorize("hasAuthority('INVENTORY_ADJUST') and hasAuthority('INVENTORY_VIEW')")
    public org.springframework.http.ResponseEntity<Void> releaseSerial(
        @PathVariable UUID serialId,@Valid @RequestBody SerialInspectionRequest request,
        @AuthenticationPrincipal AuthenticatedUser user) {
        service.releaseAfterInspection(serialId,request,user);
        return org.springframework.http.ResponseEntity.noContent().build();
    }
    @PostMapping("/opening") @PreAuthorize("hasAuthority('INVENTORY_OPENING') and hasAuthority('PRODUCT_VIEW_COST')")
    public OpeningResult open(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody OpeningRequest request,@AuthenticationPrincipal AuthenticatedUser user) {return service.open(key,request,user);}
    @PostMapping("/adjustments/in") @PreAuthorize("hasAuthority('INVENTORY_OPENING') and hasAuthority('PRODUCT_VIEW_COST')")
    public AdjustmentResult adjustIn(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody AdjustmentInRequest request,@AuthenticationPrincipal AuthenticatedUser user) {return adjustmentService.add(key,request,user);}
}
