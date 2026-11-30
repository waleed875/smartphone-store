package com.smartphonestore.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

public final class SalesAftercareDtos {
    private SalesAftercareDtos(){}
    public record SaleSummary(UUID id,String documentNumber,String customerName,String currency,String status,String total,String paid,String balance,Instant completedAt){}
    public record SaleLine(UUID id,UUID variantId,String description,String sku,String tracking,int quantity,String unitPrice,String netTotal,String costTotal,int returnedQuantity,List<SerialRef> serials){}
    public record SerialRef(UUID id,String imei1,String imei2,String serialNumber,String status,boolean returned){}
    public record SaleDetail(UUID id,String documentNumber,UUID warehouseId,String warehouseName,UUID customerId,String customerName,String currency,String status,String subtotal,String discount,String total,String paid,String balance,String notes,Instant completedAt,List<SaleLine> lines,List<SalePaymentView> payments,List<SaleReturnView> returns){}
    public record SalePaymentView(String method,String amount,String reference){}
    public record SaleReturnView(UUID id,String returnNumber,String total,String costTotal,String notes,Instant returnedAt){}

    public record CustomerBalance(String currency,String balance){}
    public record CustomerStatementEntry(UUID id,String sourceType,UUID sourceId,String debit,String credit,String currency,Instant createdAt,String runningBalance){}
    public record CustomerPaymentRequest(@NotNull UUID paymentMethodId,@NotBlank @Pattern(regexp="[A-Z]{3}") String currency,@NotNull @DecimalMin("0.0001") BigDecimal amount,@Size(max=160) String reference,@Size(max=1000) String notes){}
    public record CustomerPaymentResult(UUID id,String paymentNumber,UUID customerId,String currency,String amount,String paymentMethod,Instant paidAt){}

    public record SaleReturnLineInput(@NotNull UUID saleItemId,@Min(1) @Max(1000000) int quantity,List<@NotNull UUID> serialItemIds){ public SaleReturnLineInput{serialItemIds=serialItemIds==null?List.of():List.copyOf(serialItemIds);} }
    public record SaleReturnRequest(@NotNull Boolean refundToReceivable,UUID refundMethodId,@Size(max=1000) String notes,@NotEmpty @Size(max=100) List<@NotNull @Valid SaleReturnLineInput> lines){}
    public record SaleReturnResult(UUID id,String returnNumber,UUID saleId,String total,String costTotal,String status,Instant returnedAt){}
}
