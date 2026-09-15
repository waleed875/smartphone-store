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
    static String fingerprint(String... fields){try{MessageDigest md=MessageDigest.getInstance("SHA-256");for(String f:fields){byte[] b=f.getBytes(StandardCharsets.UTF_8);md.update((b.length+":").getBytes(StandardCharsets.US_ASCII));md.update(b);}return HexFormat.of().formatHex(md.digest());}catch(Exception e){throw new IllegalStateException(e);}}
    static void lockKey(JdbcTemplate db,String scope,UUID key){if(key==null)throw invalid("IDEMPOTENCY_KEY_REQUIRED");db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(RowCallbackHandler)r->{},scope+":"+key);}
}
