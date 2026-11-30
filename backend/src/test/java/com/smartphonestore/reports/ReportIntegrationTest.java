package com.smartphonestore.reports;

import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class ReportIntegrationTest {
    @DynamicPropertySource static void db(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
    }
    @Autowired ReportService reports;

    @Test void allOperationalReportQueriesRunOnCurrentSchema(){
        Instant to=Instant.now().plus(1,ChronoUnit.MINUTES),from=to.minus(30,ChronoUnit.DAYS);
        var snapshot=reports.snapshot(from,to,false);
        assertNotNull(snapshot.sales());
        assertNotNull(snapshot.inventory());
        assertNotNull(snapshot.receivables());
        assertNotNull(snapshot.payables());
        assertNotNull(snapshot.expenses());
        assertNotNull(snapshot.cash());
        assertNotNull(reports.profit(from,to));
        assertNotNull(reports.inventory(true));
    }

    @Test void dailyTrendReconcilesWithSalesSummaryAndReturnsByCurrency(){
        Instant to=LocalDate.now(ZoneOffset.UTC).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant from=to.minus(7,ChronoUnit.DAYS);
        var summary=reports.sales(from,to);
        var points=reports.salesTrend(from,to,"UTC");
        var actual=new HashMap<String,BigDecimal>();
        for(var row:points){
            assertFalse(row.day().isBefore(LocalDate.now(ZoneOffset.UTC).minusDays(6)));
            assertFalse(row.day().isAfter(LocalDate.now(ZoneOffset.UTC)));
            actual.merge(row.currency(),new BigDecimal(row.netSales()),BigDecimal::add);
        }
        assertEquals(summary.size(),actual.size());
        for(var row:summary){
            assertNotNull(actual.get(row.currency()));
            assertEquals(0,new BigDecimal(row.netSales()).compareTo(actual.get(row.currency())));
        }
    }

    @Test void dailyTrendRejectsBadTimezonesAndOversizedPeriods(){
        Instant now=Instant.now(),from=now.minus(1,ChronoUnit.DAYS);
        assertThrows(ApiException.class,()->reports.salesTrend(from,now,"Invalid/Timezone"));
        assertThrows(ApiException.class,()->reports.salesTrend(from,now.plus(40,ChronoUnit.DAYS),"UTC"));
    }

    @Test void profitBreakdownAndSummaryReconcileByCurrency(){
        Instant to=Instant.now().plus(1,ChronoUnit.MINUTES),from=to.minus(30,ChronoUnit.DAYS);
        var summary=reports.profit(from,to);
        for(var currency:summary){
            BigDecimal gross=new BigDecimal(currency.grossProfit());
            BigDecimal afterExpenses=new BigDecimal(currency.profitAfterExpenses());
            assertEquals(0,gross.subtract(new BigDecimal(currency.operatingExpenses())).compareTo(afterExpenses));
            assertEquals(0,new BigDecimal(currency.netRevenue()).subtract(new BigDecimal(currency.netCogs())).compareTo(gross));
        }
        var page=reports.profitSales(from,to,0,100);
        assertTrue(page.total()>=page.items().size());
        assertTrue(page.items().size()<=100);
        for(var line:page.items()){
            assertEquals(0,new BigDecimal(line.sales()).subtract(new BigDecimal(line.returns())).compareTo(new BigDecimal(line.netRevenue())));
            assertEquals(0,new BigDecimal(line.netRevenue()).subtract(new BigDecimal(line.netCogs())).compareTo(new BigDecimal(line.grossProfit())));
        }
    }

    @Test void profitReportRejectsInvalidPageSize(){
        Instant to=Instant.now(),from=to.minus(1,ChronoUnit.DAYS);
        assertThrows(ApiException.class,()->reports.profitSales(from,to,0,101));
    }

    @Test void inventoryValueIsRedactedWithoutProfitPermissionMode(){
        var rows=reports.inventory(false);
        assertTrue(rows.stream().allMatch(x->x.value()==null));
    }

    @Test void reportPeriodCannotExceed370Days(){
        Instant from=Instant.parse("2025-01-01T00:00:00Z"),to=from.plus(371,ChronoUnit.DAYS);
        assertThrows(ApiException.class,()->reports.sales(from,to));
    }

    @Test void reportPeriodMustBeForward(){
        Instant at=Instant.now();
        assertThrows(ApiException.class,()->reports.snapshot(at,at,false));
    }
}
