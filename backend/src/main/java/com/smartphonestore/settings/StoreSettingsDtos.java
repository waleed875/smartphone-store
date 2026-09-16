package com.smartphonestore.settings;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public final class StoreSettingsDtos {
    private StoreSettingsDtos() {}

    public record StoreSettings(
            String storeName,
            String storePhone,
            String storeAddress,
            String currency,
            String receiptFooter,
            int receiptPaperWidth,
            boolean autoPrintReceipt,
            UUID defaultWarehouseId,
            String defaultWarehouseName,
            int defaultWarrantyDays,
            boolean allowCreditSales,
            int backupRetentionDays,
            Instant updatedAt
    ) {}

    public record UpdateStoreSettingsRequest(
            @NotBlank @Size(max = 160) String storeName,
            @Size(max = 40) String storePhone,
            @Size(max = 300) String storeAddress,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @NotBlank @Size(max = 500) String receiptFooter,
            @Min(58) @Max(80) int receiptPaperWidth,
            boolean autoPrintReceipt,
            UUID defaultWarehouseId,
            @Min(0) @Max(3650) int defaultWarrantyDays,
            boolean allowCreditSales,
            @Min(1) @Max(3650) int backupRetentionDays
    ) {}
}
