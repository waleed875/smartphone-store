package com.smartphonestore.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class SaleDtos {
    private SaleDtos() {}
    public record SaleLineInput(@NotNull UUID variantId,@Min(1) @Max(1000000) int quantity,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4) BigDecimal unitPrice,
        @NotNull @Size(max=500) List<@NotNull UUID> serialItemIds) {}
    public record SalePaymentInput(@NotNull UUID paymentMethodId,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4) BigDecimal amount,
        @Size(max=160) String reference) {}
    public record SaleRequest(@NotNull UUID warehouseId,UUID customerId,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String currency,
        @NotNull @DecimalMin("0") @Digits(integer=14,fraction=4) BigDecimal discount,
        @Size(max=1000) String notes,
        @NotNull @Size(min=1,max=100) List<@NotNull @Valid SaleLineInput> lines,
        @NotNull @Size(max=20) List<@NotNull @Valid SalePaymentInput> payments) {}
    public record SaleResult(UUID id,String documentNumber,UUID customerId,String currency,String subtotal,String discount,String total,String paid,String balance,String status) {}
}
