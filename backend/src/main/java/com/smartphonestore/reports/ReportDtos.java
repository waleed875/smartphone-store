package com.smartphonestore.reports;

import java.util.List;
import java.util.UUID;

public final class ReportDtos {
    private ReportDtos() {}

    public record SalesByCurrency(String currency,long invoices,String grossSales,String returns,String netSales,String paid,String receivables) {}
    public record ProfitByCurrency(String currency,String netRevenue,String netCogs,String grossProfit) {}
    public record InventoryByWarehouse(UUID warehouseId,String warehouseName,long quantity,String value) {}
    public record PartyBalance(UUID id,String code,String name,String currency,String balance) {}
    public record ExpenseByCategory(UUID categoryId,String categoryName,String currency,String amount) {}
    public record CashSessionSummary(String currency,long sessions,String opening,String expected,String counted,String variance) {}
    public record ReportsSnapshot(List<SalesByCurrency> sales,List<InventoryByWarehouse> inventory,List<PartyBalance> receivables,List<PartyBalance> payables,List<ExpenseByCategory> expenses,List<CashSessionSummary> cash) {}
}
