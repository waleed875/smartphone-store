package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.smartphonestore.purchasing.PurchaseReturnDtos.*;

@RestController
@RequestMapping("/api/v1/purchase-receipts")
public class PurchaseReturnController {
    private final PurchaseReturnService service;
    public PurchaseReturnController(PurchaseReturnService service){this.service=service;}

    @PostMapping("/{receiptId}/returns")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PURCHASE_APPROVE') and hasAuthority('INVENTORY_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public ReturnResult create(@PathVariable UUID receiptId,@RequestHeader("Idempotency-Key") UUID key,
        @Valid @RequestBody ReturnRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.create(receiptId,key,request,actor);}
}
