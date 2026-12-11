package com.smartphonestore.sqlite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class SqliteMirrorProfitReaderTest {
    @TempDir Path temp;

    private Path mirror() throws Exception {
        Path path=temp.resolve("inspection.sqlite3");
        try(Connection db=DriverManager.getConnection("jdbc:sqlite:"+path)) {
            try(Statement st=db.createStatement()) {
                st.execute("CREATE TABLE mirror_info(key TEXT PRIMARY KEY,value TEXT NOT NULL)");
                st.execute("INSERT INTO mirror_info VALUES ('kind','INSPECTION_ONLY_NOT_APPLICATION_DATABASE')");
                st.execute("CREATE TABLE source__sales(id TEXT,currency TEXT,total TEXT,completed_at TEXT)");
                st.execute("CREATE TABLE source__sale_items(sale_id TEXT,cost_total TEXT)");
                st.execute("CREATE TABLE source__sale_returns(currency TEXT,total TEXT,cost_total TEXT,returned_at TEXT)");
                st.execute("CREATE TABLE source__expenses(currency TEXT,amount TEXT,spent_at TEXT)");
            }
        }
        return path;
    }

    private static void add(Connection db,String table,String...data) throws SQLException {
        String params=String.join(",", java.util.Collections.nCopies(data.length,"?"));
        try(PreparedStatement ps=db.prepareStatement("INSERT INTO "+table+" VALUES ("+params+")")) {
            for(int i=0;i<data.length;i++)ps.setString(i+1,data[i]);
            ps.executeUpdate();
        }
    }

    @Test void profitPerCurrencyMatchesDateBasedDiscountReturnsAndExpenses() throws Exception {
        Path path=mirror();
        try(Connection db=DriverManager.getConnection("jdbc:sqlite:"+path)){
            add(db,"source__sales","s1","USD","160.0000","2026-11-28 11:00:00+00");
            add(db,"source__sales","s2","EUR","100.0000","2026-11-28 11:00:00+00");
            add(db,"source__sales","old","USD","200.0000","2026-10-01 11:00:00+00");
            add(db,"source__sale_items","s1","80.0000");
            add(db,"source__sale_items","s2","20.0000");
            add(db,"source__sale_items","old","60.0000");
            add(db,"source__sale_returns","USD","80.0000","40.0000","2026-11-29 11:00:00+00");
            add(db,"source__expenses","USD","15.0000","2026-11-29 11:00:00+00");
            add(db,"source__expenses","EUR","10.0000","2026-11-29 11:00:00+00");
        }
        var start=Instant.parse("2026-11-28T00:00:00Z");
        var to=Instant.parse("2026-11-30T00:00:00Z");
        var result=SqliteMirrorProfitReader.read(path,start,to);
        assertEquals(2,result.size());
        assertEquals("EUR",result.get(0).currency());
        assertEquals("70.0000",result.get(0).profitAfterExpenses());
        var usd=result.get(1);
        assertEquals("USD",usd.currency());
        assertEquals("80.0000",usd.netRevenue());
        assertEquals("40.0000",usd.netCogs());
        assertEquals("40.0000",usd.grossProfit());
        assertEquals("15.0000",usd.operatingExpenses());
        assertEquals("25.0000",usd.profitAfterExpenses());
        var onlyReturn=SqliteMirrorProfitReader.read(path,Instant.parse("2026-11-29T00:00:00Z"),to);
        assertEquals("-80.0000",onlyReturn.get(1).netRevenue());
        assertEquals("-40.0000",onlyReturn.get(1).netCogs());
    }

    @Test void exactAmountsPreserveFourDecimalsAndRejectOverprecision() throws Exception {
        Path path=mirror();
        try(Connection db=DriverManager.getConnection("jdbc:sqlite:"+path)){
            add(db,"source__sales","s1","USD","0.0001","2026-11-29 12:00:00+00");
            add(db,"source__sale_items","s1","0.0000");
        }
        var from=Instant.parse("2026-11-29T00:00:00Z");
        var to=from.plusSeconds(86400);
        assertEquals("0.0001",SqliteMirrorProfitReader.read(path,from,to).getFirst().netRevenue());
        try(Connection db=DriverManager.getConnection("jdbc:sqlite:"+path);
            Statement st=db.createStatement()){
            st.execute("UPDATE source__sales SET total='0.00001'");
        }
        assertThrows(IllegalArgumentException.class,()->SqliteMirrorProfitReader.read(path,from,to));
    }

    @Test void neverCreatesMissingMirrorAndRejectsWrongMarker() throws Exception {
        Path nonexistent=temp.resolve("missing.db");
        var from=Instant.parse("2026-11-29T00:00:00Z");
        var to=from.plusSeconds(86400);
        assertThrows(IllegalArgumentException.class,()->SqliteMirrorProfitReader.read(nonexistent,from,to));
        assertFalse(Files.exists(nonexistent));
        Path mirror=mirror();
        try(Connection db=DriverManager.getConnection("jdbc:sqlite:"+mirror);
            Statement st=db.createStatement()){
            st.execute("UPDATE mirror_info SET value='SOMETHING_ELSE'");
        }
        assertThrows(IllegalArgumentException.class,()->SqliteMirrorProfitReader.read(mirror,from,to));
        assertThrows(IllegalArgumentException.class,()->SqliteMirrorProfitReader.read(mirror,to,from));
    }

    @Test void numericValuesOutsideStorePrecisionFailClosed() throws Exception {
        Path path=mirror();
        try(Connection db=DriverManager.getConnection("jdbc:sqlite:"+path)){
            add(db,"source__expenses","USD","9999999999999999999.0000","2026-11-29 12:00:00+00");
        }
        var from=Instant.parse("2026-11-29T00:00:00Z");
        assertThrows(IllegalArgumentException.class,
             ()->SqliteMirrorProfitReader.read(path,from,from.plusSeconds(86400)));
    }
}
