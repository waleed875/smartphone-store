package com.smartphonestore.sales;

import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Financial property tests: every returned unit must retain a positive refund and totals conserve exactly. */
class SalesMoneyAllocationTest {
    static BigDecimal b(String raw){return new BigDecimal(raw);}
    static void equal(String expected,BigDecimal actual){
        assertEquals(0,b(expected).compareTo(actual),expected+" != "+actual);
    }

    @Test void threeTinyUnitsReturnedSeparatelyNeverHaveZeroValue(){
        BigDecimal total=b("0.0004"),returned=BigDecimal.ZERO;
        BigDecimal first=SalesSupport.returnRevenueShare(total,returned,3,0,1);
        equal("0.0001",first);returned=returned.add(first);
        BigDecimal second=SalesSupport.returnRevenueShare(total,returned,3,1,1);
        equal("0.0001",second);returned=returned.add(second);
        BigDecimal last=SalesSupport.returnRevenueShare(total,returned,3,2,1);
        equal("0.0002",last);equal("0.0004",returned.add(last));
    }

    @Test void tinyProportionalHalfUpCannotStealLastCentFraction(){
        BigDecimal total=b("0.0003"),returned=BigDecimal.ZERO;
        for(int i=0;i<3;i++){
            var amount=SalesSupport.returnRevenueShare(total,returned,3,i,1);
            equal("0.0001",amount);returned=returned.add(amount);
        }
        equal("0.0003",returned);
    }

    @Test void refundsExactlyReconcileAcrossHundredsOfPartialReturnPaths(){
        for(int sold=1;sold<=25;sold++){
            for(int excess=0;excess<=35;excess++){
                BigDecimal total=BigDecimal.valueOf(sold+excess,4);
                for(int batch=1;batch<=sold;batch++){
                    BigDecimal returned=BigDecimal.ZERO;
                    int already=0;
                    while(already<sold){
                        int quantity=Math.min(batch,sold-already);
                        BigDecimal refund=SalesSupport.returnRevenueShare(total,returned,sold,already,quantity);
                        assertEquals(4,refund.scale());
                        assertTrue(refund.compareTo(BigDecimal.valueOf(quantity,4))>=0);
                        returned=returned.add(refund);
                        already+=quantity;
                        assertTrue(returned.compareTo(total)<=0);
                        assertTrue(total.subtract(returned)
                            .compareTo(BigDecimal.valueOf(sold-already,4))>=0);
                    }
                    assertEquals(0,total.compareTo(returned),
                            "sold="+sold+" excess="+excess+" batch="+batch);
                }
            }
        }
    }

    @Test void differentReturnPartitionOrdersConserveSameAmount(){
        for(int sold=2;sold<=40;sold++){
            BigDecimal total=BigDecimal.valueOf(sold+3L,4);
            for(int one=1;one<sold;one++){
                BigDecimal first=SalesSupport.returnRevenueShare(total,BigDecimal.ZERO,sold,0,one);
                BigDecimal second=SalesSupport.returnRevenueShare(total,first,sold,one,sold-one);
                assertEquals(0,total.compareTo(first.add(second)));
            }
        }
    }

    @Test void malformedReturnRequestsFailBeanValidationBeforeAnyPosting(){
        try(var factory=jakarta.validation.Validation.buildDefaultValidatorFactory()){
            var validator=factory.getValidator();
            var nullLine=new SalesAftercareDtos.SaleReturnRequest(true,null,"",
                java.util.Arrays.asList((SalesAftercareDtos.SaleReturnLineInput)null));
            assertFalse(validator.validate(nullLine).isEmpty(),
                "Null return line must be rejected at validation boundary");
            var huge=new SalesAftercareDtos.SaleReturnRequest(true,null,"",
                List.of(new SalesAftercareDtos.SaleReturnLineInput(
                    java.util.UUID.randomUUID(),1000001,List.of())));
            assertFalse(validator.validate(huge).isEmpty(),
                "Million-unit boundary must be enforced at input validation");
        }
    }

    @Test void impossibleOrInvalidRefundAllocationsRejectRatherThanCorruptTheLedger(){
        List<Runnable> bad=List.of(
            ()->SalesSupport.returnRevenueShare(b("1"),BigDecimal.ZERO,0,0,1),
            ()->SalesSupport.returnRevenueShare(b("1"),BigDecimal.ZERO,1,0,2),
            ()->SalesSupport.returnRevenueShare(b("1"),BigDecimal.ZERO,1,1,1),
            ()->SalesSupport.returnRevenueShare(b("0.0002"),b("0.0002"),3,1,1),
            ()->SalesSupport.returnRevenueShare(b("0.0002"),BigDecimal.ZERO,3,0,1)
        );
        for(Runnable call:bad)assertThrows(ApiException.class,call::run);
    }
}
