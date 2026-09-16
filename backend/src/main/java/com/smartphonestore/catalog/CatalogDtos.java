package com.smartphonestore.catalog;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class CatalogDtos {
    private CatalogDtos() {}
    public enum Tracking { SERIALIZED, QUANTITY }
    public record Named(UUID id, String name) {}
    public record NameRequest(@NotBlank @Size(max=120) String name) {}
    public record Masters(List<Named> brands, List<Named> categories, List<Named> warehouses) {}
    public record ProductRequest(@NotBlank @Size(max=160) String name, UUID brandId, UUID categoryId,
                                 @NotNull Tracking tracking) {}
    public record Product(UUID id, String name, UUID brandId, UUID categoryId, String tracking) {}
    public record VariantRequest(@NotBlank @Size(max=160) String name,
         @NotBlank @Size(max=80) String sku,
         @NotNull @PositiveOrZero @Digits(integer=14,fraction=4) BigDecimal salePrice,
         @NotNull @PositiveOrZero @Digits(integer=14,fraction=4) BigDecimal minimumPrice,
         @Min(0) @Max(1000000) int reorderLevel,
         @Min(0) @Max(3650) int warrantyDays,
         @Size(max=160) String barcode) {
        public VariantRequest(String name,String sku,BigDecimal salePrice,BigDecimal minimumPrice,int reorderLevel) {
            this(name,sku,salePrice,minimumPrice,reorderLevel,0,null);
        }
        public VariantRequest(String name,String sku,BigDecimal salePrice,BigDecimal minimumPrice,int reorderLevel,int warrantyDays) {
            this(name,sku,salePrice,minimumPrice,reorderLevel,warrantyDays,null);
        }
    }
    public record VariantUpdate(@NotBlank @Size(max=160) String name,
         @NotNull @PositiveOrZero @Digits(integer=14,fraction=4) BigDecimal salePrice,
         @NotNull @PositiveOrZero @Digits(integer=14,fraction=4) BigDecimal minimumPrice,
         @Min(0) @Max(1000000) int reorderLevel,
         @Min(0) @Max(3650) int warrantyDays,
         boolean active, @Min(0) long version) {
        public VariantUpdate(String name,BigDecimal salePrice,BigDecimal minimumPrice,int reorderLevel,boolean active,long version) {
            this(name,salePrice,minimumPrice,reorderLevel,0,active,version);
        }
    }
    public record BarcodeRequest(@NotBlank @Size(max=160) String value) {}
    public record Variant(UUID id, UUID productId, String productName, String name, String sku,
         String tracking, String brand, String category, String salePrice, String minimumPrice,
         int reorderLevel, int warrantyDays, boolean active, long version, long quantity, List<String> barcodes) {}
    public record Page<T>(List<T> items, long total, int page, int size) {}
}
