package com.smartphonestore.warranty;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

import static com.smartphonestore.warranty.WarrantyDtos.*;

@RestController
@RequestMapping("/api/v1/warranty")
public class WarrantyController {
    private final WarrantyService service;
    public WarrantyController(WarrantyService service) { this.service=service; }

    @GetMapping("/eligible")
    @PreAuthorize("hasAuthority('WARRANTY_VIEW')")
    public List<EligibleUnit> eligible(@RequestParam(defaultValue="") String q) { return service.eligible(q); }

    @GetMapping("/cases")
    @PreAuthorize("hasAuthority('WARRANTY_VIEW')")
    public Page<CaseSummary> cases(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) { return service.cases(q,status,page,size); }

    @GetMapping("/cases/{id}")
    @PreAuthorize("hasAuthority('WARRANTY_VIEW')")
    public CaseDetail detail(@PathVariable UUID id) { return service.detail(id); }

    @PostMapping("/cases")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('WARRANTY_MANAGE')")
    public CaseDetail create(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody CreateCase input,@AuthenticationPrincipal AuthenticatedUser actor) { return service.create(key,input,actor); }

    @PostMapping("/cases/{id}/transition")
    @PreAuthorize("hasAuthority('WARRANTY_MANAGE')")
    public CaseDetail transition(@PathVariable UUID id,@Valid @RequestBody TransitionCase input,@AuthenticationPrincipal AuthenticatedUser actor) { return service.transition(id,input,actor); }
}
