package com.smartphonestore.sqlite;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * An isolated Java/JDBC proof of SQLite's financial transaction guarantees.
 *
 * NOT wired into Spring or production endpoints. PostgreSQL remains authoritative.
 * Production migration requires the complete schema, domain services and tests.
 */
public final class SqliteAccountingPilot {
    public record Line(String account, String debit, String credit) {}
    public record Profit(BigDecimal revenue, BigDecimal cogs,
                         BigDecimal expenses, BigDecimal grossProfit,
                         BigDecimal profitAfterExpenses) {}

    private static final String SCHEMA = """
        CREATE TABLE accounts (
          code TEXT PRIMARY KEY,
          kind TEXT NOT NULL CHECK(kind IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE'))
        ) STRICT;
        CREATE TABLE journal_entries (
          id TEXT PRIMARY KEY,
          source_type TEXT NOT NULL,
          source_id TEXT NOT NULL,
          accounting_date TEXT NOT NULL,
          status TEXT NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','POSTED')),
          UNIQUE(source_type, source_id)
        ) STRICT;
        CREATE TABLE journal_lines (
          id INTEGER PRIMARY KEY,
          entry_id TEXT NOT NULL REFERENCES journal_entries(id),
          account_code TEXT NOT NULL REFERENCES accounts(code),
          debit_units INTEGER NOT NULL DEFAULT 0,
          credit_units INTEGER NOT NULL DEFAULT 0,
          CHECK ((debit_units>0 AND credit_units=0) OR (credit_units>0 AND debit_units=0))
        ) STRICT;
        CREATE TRIGGER balance_before_post
        BEFORE UPDATE OF status ON journal_entries WHEN NEW.status='POSTED'
        BEGIN
          SELECT RAISE(ABORT,'UNBALANCED_JOURNAL')
          WHERE (SELECT count(*) FROM journal_lines WHERE entry_id=NEW.id)<2
          OR (SELECT coalesce(sum(debit_units-credit_units),0)
              FROM journal_lines WHERE entry_id=NEW.id)<>0;
        END;
        CREATE TRIGGER prevent_posted_entry_update
        BEFORE UPDATE ON journal_entries WHEN OLD.status='POSTED'
        BEGIN SELECT RAISE(ABORT,'POSTED_JOURNAL_IMMUTABLE'); END;
        CREATE TRIGGER prevent_posted_entry_delete
        BEFORE DELETE ON journal_entries WHEN OLD.status='POSTED'
        BEGIN SELECT RAISE(ABORT,'POSTED_JOURNAL_IMMUTABLE'); END;
        CREATE TRIGGER prevent_posted_line_insert
        BEFORE INSERT ON journal_lines
        WHEN (SELECT status FROM journal_entries WHERE id=NEW.entry_id)='POSTED'
        BEGIN SELECT RAISE(ABORT,'POSTED_LINES_IMMUTABLE'); END;
        CREATE TRIGGER prevent_line_update BEFORE UPDATE ON journal_lines
        BEGIN SELECT RAISE(ABORT,'POSTED_LINES_IMMUTABLE'); END;
        CREATE TRIGGER prevent_line_delete BEFORE DELETE ON journal_lines
        BEGIN SELECT RAISE(ABORT,'POSTED_LINES_IMMUTABLE'); END;
        """;

    private SqliteAccountingPilot() {}

