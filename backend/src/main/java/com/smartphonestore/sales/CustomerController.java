package com.smartphonestore.sales;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import static com.smartphonestore.sales.CustomerDtos.*;

@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {
    private final CustomerService service;
    public CustomerController(CustomerService service){this.service=service;}
    @GetMapping @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public Page<Customer> list(@RequestParam(defaultValue="") String q,@RequestParam(required=false) Boolean active,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.list(q,active,page,size);}
    @GetMapping("/{id}") @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public Customer get(@PathVariable UUID id){return service.get(id);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    public Customer create(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody CustomerInput request,@AuthenticationPrincipal AuthenticatedUser actor){return service.create(key,request,actor);}
    @PutMapping("/{id}") @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    public Customer update(@PathVariable UUID id,@Valid @RequestBody CustomerUpdate request,@AuthenticationPrincipal AuthenticatedUser actor){return service.update(id,request,actor);}
}
