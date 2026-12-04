package com.smartphonestore.reports;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogService;
import com.smartphonestore.finance.FinanceService;
import com.smartphonestore.inventory.InventoryService;
import com.smartphonestore.sales.SaleService;
import com.smartphonestore.sales.SalesAftercareService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.smartphonestore.catalog.CatalogDtos.*;
import static com.smartphonestore.inventory.InventoryDtos.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;
import static com.smartphonestore.finance.FinanceDtos.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real postings across inventory, POS, returns, expenses and financial reports. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class ProfitScenarioIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
    }

    @Autowired CatalogService catalog;
    @Autowired InventoryService inventory;
    @Autowired SaleService sales;
    @Autowired SalesAftercareService aftercare;
    @Autowired FinanceService finance;
    @Autowired ReportService reports;
    @Autowired JdbcTemplate db;

    private BigDecimal decimal(String s) { return new BigDecimal(s); }
    private BigDecimal profit(String currency, Instant from, Instant to, String field) {
        return reports.profit(from,to).stream().filter(r->currency.equals(r.currency()))
            .map(r->switch(field) {
                case "revenue" -> decimal(r.netRevenue());
                case "cogs" -> decimal(r.netCogs());
                case "gross" -> decimal(r.grossProfit());
                case "expenses" -> decimal(r.operatingExpenses());
                case "after" -> decimal(r.profitAfterExpenses());
                default -> throw new IllegalArgumentException(field);
            }).findFirst().orElse(BigDecimal.ZERO);
    }
    private void delta(String expected, String currency, Instant from, Instant to,
                       String field, BigDecimal before) {
        assertEquals(0,decimal(expected).compareTo(profit(currency,from,to,field).subtract(before)),field);
    }

    @Test
    void discountedSalePartialReturnAndExpenseMatchProfitAndStock() {
        UUID actorId=UUID.randomUUID();
        String username="profit-scenario-"+actorId.toString().substring(0,12);
        db.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true)",
                actorId,username,"Profit Scenario Actor","test-only");
        var actor=new AuthenticatedUser(actorId,username,"Profit Scenario Actor",Set.of());
        UUID bank=db.queryForObject("SELECT id FROM payment_methods WHERE code='BANK_TRANSFER'",UUID.class);
        UUID expenseCategory=db.queryForObject("SELECT id FROM expense_categories WHERE code='GENERAL'",UUID.class);
        String tag=UUID.randomUUID().toString();
        var warehouse=catalog.createName("warehouses",new NameRequest("Profit "+tag),actor);
        var product=catalog.createProduct(new ProductRequest("Profit product "+tag,null,null,Tracking.QUANTITY),actor);
        var variant=catalog.createVariant(product.id(),
            new VariantRequest("Default",tag,decimal("90"),BigDecimal.ZERO,0),actor);
        inventory.open(UUID.randomUUID(),
            new OpeningRequest(variant.id(),warehouse.id(),3,decimal("40"),"Counted stock",List.of()),actor);

        String currency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);
        Instant from=Instant.now().minus(1,ChronoUnit.MINUTES);
        Instant to=Instant.now().plus(5,ChronoUnit.MINUTES);
        String[] measures={"revenue","cogs","gross","expenses","after"};
        BigDecimal[] baseline=new BigDecimal[measures.length];
        for(int i=0;i<measures.length;i++)baseline[i]=profit(currency,from,to,measures[i]);

        var sale=sales.complete(UUID.randomUUID(),new SaleRequest(
            warehouse.id(),null,currency,decimal("20"),"",
            List.of(new SaleLineInput(variant.id(),2,decimal("90"),List.of())),
            List.of(new SalePaymentInput(bank,decimal("160"),""))),actor);
        UUID saleItem=db.queryForObject("SELECT id FROM sale_items WHERE sale_id=?",UUID.class,sale.id());
        assertEquals(0,decimal("160").compareTo(db.queryForObject("SELECT total FROM sales WHERE id=?",BigDecimal.class,sale.id())));
        assertEquals(0,decimal("80").compareTo(db.queryForObject("SELECT cost_total FROM sale_items WHERE id=?",BigDecimal.class,saleItem)));

        // Only the return belongs to this later period, not the earlier invoice.
        Instant returnOnlyFrom=Instant.now();
        var refund=aftercare.returnSale(sale.id(),UUID.randomUUID(),
            new SaleReturnRequest(false,bank,"Partial return",
                List.of(new SaleReturnLineInput(saleItem,1,List.of()))),actor);
        assertEquals("PARTIALLY_RETURNED",refund.status());
        var returnOnlyRow=reports.profitSales(returnOnlyFrom,to,0,100).items().stream()
            .filter(r->r.saleId().equals(sale.id())).findFirst().orElseThrow();
        assertEquals(0,decimal("-80").compareTo(decimal(returnOnlyRow.netRevenue())));
        assertEquals(0,decimal("-40").compareTo(decimal(returnOnlyRow.netCogs())));
        assertEquals(0,decimal("-40").compareTo(decimal(returnOnlyRow.grossProfit())));

        finance.createExpense(UUID.randomUUID(),
            new ExpenseRequest(expenseCategory,bank,currency,decimal("15"),"Operational cost scenario",""),actor);
        String[] expected={"80","40","40","15","25"};
        for(int i=0;i<measures.length;i++)delta(expected[i],currency,from,to,measures[i],baseline[i]);

        var saleRow=reports.profitSales(from,to,0,100).items().stream()
            .filter(r->r.saleId().equals(sale.id())).findFirst().orElseThrow();
        assertEquals(0,decimal("160").compareTo(decimal(saleRow.sales())));
        assertEquals(0,decimal("80").compareTo(decimal(saleRow.returns())));
        assertEquals(0,decimal("40").compareTo(decimal(saleRow.grossProfit())));
        assertEquals(2,db.queryForObject("SELECT quantity FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
            Integer.class,variant.id(),warehouse.id()));
        assertEquals(0,decimal("80").compareTo(db.queryForObject(
            "SELECT total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=?",
            BigDecimal.class,variant.id(),warehouse.id())));
        assertEquals(0,db.queryForObject("""
            SELECT coalesce(sum(l.debit-l.credit),0) FROM journal_entry_lines l
            JOIN journal_entries j ON j.id=l.entry_id
            WHERE j.source_id IN (?,?)
            """,BigDecimal.class,sale.id(),refund.id()).signum());
    }
}
