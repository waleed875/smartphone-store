package com.smartphonestore.sqlite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SqliteAccountingPilotTest {
    @TempDir Path temp;
    private static final LocalDate DATE = LocalDate.of(2026,11,29);

    private Connection open() throws Exception {
        Connection db = SqliteAccountingPilot.open(temp.resolve("shop.sqlite3"));
        SqliteAccountingPilot.initialize(db);
        return db;
    }

    private static SqliteAccountingPilot.Line line(String account, String debit, String credit) {
        return new SqliteAccountingPilot.Line(account,debit,credit);
    }

    private static void post(Connection db, String id, String source, String date,
                             SqliteAccountingPilot.Line... lines) throws SQLException {
        SqliteAccountingPilot.post(db,id,source,id,LocalDate.parse(date),List.of(lines));
    }

    @Test void exactDecimalEncodingRejectsRoundingAndOverflow() {
        assertEquals(1, SqliteMoney.units("0.0001"));
        assertEquals(123456789L, SqliteMoney.units("12345.6789"));
        assertEquals(999999999999999999L, SqliteMoney.units("99999999999999.9999"));
        assertEquals(new BigDecimal("12.3456"), SqliteMoney.decimal(123456));
        for (String bad : List.of("-1","0.00001","NaN","Infinity","999999999999999.9999","1e1000")) {
            assertThrows(IllegalArgumentException.class,()->SqliteMoney.units(bad),bad);
        }
        assertThrows(IllegalArgumentException.class,()->SqliteMoney.units(null));
    }

    @Test void discountReturnAndExpenseProduceCorrectProfit() throws Exception {
        try (Connection db=open()) {
            post(db,"s1","SALE","2026-11-29",line("1000","160","0"),line("4000","0","160"),
                 line("5000","80","0"),line("1200","0","80"));
            post(db,"r1","SALE_RETURN","2026-11-29",line("4000","80","0"),line("1000","0","80"),
                 line("1200","40","0"),line("5000","0","40"));
            post(db,"e1","EXPENSE","2026-11-29",line("5100","15","0"),line("1000","0","15"));
            var p=SqliteAccountingPilot.profit(db,DATE,DATE.plusDays(1));
            assertEquals(new BigDecimal("80.0000"),p.revenue());
            assertEquals(new BigDecimal("40.0000"),p.cogs());
            assertEquals(new BigDecimal("15.0000"),p.expenses());
            assertEquals(new BigDecimal("40.0000"),p.grossProfit());
            assertEquals(new BigDecimal("25.0000"),p.profitAfterExpenses());
        }
    }

    @Test void earlierInvoiceReturnFallsOnlyInReturnPeriod() throws Exception {
        try (Connection db=open()) {
            post(db,"s1","SALE","2026-10-15",line("1000","160","0"),line("4000","0","160"),
                 line("5000","80","0"),line("1200","0","80"));
            post(db,"r1","SALE_RETURN","2026-11-29",line("4000","80","0"),line("1000","0","80"),
                 line("1200","40","0"),line("5000","0","40"));
            var p=SqliteAccountingPilot.profit(db,DATE,DATE.plusDays(1));
            assertEquals(new BigDecimal("-80.0000"),p.revenue());
            assertEquals(new BigDecimal("-40.0000"),p.cogs());
            assertEquals(new BigDecimal("-40.0000"),p.grossProfit());
        }
    }

    @Test void unbalancedPostingAndUnknownAccountsRollbackCompletely() throws Exception {
        try(Connection db=open()) {
            assertThrows(SQLException.class,()->post(db,"bad","SALE","2026-11-29",
                line("1000","100","0"),line("4000","0","90")));
            assertThrows(SQLException.class,()->post(db,"unknown","SALE","2026-11-29",
                line("9999","100","0"),line("4000","0","100")));
            try(Statement s=db.createStatement();
                var rs=s.executeQuery("SELECT count(*) FROM journal_entries")) {
                assertTrue(rs.next()); assertEquals(0,rs.getInt(1));
            }
        }
    }

    @Test void duplicateSourceCannotBePostedTwice() throws Exception {
        try(Connection db=open()) {
            post(db,"s1","SALE","2026-11-29",line("1000","1","0"),line("4000","0","1"));
            assertThrows(SQLException.class,()->SqliteAccountingPilot.post(db,
                "s2","SALE","s1",DATE,List.of(line("1000","2","0"),line("4000","0","2"))));
            try(Statement s=db.createStatement();
                var rs=s.executeQuery("SELECT count(*) FROM journal_entries")) {
                assertTrue(rs.next()); assertEquals(1,rs.getInt(1));
            }
        }
    }

    @Test void immutablePostedJournalAndLinesAreEnforced() throws Exception {
        try(Connection db=open()) {
            post(db,"s1","SALE","2026-11-29",line("1000","1","0"),line("4000","0","1"));
            for (String sql : List.of(
                "UPDATE journal_entries SET accounting_date='2026-12-01' WHERE id='s1'",
                "DELETE FROM journal_entries WHERE id='s1'",
                "UPDATE journal_lines SET debit_units=20 WHERE entry_id='s1'",
                "DELETE FROM journal_lines WHERE entry_id='s1'",
                "INSERT INTO journal_lines(entry_id,account_code,debit_units) VALUES ('s1','1000',1)"
            )) {
                try (Statement s=db.createStatement()) {
                    assertThrows(SQLException.class,()->s.execute(sql),sql);
                }
            }
        }
    }

    @Test void invalidRangeAndMissingParentAreRejected() throws Exception {
        assertThrows(IllegalArgumentException.class,
            ()->SqliteAccountingPilot.open(temp.resolve("missing-parent/shop.sqlite3")));
        try(Connection db=open()) {
            assertThrows(IllegalArgumentException.class,
                ()->SqliteAccountingPilot.profit(db,DATE,DATE));
            try (Statement s=db.createStatement(); var rs=s.executeQuery("PRAGMA foreign_keys")) {
                assertTrue(rs.next());assertEquals(1,rs.getInt(1));
            }
        }
    }
}
