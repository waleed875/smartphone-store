package com.smartphonestore.setup;

import com.smartphonestore.settings.StoreSettingsDtos.StoreSettings;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class InitialSetupDtos {
    private InitialSetupDtos() {}

    public record WarehouseOption(UUID id, String name) {}

    public record SetupStatus(
            boolean required,
            Instant completedAt,
            StoreSettings settings,
            List<WarehouseOption> warehouses
    ) {}

    public record CompleteSetupRequest(
            @NotBlank @Size(max = 160) String storeName,
            @Size(max = 40) String storePhone,
            @Size(max = 300) String storeAddress,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @NotBlank @Size(max = 500) String receiptFooter,
            @Min(58) @Max(80) int receiptPaperWidth,
            boolean autoPrintReceipt,
            UUID defaultWarehouseId,
            @Size(max = 120) String warehouseName,
            @Min(0) @Max(3650) int defaultWarrantyDays,
            boolean allowCreditSales,
            @Min(1) @Max(3650) int backupRetentionDays,
            @NotBlank @Size(max = 160) String ownerDisplayName,
            @Size(min = 10, max = 200) String newOwnerPassword
    ) {}
}
