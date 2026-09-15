package com.smartphonestore.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Dependency-free domain rules; tested locally with Java 21 and again in CI. */
public final class InventoryRules {
    private InventoryRules() {}
    public static String normalizeDigits(String text) {
        if (text == null) return "";
        StringBuilder result = new StringBuilder();
        text.trim().codePoints().forEach(c -> {
            if (c >= 0x0660 && c <= 0x0669) result.append((char) ('0' + c - 0x0660));
            else if (c >= 0x06F0 && c <= 0x06F9) result.append((char) ('0' + c - 0x06F0));
            else result.appendCodePoint(c);
        });
        return result.toString();
    }
    public static String imei(String input) {
        String value = normalizeDigits(input);
        if (value.isEmpty()) return null;
        if (!value.matches("[0-9]{15}") || value.chars().distinct().count() == 1)
            throw new IllegalArgumentException("INVALID_IMEI");
        int sum = 0;
        for (int i = 0; i < 15; i++) {
            int n = value.charAt(i) - '0';
            if (i % 2 == 1) { n *= 2; if (n > 9) n -= 9; }
            sum += n;
        }
        if (sum % 10 != 0) throw new IllegalArgumentException("INVALID_IMEI");
        return value;
    }
    public static String serial(String input) {
        String value = normalizeDigits(input).toUpperCase(Locale.ROOT);
        if (value.isEmpty()) return null;
        if (value.length() > 160 || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("INVALID_SERIAL");
        return value;
    }
    public static String barcode(String input) {
        String value = normalizeDigits(input);
        if (value.isEmpty() || value.length() > 160 || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("INVALID_BARCODE");
        return value; // Keep leading zeroes. Never parse a barcode as a number.
    }
    public static BigDecimal positiveCost(BigDecimal input) {
        if (input == null || input.signum() <= 0) throw new IllegalArgumentException("INVALID_COST");
        BigDecimal value;
        try { value = input.setScale(4, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("INVALID_COST"); }
        if (value.precision() > 18) throw new IllegalArgumentException("INVALID_COST");
        return value;
    }
    public static BigDecimal average(BigDecimal totalCost, int quantity) {
        if (quantity <= 0) throw new IllegalArgumentException("INVALID_QUANTITY");
        return totalCost.divide(BigDecimal.valueOf(quantity), 4, RoundingMode.HALF_UP);
    }
}
