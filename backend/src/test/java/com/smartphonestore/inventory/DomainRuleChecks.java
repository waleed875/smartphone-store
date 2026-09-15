package com.smartphonestore.inventory;
import java.math.BigDecimal;
import java.util.Objects;

/** Runs both without Maven and through the JUnit wrapper. No JVM -ea flag is needed. */
public final class DomainRuleChecks {
    private static int checks;
    private static void eq(Object expected,Object actual){if(!Objects.equals(expected,actual))throw new AssertionError("expected="+expected+" actual="+actual);checks++;}
    private static void rejects(String code,Runnable action){try{action.run();throw new AssertionError("Expected "+code);}catch(IllegalArgumentException e){eq(code,e.getMessage());}}
    public static void main(String[] args){run();}
    public static void run(){checks=0;
        eq("490154203237518",InventoryRules.imei("490154203237518"));
        eq("490154203237518",InventoryRules.imei(" 490154203237518 "));
        eq(null,InventoryRules.imei(" "));eq(null,InventoryRules.imei(null));
        eq("012",InventoryRules.normalizeDigits("\u0660\u0661\u0662"));
        eq("012",InventoryRules.normalizeDigits("\u06f0\u06f1\u06f2"));
        rejects("INVALID_IMEI",()->InventoryRules.imei("490154203237519"));
        rejects("INVALID_IMEI",()->InventoryRules.imei("49015420323751"));
        rejects("INVALID_IMEI",()->InventoryRules.imei("4901542032375180"));
        rejects("INVALID_IMEI",()->InventoryRules.imei("000000000000000"));
        rejects("INVALID_IMEI",()->InventoryRules.imei("49015A203237518"));
        eq("AB-001",InventoryRules.serial(" ab-001 "));
        eq(null,InventoryRules.serial(""));
        rejects("INVALID_SERIAL",()->InventoryRules.serial("A".repeat(161)));
        rejects("INVALID_SERIAL",()->InventoryRules.serial("AB\nCD"));
        eq("001234",InventoryRules.barcode("001234"));
        eq("001234",InventoryRules.barcode("\u0660\u0660\u0661\u0662\u0663\u0664"));
        rejects("INVALID_BARCODE",()->InventoryRules.barcode(""));
        rejects("INVALID_BARCODE",()->InventoryRules.barcode("12\t34"));
        eq(new BigDecimal("12.5000"),InventoryRules.positiveCost(new BigDecimal("12.5")));
        rejects("INVALID_COST",()->InventoryRules.positiveCost(BigDecimal.ZERO));
        rejects("INVALID_COST",()->InventoryRules.positiveCost(new BigDecimal("-1")));
        rejects("INVALID_COST",()->InventoryRules.positiveCost(new BigDecimal("1.00001")));
        rejects("INVALID_COST",()->InventoryRules.positiveCost(new BigDecimal("100000000000000")));
        eq(new BigDecimal("3.3333"),InventoryRules.average(new BigDecimal("10"),3));
        rejects("INVALID_QUANTITY",()->InventoryRules.average(BigDecimal.ONE,0));
        System.out.println("PASS: "+checks+" dependency-free domain checks.");
    }
}
