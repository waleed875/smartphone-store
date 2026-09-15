package com.smartphonestore.finance;

import com.smartphonestore.common.ApiException;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class FinanceSupport {
 private FinanceSupport(){}
 private static final BigDecimal MAX=new BigDecimal("99999999999999.9999");
 static ApiException invalid(String code){return new ApiException(HttpStatus.BAD_REQUEST,code,"تحقق من بيانات الصندوق أو المصروف.");}
 static ApiException conflict(String code){return new ApiException(HttpStatus.CONFLICT,code,"تعذر تنفيذ العملية المالية بسبب تغير الحالة. أعد تحميل الشاشة.");}
 static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","السجل المطلوب غير موجود.");}
 static void validate(Validator v,Object x){if(x==null||!v.validate(x).isEmpty())throw invalid("INVALID_FINANCE_INPUT");}
 static BigDecimal money(BigDecimal v,boolean zero){if(v==null||v.signum()<0||(!zero&&v.signum()==0)||v.compareTo(MAX)>0)throw invalid("INVALID_AMOUNT");try{return v.setScale(4,RoundingMode.UNNECESSARY);}catch(ArithmeticException e){throw invalid("INVALID_AMOUNT_PRECISION");}}
 static String text(String v){return v==null?"":v.strip();}
 static String fingerprint(String... fields){try{var md=MessageDigest.getInstance("SHA-256");for(String f:fields){byte[] b=f.getBytes(StandardCharsets.UTF_8);md.update((b.length+":").getBytes(StandardCharsets.US_ASCII));md.update(b);}return HexFormat.of().formatHex(md.digest());}catch(Exception e){throw new IllegalStateException(e);}}
 static void lock(JdbcTemplate db,String scope,UUID key){if(key==null)throw invalid("IDEMPOTENCY_KEY_REQUIRED");lockText(db,scope+":"+key);}
 static void lockText(JdbcTemplate db,String key){db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(RowCallbackHandler)r->{},key);}
}
