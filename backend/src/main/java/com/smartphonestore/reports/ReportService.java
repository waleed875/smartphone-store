package com.smartphonestore.reports;

import com.smartphonestore.common.ApiException;
import com.smartphonestore.catalog.CatalogDtos.Page;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.DateTimeException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.smartphonestore.reports.ReportDtos.*;

@Service
public class ReportService {
    private final JdbcTemplate db;
    public ReportService(JdbcTemplate db){this.db=db;}

    public ReportsSnapshot snapshot(Instant from, Instant to, boolean includeCosts){
        range(from,to);
        return new ReportsSnapshot(sales(from,to),inventory(includeCosts),receivables(),payables(),expenses(from,to),cash(from,to));
    }

    public List<SalesByCurrency> sales(Instant from,Instant to){
        range(from,to); Timestamp a=Timestamp.from(from),b=Timestamp.from(to);
        return db.query("""
            WITH s AS (
              SELECT currency,count(*) invoices,coalesce(sum(total),0) sales,coalesce(sum(paid),0) paid,coalesce(sum(balance),0) receivables
              FROM sales WHERE completed_at>=? AND completed_at<? GROUP BY currency
            ), r AS (
              SELECT currency,coalesce(sum(total),0) returns FROM sale_returns WHERE returned_at>=? AND returned_at<? GROUP BY currency
            ), c AS (SELECT currency FROM s UNION SELECT currency FROM r)
            SELECT c.currency,coalesce(s.invoices,0),coalesce(s.sales,0),coalesce(r.returns,0),coalesce(s.sales,0)-coalesce(r.returns,0),coalesce(s.paid,0),coalesce(s.receivables,0)
            FROM c LEFT JOIN s USING(currency) LEFT JOIN r USING(currency) ORDER BY c.currency
            """,(rs,n)->new SalesByCurrency(rs.getString(1),rs.getLong(2),p(rs.getBigDecimal(3)),p(rs.getBigDecimal(4)),p(rs.getBigDecimal(5)),p(rs.getBigDecimal(6)),p(rs.getBigDecimal(7))),a,b,a,b);
    }

    /**
     * Currency-separated local-day net-sales points for the live dashboard.
     * Returns are recognized on their own return date, not the invoice date.
     * Dates are grouped in the store viewer's chosen IANA timezone.
     */
    public List<SalesTrendPoint> salesTrend(Instant from,Instant to,String timezone){
        range(from,to);
        if(from.plus(32,ChronoUnit.DAYS).isBefore(to))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_TREND_RANGE","لا يمكن عرض أكثر من 32 يوماً دفعة واحدة.");
        final ZoneId zone;
        try{zone=ZoneId.of(timezone);}
        catch(DateTimeException | NullPointerException ex){
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REPORT_TIMEZONE","المنطقة الزمنية غير صحيحة.");
        }
        Timestamp a=Timestamp.from(from),b=Timestamp.from(to);
        return db.query("""
            WITH movements AS (
                SELECT currency,CAST(completed_at AT TIME ZONE ? AS DATE) local_day,total amount
                FROM sales WHERE completed_at>=? AND completed_at<?
                UNION ALL
                SELECT currency,CAST(returned_at AT TIME ZONE ? AS DATE) local_day,-total amount
                FROM sale_returns WHERE returned_at>=? AND returned_at<?
            )
            SELECT currency,local_day,sum(amount) net_sales
            FROM movements GROUP BY currency,local_day ORDER BY currency,local_day
            """,(rs,n)->new SalesTrendPoint(rs.getString(1),rs.getDate(2).toLocalDate(),
                    p(rs.getBigDecimal(3))),zone.getId(),a,b,zone.getId(),a,b);
    }

