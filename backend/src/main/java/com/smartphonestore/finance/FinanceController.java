package com.smartphonestore.finance;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.*;
import static com.smartphonestore.finance.FinanceDtos.*;

@RestController
@RequestMapping("/api/v1")
public class FinanceController {
 private final FinanceService service; private final CashCloseService closeService; private final AccountingQueryService accounting;
 public FinanceController(FinanceService service,CashCloseService closeService,AccountingQueryService accounting){this.service=service;this.closeService=closeService;this.accounting=accounting;}

 @GetMapping("/finance/expense-categories")
 @PreAuthorize("hasAuthority('EXPENSE_CREATE') or hasAuthority('ACCOUNTING_VIEW')")
 public List<ExpenseCategoryView> expenseCategories(){return service.expenseCategories();}

 @GetMapping("/finance/expenses")
 @PreAuthorize("hasAuthority('EXPENSE_CREATE') or hasAuthority('ACCOUNTING_VIEW')")
 public Page<ExpenseView> expenses(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.expenses(page,size);}

 @PostMapping("/finance/expenses") @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAuthority('EXPENSE_CREATE')")
 public ExpenseView expense(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody ExpenseRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.createExpense(key,request,actor);}

 @GetMapping("/finance/cash-sessions")
 @PreAuthorize("hasAuthority('CASH_SESSION') or hasAuthority('CASH_MANAGE')")
 public Page<CashSessionView> sessions(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.sessions(page,size);}

 @GetMapping("/finance/cash-sessions/open")
 @PreAuthorize("hasAuthority('CASH_SESSION') or hasAuthority('CASH_MANAGE')")
 public ResponseEntity<CashSessionView> openSession(@RequestParam String currency){var session=service.openSession(currency);return session==null?ResponseEntity.noContent().build():ResponseEntity.ok(session);}

 @PostMapping("/finance/cash-sessions/open") @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAuthority('CASH_SESSION')")
 public CashSessionView open(@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody OpenSessionRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.open(key,request,actor);}

 @PostMapping("/finance/cash-sessions/{id}/close")
 @PreAuthorize("hasAuthority('CASH_SESSION')")
 public CashSessionView close(@PathVariable UUID id,@Valid @RequestBody CloseSessionRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return closeService.close(id,request,actor);}

 @PostMapping("/finance/cash-sessions/{id}/adjustments") @ResponseStatus(HttpStatus.CREATED)
 @PreAuthorize("hasAuthority('CASH_MANAGE')")
 public CashAdjustmentView adjust(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody CashAdjustmentRequest request,@AuthenticationPrincipal AuthenticatedUser actor){return service.adjust(id,key,request,actor);}

 @GetMapping("/accounting/accounts")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public List<AccountView> accounts(){return service.accounts();}

 @GetMapping("/accounting/trial-balance")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public List<TrialBalanceLine> trialBalance(){return service.trialBalance();}

 @GetMapping("/accounting/journals")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public Page<JournalView> journals(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size,@RequestParam(required=false) String sourceType,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to){return accounting.journals(page,size,sourceType,from,to);}

 @GetMapping("/accounting/journals/{id}")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public JournalDetailView journal(@PathVariable UUID id){return accounting.journal(id);}

 @GetMapping("/accounting/ledger/{code}")
 @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
 public Page<LedgerLine> ledger(@PathVariable String code,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="100") int size){return service.ledger(code,page,size);}
}
