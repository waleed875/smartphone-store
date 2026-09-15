package com.smartphonestore.reports;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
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
                                    @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to){return service.snapshot(from,to);}

    @GetMapping("/sales")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<SalesByCurrency> sales(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to){return service.sales(from,to);}

    @GetMapping("/profit")
    @PreAuthorize("hasAuthority('REPORT_PROFIT_VIEW')")
    public List<ProfitByCurrency> profit(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
                                         @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to){return service.profit(from,to);}

    @GetMapping("/inventory")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<InventoryByWarehouse> inventory(){return service.inventory();}

    @GetMapping("/receivables")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<PartyBalance> receivables(){return service.receivables();}

    @GetMapping("/payables")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public List<PartyBalance> payables(){return service.payables();}
}
