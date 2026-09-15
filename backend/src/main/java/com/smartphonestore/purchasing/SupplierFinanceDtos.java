package com.smartphonestore.purchasing;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class SupplierFinanceDtos {
    private SupplierFinanceDtos() {}
    public record PaymentMethod(UUID id,String code,String name,String accountCode) {}
    public record SupplierBalance(String currency,String balance) {}
    public record StatementEntry(UUID id,String sourceType,UUID sourceId,String debit,String credit,String currency,Instant createdAt,String balance) {}
    public record PaymentRequest(@NotNull UUID paymentMethodId,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String currency,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4) BigDecimal amount,
        @Size(max=160) String reference,@Size(max=1000) String notes) {}
    public record PaymentResult(UUID id,String paymentNumber,UUID supplierId,String currency,String amount,String paymentMethod,Instant paidAt) {}
}
