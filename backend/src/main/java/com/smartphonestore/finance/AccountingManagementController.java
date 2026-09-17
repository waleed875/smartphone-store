package com.smartphonestore.finance;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

import static com.smartphonestore.finance.AccountingManagementDtos.*;

@RestController
@RequestMapping("/api/v1/accounting")
public class AccountingManagementController {
 private final AccountingManagementService service;
 public AccountingManagementController(AccountingManagementService service){this.service=service;}

 @GetMapping("/managed-accounts")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public List<ManagedAccountView> accounts(){return service.accounts();}

 @PostMapping("/managed-accounts") @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAuthority('ACCOUNTING_MANAGE')")
 public ManagedAccountView createAccount(@Valid @RequestBody AccountCreateRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.createAccount(request,actor);}

 @PutMapping("/managed-accounts/{code}/status")
 @PreAuthorize("hasAuthority('ACCOUNTING_MANAGE')")
 public ManagedAccountView accountStatus(@PathVariable String code,@Valid @RequestBody AccountStatusRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.status(code,request,actor);}

 @GetMapping("/periods")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public List<FiscalPeriodView> periods(){return service.periods();}

 @PostMapping("/periods") @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAuthority('ACCOUNTING_MANAGE')")
 public FiscalPeriodView createPeriod(@Valid @RequestBody FiscalPeriodCreateRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.createPeriod(request,actor);}

 @PostMapping("/periods/{id}/close")
 @PreAuthorize("hasAuthority('ACCOUNTING_MANAGE')")
 public FiscalPeriodView closePeriod(@PathVariable UUID id,@AuthenticationPrincipal AuthenticatedUser actor){return service.closePeriod(id,actor);}

 @PostMapping("/manual-journals") @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAuthority('ACCOUNTING_POST')")
 public ManualJournalView manualJournal(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody ManualJournalRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.createManual(key,request,actor);}
}
