package com.smartphonestore.purchasing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Exact, pre-tax draft arithmetic. No stock or account posting happens here. */
public final class PurchaseMath {
    private PurchaseMath() {}
    private static final BigDecimal MAX = new BigDecimal("99999999999999.9999");
    public record Line(int quantity, BigDecimal unitCost) {}
    public record Totals(BigDecimal subtotal, BigDecimal discount, BigDecimal total) {}
    public static BigDecimal money(BigDecimal value, boolean allowZero) {
        if (value == null || value.signum() < 0 || (!allowZero && value.signum() == 0) || value.compareTo(MAX) > 0)
            throw new IllegalArgumentException("INVALID_PURCHASE_AMOUNT");
        try { return value.setScale(4, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("INVALID_PURCHASE_PRECISION"); }
    }
    public static Totals calculate(List<Line> lines, BigDecimal discount) {
        if (lines == null || lines.isEmpty() || lines.size() > 100)
            throw new IllegalArgumentException("INVALID_PURCHASE_LINES");
        BigDecimal sum = BigDecimal.ZERO;
        for (Line line : lines) {
            if (line == null || line.quantity() < 1 || line.quantity() > 1_000_000)
                throw new IllegalArgumentException("INVALID_PURCHASE_QUANTITY");
            sum = money(sum.add(money(line.unitCost(), false).multiply(BigDecimal.valueOf(line.quantity()))), false);
        }
        BigDecimal off = money(discount, true);
        if (off.compareTo(sum) > 0) throw new IllegalArgumentException("PURCHASE_DISCOUNT_TOO_LARGE");
        return new Totals(sum, off, sum.subtract(off));
    }
}
