package com.smartphonestore.reports;

import org.springframework.format.annotation.DateTimeFormat;
import com.smartphonestore.catalog.CatalogDtos.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

import static com.smartphonestore.reports.ReportDtos.*;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {
    private final ReportService service;
    public ReportController(ReportService service){this.service=service;}

    @GetMapping("/snapshot")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ReportsSnapshot snapshot(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
                                    @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to,
                                    Authentication auth){return service.snapshot(from,to,has(auth,"REPORT_PROFIT_VIEW"));}

    @GetMapping("/sales-trend")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<SalesTrendPoint> salesTrend(
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue="UTC") String zone){
        return service.salesTrend(from,to,zone);
    }

    @GetMapping("/sales")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<SalesByCurrency> sales(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to){return service.sales(from,to);}

    @GetMapping("/profit")
    @PreAuthorize("hasAuthority('REPORT_PROFIT_VIEW')")
    public List<ProfitByCurrency> profit(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
                                         @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to){return service.profit(from,to);}

    @GetMapping("/profit/sales")
    @PreAuthorize("hasAuthority('REPORT_PROFIT_VIEW')")
    public Page<ProfitBySale> profitSales(
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="25") int size){
        return service.profitSales(from,to,page,size);
    }

    @GetMapping("/inventory")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<InventoryByWarehouse> inventory(Authentication auth){return service.inventory(has(auth,"REPORT_PROFIT_VIEW"));}

    @GetMapping("/receivables")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<PartyBalance> receivables(){return service.receivables();}

    @GetMapping("/payables")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<PartyBalance> payables(){return service.payables();}

    private boolean has(Authentication auth,String authority){return auth!=null&&auth.getAuthorities().stream().anyMatch(a->authority.equals(a.getAuthority()));}
}
