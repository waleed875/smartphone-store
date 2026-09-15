package com.smartphonestore.purchasing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public final class PurchaseReceiptDtos {
    private PurchaseReceiptDtos() {}
    public record SerialUnit(@Size(max=30) String imei1,@Size(max=30) String imei2,@Size(max=160) String serialNumber) {}
    public record SerialLine(@NotNull UUID variantId,@NotNull @Size(min=1,max=500) List<@NotNull @Valid SerialUnit> units) {}
    public record ReceiveRequest(@Min(0) long version,@NotNull @Size(max=100) List<@NotNull @Valid SerialLine> serializedLines) {}
    public record ReceiptResult(UUID id,String receiptNumber,UUID draftId,String total,String currency,String status) {}
}