    // Period based: sales are recognised on completion, returns on return date,
    // and operating expenses on spending date. All amounts retain their currency.
    public List<ProfitByCurrency> profit(Instant from,Instant to){
        range(from,to); Timestamp a=Timestamp.from(from),b=Timestamp.from(to);
        return db.query("""
            WITH revenue AS (
              SELECT currency,coalesce(sum(total),0) sales FROM sales WHERE completed_at>=? AND completed_at<? GROUP BY currency
            ), sale_cost AS (
              SELECT s.currency,coalesce(sum(i.cost_total),0) cogs FROM sale_items i JOIN sales s ON s.id=i.sale_id WHERE s.completed_at>=? AND s.completed_at<? GROUP BY s.currency
            ), ret AS (
              SELECT currency,coalesce(sum(total),0) returns,coalesce(sum(cost_total),0) returned_cogs FROM sale_returns WHERE returned_at>=? AND returned_at<? GROUP BY currency
            ), outgoings AS (
              SELECT currency,coalesce(sum(amount),0) expenses FROM expenses WHERE spent_at>=? AND spent_at<? GROUP BY currency
            ), c AS (
              SELECT currency FROM revenue UNION SELECT currency FROM sale_cost UNION SELECT currency FROM ret UNION SELECT currency FROM outgoings
            ), totals AS (
              SELECT c.currency,
                coalesce(revenue.sales,0)-coalesce(ret.returns,0) net_revenue,
                coalesce(sale_cost.cogs,0)-coalesce(ret.returned_cogs,0) net_cogs,
                coalesce(outgoings.expenses,0) operating_expenses
              FROM c LEFT JOIN revenue USING(currency) LEFT JOIN sale_cost USING(currency)
              LEFT JOIN ret USING(currency) LEFT JOIN outgoings USING(currency)
            )
            SELECT currency,net_revenue,net_cogs,net_revenue-net_cogs gross_profit,
              operating_expenses,net_revenue-net_cogs-operating_expenses profit_after_expenses
            FROM totals ORDER BY currency
            """,(rs,n)->new ProfitByCurrency(rs.getString(1),p(rs.getBigDecimal(2)),p(rs.getBigDecimal(3)),
                p(rs.getBigDecimal(4)),p(rs.getBigDecimal(5)),p(rs.getBigDecimal(6))),a,b,a,b,a,b,a,b);
    }

    // An older invoice returned during the selected period appears with negative
    // period revenue; its original sale is not counted a second time.
    public Page<ProfitBySale> profitSales(Instant from,Instant to,int page,int size){
        range(from,to);
        if(page<0||page>100000||size<1||size>100)
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_PAGE","صفحة أو حجم صفحة غير صحيح.");
        Timestamp a=Timestamp.from(from),b=Timestamp.from(to);
        long count=db.queryForObject("""
            SELECT count(*) FROM sales s
            WHERE (s.completed_at>=? AND s.completed_at<?)
              OR EXISTS (SELECT 1 FROM sale_returns r WHERE r.sale_id=s.id AND r.returned_at>=? AND r.returned_at<?)
            """,Long.class,a,b,a,b);
        var rows=db.query("""
            SELECT s.id,s.document_number,s.completed_at,s.currency,
              CASE WHEN s.completed_at>=? AND s.completed_at<? THEN s.total ELSE 0 END sale_revenue,
              CASE WHEN s.completed_at>=? AND s.completed_at<? THEN
                coalesce((SELECT sum(i.cost_total) FROM sale_items i WHERE i.sale_id=s.id),0)
                ELSE 0 END sale_cogs,
              coalesce(ret.returns,0) returned_revenue,coalesce(ret.returned_cogs,0) returned_cogs
            FROM sales s
            LEFT JOIN (
              SELECT sale_id,sum(total) returns,sum(cost_total) returned_cogs
              FROM sale_returns WHERE returned_at>=? AND returned_at<? GROUP BY sale_id
            ) ret ON ret.sale_id=s.id
            WHERE (s.completed_at>=? AND s.completed_at<?) OR ret.sale_id IS NOT NULL
            ORDER BY s.completed_at DESC,s.id DESC
            LIMIT ? OFFSET ?
            """,(rs,n)->{
                BigDecimal revenue=rs.getBigDecimal(5),cost=rs.getBigDecimal(6),
                    returns=rs.getBigDecimal(7),returnedCost=rs.getBigDecimal(8);
                BigDecimal netRevenue=revenue.subtract(returns),netCogs=cost.subtract(returnedCost);
                return new ProfitBySale(rs.getObject(1,UUID.class),rs.getString(2),rs.getTimestamp(3).toInstant(),
                    rs.getString(4),p(revenue),p(returns),p(netRevenue),p(netCogs),p(netRevenue.subtract(netCogs)));
            },a,b,a,b,a,b,a,b,size,page*size);
        return new Page<>(rows,count,page,size);
    }

