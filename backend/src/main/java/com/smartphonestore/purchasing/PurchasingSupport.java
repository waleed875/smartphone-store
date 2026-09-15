package com.smartphonestore.purchasing;

import com.smartphonestore.common.ApiException;
import com.smartphonestore.inventory.InventoryRules;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

final class PurchasingSupport {
    private PurchasingSupport() {}
    static ApiException invalid(String code) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, "\u062a\u062d\u0642\u0642 \u0645\u0646 \u0628\u064a\u0627\u0646\u0627\u062a \u0627\u0644\u0645\u0648\u0631\u062f \u0648\u0627\u0644\u0623\u0635\u0646\u0627\u0641 \u0648\u0627\u0644\u0645\u0628\u0627\u0644\u063a.");
    }
    static ApiException conflict(String code) {
        return new ApiException(HttpStatus.CONFLICT, code, "\u062a\u0639\u0630\u0631 \u0627\u0644\u062d\u0641\u0638. \u0631\u0627\u062c\u0639 \u0627\u0644\u0628\u064a\u0627\u0646\u0627\u062a \u0648\u0623\u0639\u062f \u062a\u062d\u0645\u064a\u0644 \u0627\u0644\u0633\u062c\u0644.");
    }
    static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","\u0627\u0644\u0633\u062c\u0644 \u063a\u064a\u0631 \u0645\u0648\u062c\u0648\u062f."); }
    static String text(String value) { return value == null ? "" : value.strip(); }
    static void validate(Validator validator, Object value) {
        if (value == null || !validator.validate(value).isEmpty()) throw invalid("INVALID_PURCHASING_INPUT");
    }
    static void page(String q, int page, int size) {
        if (q == null || q.length()>160 || page<0 || page>100000 || size<1 || size>100)
            throw invalid("INVALID_PAGE");
    }
    static String phone(String input) {
        String value = InventoryRules.normalizeDigits(text(input)).replaceAll("[\\s().-]", "");
        if (!value.isEmpty() && !value.matches("\\+?[0-9]{5,20}")) throw invalid("INVALID_SUPPLIER_PHONE");
        return value;
    }
    // Length-prefixing prevents delimiter collisions in user-controlled text.
    static String fingerprint(String... fields) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (String field : fields) {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                md.update((bytes.length+":").getBytes(StandardCharsets.US_ASCII)); md.update(bytes);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    static void lockKey(JdbcTemplate db, String scope, UUID key) {
        if (key == null) throw invalid("IDEMPOTENCY_KEY_REQUIRED");
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(RowCallbackHandler) rs -> {},scope+":"+key);
    }
}
