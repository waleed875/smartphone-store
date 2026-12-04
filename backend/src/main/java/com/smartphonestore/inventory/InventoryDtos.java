package com.smartphonestore.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class InventoryDtos {
    private InventoryDtos() {}
    public record SerialInput(@Size(max=30) String imei1, @Size(max=30) String imei2,
                              @Size(max=160) String serialNumber,
                              @NotNull @DecimalMin("0.0001") @Digits(integer=14,fraction=4) BigDecimal cost) {}
    public record OpeningRequest(@NotNull UUID variantId, @NotNull UUID warehouseId,
         @Min(1) @Max(1000000) int quantity,
         @DecimalMin("0.0001") @Digits(integer=14,fraction=4) BigDecimal unitCost,
         @NotBlank @Size(max=500) String note,
         @NotNull @Size(max=500) List<@NotNull @Valid SerialInput> serials) {}
    public record OpeningResult(UUID id, UUID journalId, int quantity, String totalCost) {}
    public record SerialInspectionRequest(@NotNull Boolean inspectionPassed,
         @NotBlank @Size(min=10,max=500) String note) {}
    public record AdjustmentInRequest(@NotNull UUID variantId, @NotNull UUID warehouseId,
         @Min(1) @Max(1000000) int quantity,
         @NotNull @DecimalMin("0.0001") @Digits(integer=14,fraction=4) BigDecimal unitCost,
         @NotBlank @Size(max=500) String note) {}
    public record AdjustmentResult(UUID id, UUID journalId, int quantity, String totalCost, String averageCost) {}
    public record Balance(UUID variantId, UUID warehouseId, String productName, String variantName,
         String sku, String tracking, String warehouseName, int quantity, int reorderLevel, String averageCost,
         int sellableQuantity, int pendingInspectionQuantity) {}
    public record SerialItem(UUID id, UUID variantId, String productName, String variantName, String warehouseName,
         String status, String imei1, String imei2, String serialNumber, String actualCost, String receivedAt) {}
    public record Movement(UUID id,String productName,String variantName,String warehouseName,String type,
         int quantityDelta,String unitCost,UUID serialItemId,UUID referenceId,String createdAt) {}
    public record Summary(long products,long variants,long availablePieces,long serializedPieces,long lowStockVariants,String inventoryValue) {}
}
