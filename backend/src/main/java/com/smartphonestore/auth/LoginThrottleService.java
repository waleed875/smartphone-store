package com.smartphonestore.auth;

import com.smartphonestore.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HexFormat;
import java.util.Map;

@Service
public class LoginThrottleService {
    private final JdbcTemplate db;
    private final int accountThreshold;
    private final int ipThreshold;
    private final Duration window;
    private final Duration blockDuration;
    private final Duration retention;

    public LoginThrottleService(
            JdbcTemplate db,
            @Value("${app.auth.login-throttle.account-failures:5}") int accountThreshold,
            @Value("${app.auth.login-throttle.ip-failures:20}") int ipThreshold,
            @Value("${app.auth.login-throttle.window-minutes:10}") long windowMinutes,
            @Value("${app.auth.login-throttle.block-minutes:15}") long blockMinutes
    ) {
        if (accountThreshold < 2 || ipThreshold < accountThreshold || windowMinutes < 1 || blockMinutes < 1) {
            throw new IllegalArgumentException("Invalid login throttling configuration");
        }
        this.db = db;
        this.accountThreshold = accountThreshold;
        this.ipThreshold = ipThreshold;
        this.window = Duration.ofMinutes(windowMinutes);
        this.blockDuration = Duration.ofMinutes(blockMinutes);
        this.retention = Duration.ofMinutes(Math.max(windowMinutes, blockMinutes) * 2);
    }

    @Transactional(readOnly = true)
    public void assertAllowed(String normalizedUsername, String ipAddress) {
        Instant now = Instant.now();
        Instant accountBlocked = blockedUntil(hash("account", normalizedUsername));
        Instant ipBlocked = blockedUntil(hash("ip", safeIp(ipAddress)));
        Instant blockedUntil = later(accountBlocked, ipBlocked);
        if (blockedUntil != null && blockedUntil.isAfter(now)) {
            throw throttled();
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String normalizedUsername, String ipAddress) {
        Instant now = Instant.now();
        db.update("DELETE FROM auth_login_attempts WHERE last_failed_at < ? AND (blocked_until IS NULL OR blocked_until < ?)",
                jdbcTimestamp(now.minus(retention)), jdbcTimestamp(now));
        record(hash("account", normalizedUsername), accountThreshold, now);
        record(hash("ip", safeIp(ipAddress)), ipThreshold, now);
    }

    @Transactional
    public void recordSuccess(String normalizedUsername) {
        db.update("DELETE FROM auth_login_attempts WHERE scope_hash=?", hash("account", normalizedUsername));
    }

    private void record(String scopeHash, int threshold, Instant now) {
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", rs -> {}, "login:" + scopeHash);
        var rows = db.queryForList("SELECT failures,last_failed_at FROM auth_login_attempts WHERE scope_hash=? FOR UPDATE", scopeHash);
        int failures;
        Instant first;
        if (rows.isEmpty()) {
            failures = 1;
            first = now;
            db.update("INSERT INTO auth_login_attempts(scope_hash,failures,first_failed_at,last_failed_at,blocked_until) VALUES (?,?,?,?,?)",
                    scopeHash, failures, jdbcTimestamp(first), jdbcTimestamp(now), jdbcTimestamp(failures >= threshold ? now.plus(blockDuration) : null));
            return;
        }
        Map<String,Object> row = rows.getFirst();
        Instant last = toInstant(row.get("last_failed_at"));
        boolean expiredWindow = last.isBefore(now.minus(window));
        failures = expiredWindow ? 1 : ((Number) row.get("failures")).intValue() + 1;
        first = expiredWindow ? now : null;
        if (expiredWindow) {
            db.update("UPDATE auth_login_attempts SET failures=?,first_failed_at=?,last_failed_at=?,blocked_until=? WHERE scope_hash=?",
                    failures, jdbcTimestamp(first), jdbcTimestamp(now), jdbcTimestamp(failures >= threshold ? now.plus(blockDuration) : null), scopeHash);
        } else {
            db.update("UPDATE auth_login_attempts SET failures=?,last_failed_at=?,blocked_until=? WHERE scope_hash=?",
                    failures, jdbcTimestamp(now), jdbcTimestamp(failures >= threshold ? now.plus(blockDuration) : null), scopeHash);
        }
    }

    private Instant blockedUntil(String scopeHash) {
        var rows = db.queryForList("SELECT blocked_until FROM auth_login_attempts WHERE scope_hash=?", scopeHash);
        if (rows.isEmpty()) return null;
        return toInstant(rows.getFirst().get("blocked_until"));
    }

    // pgJDBC supports OffsetDateTime for TIMESTAMPTZ, but not Instant via setObject.
    // Keep domain calculations as Instant and convert at every JDBC write boundary.
    private OffsetDateTime jdbcTimestamp(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private Instant toInstant(Object value) {
        if (value == null) return null;
        if (value instanceof Instant instant) return instant;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof OffsetDateTime offsetDateTime) return offsetDateTime.toInstant();
        if (value instanceof ZonedDateTime zonedDateTime) return zonedDateTime.toInstant();
        throw new IllegalStateException("Unsupported database timestamp type: " + value.getClass().getName());
    }

    private Instant later(Instant a, Instant b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private String safeIp(String value) {
        if (value == null || value.isBlank()) return "unknown";
        String trimmed = value.trim();
        return trimmed.length() <= 80 ? trimmed : trimmed.substring(0, 80);
    }

    private String hash(String scope, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest((scope + "\n" + value).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ApiException throttled() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_THROTTLED", "محاولات تسجيل الدخول كثيرة. حاول مرة أخرى بعد قليل.");
    }
}
