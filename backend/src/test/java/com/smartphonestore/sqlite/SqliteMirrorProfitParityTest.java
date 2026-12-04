package com.smartphonestore.sqlite;

import com.smartphonestore.reports.ReportDtos.ProfitByCurrency;
import com.smartphonestore.reports.ReportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compares the real PostgreSQL report service with exact Java calculations
 * over the exported SQLite inspection mirror from the very same CI database.
 * Isolated test only: no production connection or migration is attempted.
 */
@EnabledIfEnvironmentVariable(named="TEST_SQLITE_MIRROR", matches=".+")
class SqliteMirrorProfitParityTest {
    @Test void mirrorPeriodReportsMatchExistingPostgresReportExactly() throws Exception {
        String url=System.getenv("TEST_DB_URL");
        if(url==null || !url.contains("smartphone_store_test") ||
            !url.startsWith("jdbc:postgresql://127.0.0.1:5432/"))
            throw new IllegalStateException("SQLITE_PARITY_REQUIRES_ISOLATED_LOCAL_TEST_DATABASE");
        var ds=new DriverManagerDataSource(url,System.getenv("TEST_DB_USERNAME"),
                System.getenv("TEST_DB_PASSWORD"));
        ReportService postgres=new ReportService(new JdbcTemplate(ds));
        Path sqlite=Path.of(System.getenv("TEST_SQLITE_MIRROR"));
        Instant to=Instant.now().plus(1,ChronoUnit.MINUTES);

        for (int days: new int[]{1,30,365}) {
            Instant from=to.minus(days,ChronoUnit.DAYS);
            List<ProfitByCurrency> source=postgres.profit(from,to);
            List<ProfitByCurrency> mirror=SqliteMirrorProfitReader.read(sqlite,from,to);
            assertEquals(source.size(),mirror.size(),"currency count for "+days+" days");
            for(int i=0;i<source.size();i++) {
                var p=source.get(i);
                var q=mirror.get(i);
                assertEquals(p.currency(),q.currency());
                same(p.netRevenue(),q.netRevenue(),"net revenue");
                same(p.netCogs(),q.netCogs(),"net cost");
                same(p.grossProfit(),q.grossProfit(),"gross profit");
                same(p.operatingExpenses(),q.operatingExpenses(),"expenses");
                same(p.profitAfterExpenses(),q.profitAfterExpenses(),"profit after expenses");
            }
        }
    }

    private static void same(String left,String right,String column){
        assertEquals(0,new BigDecimal(left).compareTo(new BigDecimal(right)),column);
    }
}
