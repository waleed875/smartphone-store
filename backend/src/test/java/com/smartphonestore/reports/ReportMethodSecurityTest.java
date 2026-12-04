package com.smartphonestore.reports;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class ReportMethodSecurityTest {
    @DynamicPropertySource static void db(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
    }

    @Autowired ReportController reports;

    @AfterEach void clear(){SecurityContextHolder.clearContext();}

    @Test void operationalReportPermissionDoesNotGrantProfitReport(){
        authenticate("REPORT_VIEW");
        Instant to=Instant.now(),from=to.minus(1, ChronoUnit.DAYS);
        assertDoesNotThrow(()->reports.sales(from,to));
        assertThrows(AccessDeniedException.class,()->reports.profit(from,to));
    }

    @Test void invoiceProfitBreakdownRequiresProfitPermission(){
        authenticate("REPORT_VIEW");
        Instant to=Instant.now(),from=to.minus(1,ChronoUnit.DAYS);
        assertThrows(AccessDeniedException.class,()->reports.profitSales(from,to,0,25));
        authenticate("REPORT_PROFIT_VIEW");
        assertDoesNotThrow(()->reports.profitSales(from,to,0,25));
    }

    @Test void profitPermissionGrantsProfitEndpoint(){
        authenticate("REPORT_PROFIT_VIEW");
        Instant to=Instant.now(),from=to.minus(1, ChronoUnit.DAYS);
        assertDoesNotThrow(()->reports.profit(from,to));
    }

    @Test void authenticatedUserWithoutReportPermissionIsDenied(){
        authenticate();
        Instant to=Instant.now(),from=to.minus(1, ChronoUnit.DAYS);
        assertThrows(AccessDeniedException.class,()->reports.sales(from,to));
    }

    private void authenticate(String... authorities){
        var granted=List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("qa","n/a",granted));
    }
}
