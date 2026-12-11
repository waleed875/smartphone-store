package com.smartphonestore.sales;

import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Independent discount-allocation properties; protects every line's minimum net price. */
class SalesDiscountAllocationTest {
    private static BigDecimal m(long units){return BigDecimal.valueOf(units,4);}
    private static SalesSupport.DiscountLine line(long gross,long minimum){
        return new SalesSupport.DiscountLine(m(gross),m(minimum));
    }

    @Test void proportionalRoundingCannotEraseTinyLastItem(){
        var lines=List.of(line(44,1),line(2,1));
        var result=SalesSupport.allocateDiscount(lines,m(35));
        assertEquals(List.of(m(34),m(1)),result);
        assertEquals(0,m(35).compareTo(result.get(0).add(result.get(1))));
        assertEquals(0,m(1).compareTo(lines.get(1).gross().subtract(result.get(1))));
    }

    @Test void skuMinimumPriceCapsItsShareAndMovesExtraDiscountToOtherSku(){
        var result=SalesSupport.allocateDiscount(List.of(
            line(100000,95000),line(100000,10000)),m(20000));
        assertEquals(List.of(m(5000),m(15000)),result);
    }

    @Test void impossibleDiscountOrPriceFailsBeforeAnyPosting(){
        assertThrows(ApiException.class,()->SalesSupport.allocateDiscount(
            List.of(line(2,1),line(1,1)),m(2)));
        assertThrows(ApiException.class,()->SalesSupport.allocateDiscount(
            List.of(line(1,2)),BigDecimal.ZERO));
        assertThrows(ApiException.class,()->SalesSupport.allocateDiscount(
            List.of(line(5,1)),m(-1)));
        assertThrows(ApiException.class,()->SalesSupport.allocateDiscount(
            List.of(),BigDecimal.ZERO));
    }

    @Test void tenThousandRandomizedInvoicesConserveExactDiscountsAndMinima(){
        Random random=new Random(20261130L);
        for(int attempt=0;attempt<10000;attempt++){
            int n=1+random.nextInt(8);
            List<SalesSupport.DiscountLine> lines=new ArrayList<>();
            int capacity=0;
            for(int i=0;i<n;i++){
                int gross=1+random.nextInt(350);
                int minimum=1+random.nextInt(gross);
                capacity+=gross-minimum;
                lines.add(line(gross,minimum));
            }
            int discount=random.nextInt(capacity+1);
            var shares=SalesSupport.allocateDiscount(lines,m(discount));
            assertEquals(lines.size(),shares.size());
            BigDecimal used=BigDecimal.ZERO;
            for(int i=0;i<n;i++){
                var share=shares.get(i);
                var original=lines.get(i);
                assertEquals(4,share.scale());
                assertTrue(share.signum()>=0);
                assertTrue(original.gross().subtract(share).compareTo(original.minimumNet())>=0,
                    "attempt="+attempt+" line="+i);
                used=used.add(share);
            }
            assertEquals(0,used.compareTo(m(discount)),"discount mismatch attempt="+attempt);
        }
    }

    @Test void deterministicallyReplayingAllocationProducesIdenticalShares(){
        var lines=List.of(line(19,1),line(2,1),line(37,7),line(9,8));
        var first=SalesSupport.allocateDiscount(lines,m(23));
        assertEquals(first,SalesSupport.allocateDiscount(lines,m(23)));
    }
}
