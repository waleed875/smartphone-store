package com.smartphonestore.reports;

import java.util.List;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class ReportDtos {
    private ReportDtos() {}

    public record SalesByCurrency(String currency,long invoices,String grossSales,String returns,String netSales,String paid,String receivables) {}
    public record ProfitByCurrency(String currency,String netRevenue,String netCogs,String grossProfit,String operatingExpenses,String profitAfterExpenses) {}
    public record ProfitBySale(UUID saleId,String documentNumber,Instant completedAt,String currency,String sales,String returns,String netRevenue,String netCogs,String grossProfit) {}
    public record SalesTrendPoint(String currency,LocalDate day,String netSales) {}
    public record InventoryByWarehouse(UUID warehouseId,String warehouseName,long quantity,String value) {}
    public record PartyBalance(UUID id,String code,String name,String currency,String balance) {}
    public record ExpenseByCategory(UUID categoryId,String categoryName,String currency,String amount) {}
    public record CashSessionSummary(String currency,long sessions,String opening,String expected,String counted,String variance) {}
    public record ReportsSnapshot(List<SalesByCurrency> sales,List<InventoryByWarehouse> inventory,List<PartyBalance> receivables,List<PartyBalance> payables,List<ExpenseByCategory> expenses,List<CashSessionSummary> cash) {}
}