    public List<InventoryByWarehouse> inventory(boolean includeCosts){
        return db.query("""
            SELECT w.id,w.name,coalesce(sum(sb.quantity),0),coalesce(sum(sb.total_cost),0)
            FROM warehouses w LEFT JOIN stock_balances sb ON sb.warehouse_id=w.id
            GROUP BY w.id,w.name ORDER BY w.name,w.id
            """,(rs,n)->new InventoryByWarehouse(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),includeCosts?p(rs.getBigDecimal(4)):null));
    }

    public List<PartyBalance> receivables(){
        return db.query("""
            SELECT c.id,c.code,c.name,l.currency,sum(l.debit-l.credit) balance
            FROM customer_ledger_entries l JOIN customers c ON c.id=l.customer_id
            GROUP BY c.id,c.code,c.name,l.currency HAVING sum(l.debit-l.credit)<>0
            ORDER BY l.currency,balance DESC,c.name
            """,(rs,n)->new PartyBalance(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),p(rs.getBigDecimal(5))));
    }

    public List<PartyBalance> payables(){
        return db.query("""
            SELECT s.id,s.code,s.name,l.currency,sum(l.credit-l.debit) balance
            FROM supplier_ledger_entries l JOIN suppliers s ON s.id=l.supplier_id
            GROUP BY s.id,s.code,s.name,l.currency HAVING sum(l.credit-l.debit)<>0
            ORDER BY l.currency,balance DESC,s.name
            """,(rs,n)->new PartyBalance(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),p(rs.getBigDecimal(5))));
    }

    public List<ExpenseByCategory> expenses(Instant from,Instant to){
        range(from,to);
        return db.query("""
            SELECT c.id,c.name,e.currency,sum(e.amount)
            FROM expenses e JOIN expense_categories c ON c.id=e.category_id
            WHERE e.spent_at>=? AND e.spent_at<? GROUP BY c.id,c.name,e.currency ORDER BY e.currency,sum(e.amount) DESC,c.name
            """,(rs,n)->new ExpenseByCategory(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),p(rs.getBigDecimal(4))),Timestamp.from(from),Timestamp.from(to));
    }

    public List<CashSessionSummary> cash(Instant from,Instant to){
        range(from,to);
        return db.query("""
            SELECT currency,count(*),sum(opening_balance),sum(coalesce(expected_balance,0)),sum(coalesce(counted_balance,0)),sum(coalesce(variance,0))
            FROM cash_sessions WHERE opened_at>=? AND opened_at<? GROUP BY currency ORDER BY currency
            """,(rs,n)->new CashSessionSummary(rs.getString(1),rs.getLong(2),p(rs.getBigDecimal(3)),p(rs.getBigDecimal(4)),p(rs.getBigDecimal(5)),p(rs.getBigDecimal(6))),Timestamp.from(from),Timestamp.from(to));
    }

    private void range(Instant from,Instant to){
        if(from==null||to==null||!from.isBefore(to)||from.isBefore(Instant.parse("2000-01-01T00:00:00Z"))||from.plus(370, ChronoUnit.DAYS).isBefore(to))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REPORT_RANGE","اختر فترة صحيحة لا تتجاوز 370 يوماً.");
    }
    private String p(BigDecimal v){return (v==null?BigDecimal.ZERO:v).toPlainString();}
}
