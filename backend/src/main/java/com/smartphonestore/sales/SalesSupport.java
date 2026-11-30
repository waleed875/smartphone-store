package com.smartphonestore.sales;

import com.smartphonestore.common.ApiException;
import com.smartphonestore.inventory.InventoryRules;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

final class SalesSupport {
    private SalesSupport() {}
    private static final BigDecimal MAX=new BigDecimal("99999999999999.9999");
    static ApiException invalid(String code){return new ApiException(HttpStatus.BAD_REQUEST,code,"تحقق من بيانات البيع والعميل والدفع.");}
    static ApiException conflict(String code){return new ApiException(HttpStatus.CONFLICT,code,"تعذر إتمام البيع لأن البيانات أو المخزون تغيرت. أعد تحميل الشاشة.");}
    static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","السجل المطلوب غير موجود.");}
    static void validate(Validator validator,Object value){if(value==null||!validator.validate(value).isEmpty())throw invalid("INVALID_SALE_INPUT");}
    static String text(String value){return value==null?"":value.strip();}
    static String phone(String input){String v=InventoryRules.normalizeDigits(text(input)).replaceAll("[\\s().-]","");if(!v.isEmpty()&&!v.matches("\\+?[0-9]{5,20}"))throw invalid("INVALID_PHONE");return v;}
    static BigDecimal money(BigDecimal value,boolean zero){if(value==null||value.signum()<0||(!zero&&value.signum()==0)||value.compareTo(MAX)>0)throw invalid("INVALID_AMOUNT");try{return value.setScale(4,RoundingMode.UNNECESSARY);}catch(ArithmeticException e){throw invalid("INVALID_AMOUNT_PRECISION");}}
    /**
     * Allocate a partial refund without ever rounding the last sale unit to zero.
     * Completed invoices reserve a minimum of 0.0001 per sold unit; each return
     * leaves this minimum for all units that have not yet been returned.
     * The last return receives the exact remainder (conservation of revenue).
     */
    static BigDecimal returnRevenueShare(BigDecimal original,BigDecimal returned,
            int sold,int already,int requested){
        if(original==null||returned==null||sold<=0||already<0||already>=sold||
           requested<=0||requested>sold-already)throw invalid("INVALID_RETURN_ALLOCATION");
        final BigDecimal unit=new BigDecimal("0.0001");
        final int remainingQty=sold-already;
        BigDecimal remaining=original.subtract(returned);
        BigDecimal minRefund=unit.multiply(BigDecimal.valueOf(requested));
        BigDecimal reserved=unit.multiply(BigDecimal.valueOf(remainingQty-requested));
        BigDecimal maxRefund=remaining.subtract(reserved);
        if(maxRefund.compareTo(minRefund)<0)
            throw conflict("INVALID_REMAINING_RETURN_VALUE");
        if(requested==remainingQty)return remaining;
        BigDecimal proportional=original.multiply(BigDecimal.valueOf(requested))
            .divide(BigDecimal.valueOf(sold),4,RoundingMode.HALF_UP);
        return proportional.max(minRefund).min(maxRefund);
    }

    static String fingerprint(String... fields){try{MessageDigest md=MessageDigest.getInstance("SHA-256");for(String f:fields){byte[] b=f.getBytes(StandardCharsets.UTF_8);md.update((b.length+":").getBytes(StandardCharsets.US_ASCII));md.update(b);}return HexFormat.of().formatHex(md.digest());}catch(Exception e){throw new IllegalStateException(e);}}
    static void lockKey(JdbcTemplate db,String scope,UUID key){if(key==null)throw invalid("IDEMPOTENCY_KEY_REQUIRED");db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(RowCallbackHandler)r->{},scope+":"+key);}
}
