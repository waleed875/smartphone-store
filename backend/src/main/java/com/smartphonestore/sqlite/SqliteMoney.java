package com.smartphonestore.sqlite;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Exact financial values at four decimal places. Never stores money as SQLite REAL.
 * This class is an isolated SQLite migration component, not production accounting.
 */
public final class SqliteMoney {
    public static final int SCALE = 4;
    private static final BigDecimal MAX = new BigDecimal("99999999999999.9999");

    private SqliteMoney() {}

    public static long units(String decimalText) {
        if (decimalText == null) throw new IllegalArgumentException("MONEY_REQUIRED");
        final BigDecimal value;
        try {
            value = new BigDecimal(decimalText).setScale(SCALE, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException ex) {
            throw new IllegalArgumentException("INVALID_MONEY_PRECISION", ex);
        }
        if (value.signum() < 0 || value.compareTo(MAX) > 0) {
            throw new IllegalArgumentException("MONEY_OUT_OF_RANGE");
        }
        return value.movePointRight(SCALE).longValueExact();
    }

    public static BigDecimal decimal(long units) {
        return BigDecimal.valueOf(units, SCALE);
    }
}