    /** Opens one local database file with crash-safe durability and foreign keys. */
    public static Connection open(Path path) throws Exception {
        Objects.requireNonNull(path, "path");
        Path absolute = path.toAbsolutePath().normalize();
        if (absolute.getParent() == null || !Files.isDirectory(absolute.getParent())) {
            throw new IllegalArgumentException("SQLITE_PARENT_DIRECTORY_REQUIRED");
        }
        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + absolute);
        try (Statement statement = conn.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 5000");
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = FULL");
            try (ResultSet check = statement.executeQuery("PRAGMA foreign_keys")) {
                if (!check.next() || check.getInt(1) != 1) {
                    throw new SQLException("SQLITE_FOREIGN_KEYS_DISABLED");
                }
            }
            return conn;
        } catch (Exception failure) {
            conn.close();
            throw failure;
        }
    }

    public static void initialize(Connection conn) throws SQLException {
        // This pilot uses a fixed, reviewed schema; never interpolate user SQL.
        try (Statement statement = conn.createStatement()) {
            for (String command : SCHEMA.split(";\\s*(?=CREATE|$)")) {
                if (!command.isBlank()) statement.execute(command);
            }
        }
        try (PreparedStatement insert = conn.prepareStatement(
                "INSERT INTO accounts(code,kind) VALUES (?,?)")) {
            for (String[] row : new String[][] {
                    {"1000","ASSET"}, {"1200","ASSET"}, {"3000","EQUITY"},
                    {"4000","REVENUE"}, {"5000","EXPENSE"}, {"5100","EXPENSE"}
            }) {
                insert.setString(1, row[0]);
                insert.setString(2, row[1]);
                insert.executeUpdate();
            }
        }
    }

    /**
     * BEGIN IMMEDIATE serializes writers and avoids stale balance races.
     * Journal entry, lines and POSTED status commit or roll back together.
     */
    public static void post(Connection conn, String id, String sourceType, String sourceId,
                            LocalDate date, List<Line> lines) throws SQLException {
        Objects.requireNonNull(conn); Objects.requireNonNull(id);
        Objects.requireNonNull(sourceType); Objects.requireNonNull(sourceId);
        Objects.requireNonNull(date); Objects.requireNonNull(lines);
        if (lines.size() < 2) throw new IllegalArgumentException("AT_LEAST_TWO_LINES_REQUIRED");
        try (Statement begin = conn.createStatement()) { begin.execute("BEGIN IMMEDIATE"); }
        try {
            try (PreparedStatement entry = conn.prepareStatement(
                    "INSERT INTO journal_entries(id,source_type,source_id,accounting_date) VALUES (?,?,?,?)")) {
                entry.setString(1, id);
                entry.setString(2, sourceType);
                entry.setString(3, sourceId);
                entry.setString(4, date.toString());
                entry.executeUpdate();
            }
            try (PreparedStatement line = conn.prepareStatement(
                    "INSERT INTO journal_lines(entry_id,account_code,debit_units,credit_units) VALUES (?,?,?,?)")) {
                for (Line item : lines) {
                    line.setString(1, id);
                    line.setString(2, Objects.requireNonNull(item.account()));
                    line.setLong(3, SqliteMoney.units(item.debit()));
                    line.setLong(4, SqliteMoney.units(item.credit()));
                    line.executeUpdate();
                }
            }
            try (PreparedStatement complete = conn.prepareStatement(
                    "UPDATE journal_entries SET status='POSTED' WHERE id=?")) {
                complete.setString(1, id);
                if (complete.executeUpdate() != 1) throw new SQLException("JOURNAL_NOT_POSTED");
            }
            try (Statement commit = conn.createStatement()) { commit.execute("COMMIT"); }
        } catch (SQLException | RuntimeException failure) {
            try (Statement rollback = conn.createStatement()) { rollback.execute("ROLLBACK"); }
            catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            throw failure;
        }
    }

    public static Profit profit(Connection conn, LocalDate from, LocalDate to) throws SQLException {
        Objects.requireNonNull(from); Objects.requireNonNull(to);
        if (!from.isBefore(to)) throw new IllegalArgumentException("INVALID_REPORT_RANGE");
        final String sql = """
            SELECT
              coalesce(sum(CASE WHEN l.account_code='4000'
                THEN l.credit_units-l.debit_units ELSE 0 END),0),
              coalesce(sum(CASE WHEN l.account_code='5000'
                THEN l.debit_units-l.credit_units ELSE 0 END),0),
              coalesce(sum(CASE WHEN l.account_code='5100'
                THEN l.debit_units-l.credit_units ELSE 0 END),0)
            FROM journal_entries e JOIN journal_lines l ON l.entry_id=e.id
            WHERE e.status='POSTED' AND e.accounting_date>=? AND e.accounting_date<?
            """;
        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setString(1, from.toString());
            statement.setString(2, to.toString());
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) throw new SQLException("MISSING_PROFIT_RESULT");
                BigDecimal revenue = SqliteMoney.decimal(rs.getLong(1));
                BigDecimal cogs = SqliteMoney.decimal(rs.getLong(2));
                BigDecimal expenses = SqliteMoney.decimal(rs.getLong(3));
                BigDecimal gross = revenue.subtract(cogs);
                return new Profit(revenue,cogs,expenses,gross,gross.subtract(expenses));
            }
        }
    }
}
