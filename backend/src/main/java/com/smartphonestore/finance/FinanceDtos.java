package com.smartphonestore.finance;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class FinanceDtos {
 private FinanceDtos(){}
 public record OpenSessionRequest(@NotBlank @Pattern(regexp="[A-Z]{3}") String currency,@NotNull @DecimalMin("0.0000") BigDecimal openingBalance,@Size(max=1000) String notes){}
 public record CloseSessionRequest(@NotNull @DecimalMin("0.0000") BigDecimal countedBalance,@Size(max=1000) String notes){}
 public record CashSessionView(UUID id,String sessionNumber,String currency,String openingBalance,String status,String expectedBalance,String countedBalance,String variance,String openingNotes,String closingNotes,String openedBy,Instant openedAt,String closedBy,Instant closedAt){}
 public record CashAdjustmentRequest(@NotBlank @Pattern(regexp="IN|OUT") String direction,@NotNull @DecimalMin("0.0001") BigDecimal amount,@NotBlank @Size(max=500) String reason){}
 public record CashAdjustmentView(UUID id,String adjustmentNumber,UUID sessionId,String direction,String amount,String reason,Instant createdAt){}
 public record ExpenseCategoryView(UUID id,String code,String name,String accountCode,boolean active){}
 public record ExpenseRequest(@NotNull UUID categoryId,@NotNull UUID paymentMethodId,@NotBlank @Pattern(regexp="[A-Z]{3}") String currency,@NotNull @DecimalMin("0.0001") BigDecimal amount,@NotBlank @Size(max=500) String description,@Size(max=160) String reference){}
 public record ExpenseView(UUID id,String expenseNumber,String category,String paymentMethod,String currency,String amount,String description,String reference,Instant spentAt){}
 public record AccountView(String code,String name,String kind){}
 public record TrialBalanceLine(String code,String name,String kind,String totalDebit,String totalCredit,String debitBalance,String creditBalance){}
 public record JournalView(UUID id,String sourceType,UUID sourceId,String debit,String credit,LocalDate accountingDate,Instant createdAt){}
 public record LedgerLine(UUID entryId,String sourceType,UUID sourceId,String debit,String credit,String runningBalance,LocalDate accountingDate,Instant createdAt){}
}
