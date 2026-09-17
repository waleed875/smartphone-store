package com.smartphonestore.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class AccountingManagementDtos {
 private AccountingManagementDtos(){}
 public record AccountCreateRequest(@NotBlank @Pattern(regexp="^[0-9A-Z._-]{2,20}$") String code,@NotBlank @Size(max=160) String name,@NotBlank @Pattern(regexp="ASSET|LIABILITY|EQUITY|REVENUE|EXPENSE") String kind){}
 public record AccountStatusRequest(boolean active){}
 public record ManagedAccountView(String code,String name,String kind,boolean active,boolean systemAccount){}
 public record FiscalPeriodCreateRequest(@NotBlank @Size(max=120) String name,@NotNull LocalDate startDate,@NotNull LocalDate endDate){}
 public record FiscalPeriodView(UUID id,String name,LocalDate startDate,LocalDate endDate,String status,Instant createdAt,Instant closedAt){}
 public record ManualJournalLineRequest(@NotBlank String accountCode,@NotNull @DecimalMin("0.0000") String debit,@NotNull @DecimalMin("0.0000") String credit){}
 public record ManualJournalRequest(@NotNull LocalDate entryDate,@NotBlank @Size(max=500) String description,@NotEmpty @Size(min=2,max=100) List<@Valid ManualJournalLineRequest> lines){}
 public record ManualJournalView(UUID id,String documentNumber,UUID entryId,LocalDate entryDate,String description,Instant createdAt){}
}
