package com.smartphonestore.finance;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AccountingDtos {
 private AccountingDtos(){}
 public record JournalLineView(String accountCode,String accountName,String debit,String credit){}
 public record JournalDetailView(UUID id,String sourceType,UUID sourceId,String debit,String credit,Instant createdAt,List<JournalLineView> lines){}
}
