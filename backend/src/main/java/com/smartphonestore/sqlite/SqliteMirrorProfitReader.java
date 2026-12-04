package com.smartphonestore.sqlite;

import com.smartphonestore.reports.ReportDtos.ProfitByCurrency;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Read-only parity adapter for the audited SQLite inspection mirror.
 *
 * Same output DTO and period rules as ReportService.profit(), but no SQLite
 * SUM(NUMERIC_TEXT): money is summed exactly using BigDecimal in Java.
 * This is NOT an application database or a Spring endpoint.
 */
public final class SqliteMirrorProfitReader {
    private SqliteMirrorProfitReader() {}

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(4);
    private static final class Totals {
        BigDecimal sales=ZERO, cogs=ZERO, returns=ZERO, returnedCost=ZERO, expenses=ZERO;
    }
    private record Invoice(String currency, boolean inPeriod) {}

    private static String value(String amount) {
        if (amount == null) throw new IllegalArgumentException("MISSING_FINANCIAL_VALUE");
        return amount;
    }
    private static BigDecimal amount(String raw) {
        try {
            BigDecimal n=new BigDecimal(value(raw)).setScale(4,RoundingMode.UNNECESSARY);
            if (n.signum()<0 || n.compareTo(new BigDecimal("99999999999999.9999"))>0)
                throw new IllegalArgumentException("INVALID_FINANCIAL_VALUE");
            return n;
        } catch (NumberFormatException | ArithmeticException error) {
            throw new IllegalArgumentException("INVALID_FINANCIAL_PRECISION",error);
        }
    }
    private static Instant date(String raw) {
        if(raw==null) throw new IllegalArgumentException("MISSING_TRANSACTION_DATE");
        // PostgreSQL TIMESTAMPTZ::text: e.g. 2026-11-29 15:10:11.123456+03.
        String normalized=raw.replace(' ','T').replaceAll("([+-]\\d{2})$","$1:00");
        if (normalized.endsWith("Z")) return Instant.parse(normalized);
        return OffsetDateTime.parse(normalized).toInstant();
    }
    private static boolean within(String date,Instant from,Instant to){
        Instant value=date(date);
        return !value.isBefore(from) && value.isBefore(to);
    }
    private static Totals bucket(Map<String,Totals> map,String currency){
        if(currency==null || currency.length()!=3) throw new IllegalArgumentException("INVALID_CURRENCY");
        return map.computeIfAbsent(currency,k->new Totals());
    }
    private static String display(BigDecimal value){return value.setScale(4,RoundingMode.UNNECESSARY).toPlainString();}

    /**
     * Consumes an existing, verified, immutable-in-practice inspection file.
     * Always opens it read-only and checks the mirror marker; it never migrates,
     * repairs, or writes to the source. Verify mirror hashes separately first.
     */
    public static List<ProfitByCurrency> read(Path mirror,Instant from,Instant to) throws SQLException {
        Objects.requireNonNull(mirror);Objects.requireNonNull(from);Objects.requireNonNull(to);
        if(!from.isBefore(to) || from.isBefore(Instant.parse("2000-01-01T00:00:00Z"))
                || to.isAfter(from.plusSeconds(370L*24*60*60)))
            throw new IllegalArgumentException("INVALID_REPORT_RANGE");
        Path file=mirror.toAbsolutePath().normalize();
        if(!Files.isRegularFile(file)) throw new IllegalArgumentException("MIRROR_NOT_FOUND");
        String url="jdbc:sqlite:"+file.toUri()+"?mode=ro";
        try(Connection db=DriverManager.getConnection(url)){
            try(PreparedStatement ps=db.prepareStatement(
                    "SELECT value FROM mirror_info WHERE key='kind'");
                ResultSet rs=ps.executeQuery()){
                if(!rs.next() || !"INSPECTION_ONLY_NOT_APPLICATION_DATABASE".equals(rs.getString(1)))
                    throw new IllegalArgumentException("NOT_AN_INSPECTION_MIRROR");
            }
            Map<String,Totals> buckets=new TreeMap<>();
            Map<String,Invoice> sales=new HashMap<>();
            try(PreparedStatement ps=db.prepareStatement(
                    "SELECT id,currency,total,completed_at FROM source__sales");
                ResultSet rs=ps.executeQuery()){
                while(rs.next()){
                    String id=rs.getString(1),currency=rs.getString(2);
                    boolean selected=within(rs.getString(4),from,to);
                    if(sales.put(id,new Invoice(currency,selected))!=null)
                        throw new IllegalArgumentException("DUPLICATE_SALE_ID");
                    if(selected) bucket(buckets,currency).sales=bucket(buckets,currency).sales.add(amount(rs.getString(3)));
                }
            }
            try(PreparedStatement ps=db.prepareStatement(
                    "SELECT sale_id,cost_total FROM source__sale_items");
                ResultSet rs=ps.executeQuery()){
                while(rs.next()){
                    Invoice invoice=sales.get(rs.getString(1));
                    if(invoice==null) throw new IllegalArgumentException("ORPHAN_SALE_ITEM");
                    if(invoice.inPeriod()) {
                        Totals sum=bucket(buckets,invoice.currency());
                        sum.cogs=sum.cogs.add(amount(rs.getString(2)));
                    }
                }
            }
            try(PreparedStatement ps=db.prepareStatement(
                    "SELECT currency,total,cost_total,returned_at FROM source__sale_returns");
                ResultSet rs=ps.executeQuery()){
                while(rs.next()) if(within(rs.getString(4),from,to)){
                    Totals sum=bucket(buckets,rs.getString(1));
                    sum.returns=sum.returns.add(amount(rs.getString(2)));
                    sum.returnedCost=sum.returnedCost.add(amount(rs.getString(3)));
                }
            }
            try(PreparedStatement ps=db.prepareStatement(
                    "SELECT currency,amount,spent_at FROM source__expenses");
                ResultSet rs=ps.executeQuery()){
                while(rs.next()) if(within(rs.getString(3),from,to)){
                    Totals sum=bucket(buckets,rs.getString(1));
                    sum.expenses=sum.expenses.add(amount(rs.getString(2)));
                }
            }
            List<ProfitByCurrency> result=new ArrayList<>();
            for(var row:buckets.entrySet()){
                Totals x=row.getValue();
                BigDecimal revenue=x.sales.subtract(x.returns),cost=x.cogs.subtract(x.returnedCost);
                BigDecimal gross=revenue.subtract(cost);
                result.add(new ProfitByCurrency(row.getKey(),display(revenue),display(cost),
                        display(gross),display(x.expenses),display(gross.subtract(x.expenses))));
            }
            return List.copyOf(result);
        }
    }
}
