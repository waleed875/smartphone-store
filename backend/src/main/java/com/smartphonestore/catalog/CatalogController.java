package com.smartphonestore.catalog;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.smartphonestore.catalog.CatalogDtos.*;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {
    private final CatalogService service;
    public CatalogController(CatalogService service) { this.service=service; }
    @GetMapping("/masters") @PreAuthorize("hasAnyAuthority('PRODUCT_VIEW','INVENTORY_VIEW')")
    public Masters masters() { return service.masters(); }
    @PostMapping("/masters/{kind}") @PreAuthorize("hasAuthority('PRODUCT_CREATE')")
    public Named createName(@PathVariable String kind,@Valid @RequestBody NameRequest req,@AuthenticationPrincipal AuthenticatedUser actor) { return service.createName(kind,req,actor); }
    @GetMapping("/products") @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    public List<Product> products() { return service.products(); }
    @PostMapping("/products") @PreAuthorize("hasAuthority('PRODUCT_CREATE')")
    public Product createProduct(@Valid @RequestBody ProductRequest req,@AuthenticationPrincipal AuthenticatedUser actor) { return service.createProduct(req,actor); }
    @PostMapping("/products/{id}/variants") @PreAuthorize("hasAuthority('PRODUCT_CREATE')")
    public Variant createVariant(@PathVariable UUID id,@Valid @RequestBody VariantRequest req,@AuthenticationPrincipal AuthenticatedUser actor) { return service.createVariant(id,req,actor); }
    @GetMapping("/variants") @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    public Page<Variant> variants(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) { return service.variants(q,page,size); }
    @GetMapping("/variants/{id}") @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    public Variant variant(@PathVariable UUID id) { return service.variant(id); }
    @PutMapping("/variants/{id}") @PreAuthorize("hasAuthority('PRODUCT_EDIT')")
    public Variant update(@PathVariable UUID id,@Valid @RequestBody VariantUpdate req,@AuthenticationPrincipal AuthenticatedUser actor) { return service.updateVariant(id,req,actor); }
    @PostMapping("/variants/{id}/barcodes") @PreAuthorize("hasAuthority('PRODUCT_EDIT')")
    public Variant barcode(@PathVariable UUID id,@Valid @RequestBody BarcodeRequest req,@AuthenticationPrincipal AuthenticatedUser actor) { return service.addBarcode(id,req,actor); }
    @GetMapping("/lookup") @PreAuthorize("hasAuthority('PRODUCT_VIEW')")
    public Variant lookup(@RequestParam String code) { return service.lookup(code); }
}
