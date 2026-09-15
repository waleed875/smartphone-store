package com.smartphonestore.purchasing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public final class PurchaseReturnDtos {
    private PurchaseReturnDtos() {}
    public record ReturnLineInput(@NotNull UUID receiptLineId,@Min(1) @Max(1000000) int quantity,
        @NotNull @Size(max=500) List<@NotNull UUID> serialItemIds) {}
    public record ReturnRequest(@Size(max=1000) String notes,
        @NotNull @Size(min=1,max=100) List<@NotNull @Valid ReturnLineInput> lines) {}
    public record ReturnResult(UUID id,String returnNumber,UUID receiptId,String total,String currency,String status) {}
}
