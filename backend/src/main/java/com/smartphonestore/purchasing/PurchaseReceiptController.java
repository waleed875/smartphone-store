package com.smartphonestore.purchasing;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.smartphonestore.purchasing.PurchaseReceiptDtos.*;

@RestController
@RequestMapping("/api/v1/purchase-drafts")
public class PurchaseReceiptController {
    private final PurchaseReceiptService service;
    private final PurchaseReceiptQueryService query;
    public PurchaseReceiptController(PurchaseReceiptService service,PurchaseReceiptQueryService query){this.service=service;this.query=query;}
    @PostMapping("/{id}/receive")
    @PreAuthorize("hasAuthority('PURCHASE_APPROVE') and hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public ReceiptResult receive(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody ReceiveRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.receive(id,key,request,actor);}
    @GetMapping("/{id}/receipt")
    @PreAuthorize("hasAuthority('PURCHASE_VIEW') and hasAuthority('PRODUCT_VIEW_COST')")
    public ReceiptDetail receipt(@PathVariable UUID id){return query.byDraft(id);}
}
