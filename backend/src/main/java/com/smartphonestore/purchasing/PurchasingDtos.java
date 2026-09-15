package com.smartphonestore.purchasing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PurchasingDtos {
    private PurchasingDtos() {}
    public record SupplierInput(@NotBlank @Size(max=160) String name,
        @Size(max=160) String contactName, @Size(max=30) String phone,
        @Email @Size(max=200) String email, @Size(max=500) String address,
        @Size(max=1000) String notes) {}
    public record SupplierUpdate(@NotNull @Valid SupplierInput data, boolean active, @Min(0) long version) {}
    public record Supplier(UUID id, String code, String name, String contactName, String phone,
        String email, String address, String notes, boolean active, long version) {}
    public record DraftLineInput(@NotNull UUID variantId, @Min(1) @Max(1000000) int quantity,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4) BigDecimal unitCost) {}
    public record DraftInput(@NotNull UUID supplierId, @Size(max=80) String supplierInvoice,
        @NotNull UUID warehouseId, @NotNull LocalDate documentDate,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String currency,
        @NotNull @DecimalMin("0") @Digits(integer=14,fraction=4) BigDecimal discount,
        @Size(max=1000) String notes, @NotNull @Size(min=1,max=100) List<@NotNull @Valid DraftLineInput> lines) {}
    public record DraftUpdate(@NotNull @Valid DraftInput data, @Min(0) long version) {}
    public record CancelInput(@Min(0) long version, @NotBlank @Size(max=500) String reason) {}
    public record DraftLine(UUID id, UUID variantId, String description, String sku, String tracking,
        int quantity, String unitCost, String lineTotal) {}
    public record DraftHeader(UUID id, String documentNumber, UUID supplierId, String supplierName,
        String supplierInvoice, UUID warehouseId, String warehouseName, LocalDate documentDate,
        String currency, String status, String subtotal, String discount, String total,
        String notes, String cancelReason, long version) {}
    public record Draft(DraftHeader header, List<DraftLine> lines) {}
}
