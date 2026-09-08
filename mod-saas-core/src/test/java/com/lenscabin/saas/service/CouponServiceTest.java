package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.*;
import java.math.BigDecimal;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CouponServiceTest {
    @Mock CouponRepository couponRepo;
    @Mock CouponRecordRepository recordRepo;
    @InjectMocks CouponService service;
    @BeforeEach void setup(){MockitoAnnotations.openMocks(this);}
    @Test void claim_activeCoupon_success(){
        Coupon c=new Coupon();c.setId(1L);c.setStatus("ACTIVE");c.setTotalQuantity(100);c.setIssuedQuantity(0);c.setLimitPerPerson(1);
        when(couponRepo.findById(1L)).thenReturn(Optional.of(c));
        when(recordRepo.findByCouponId(1L)).thenReturn(java.util.Collections.emptyList());
        when(recordRepo.save(any())).thenAnswer(i->i.getArgument(0));
        CouponRecord r=service.claim(1L,10L,1L);
        assertEquals(10L,r.getMemberId());assertEquals(1L,r.getStoreId());assertEquals("AVAILABLE",r.getStatus());
        verify(couponRepo).save(argThat(cc->((Coupon)cc).getIssuedQuantity()==1));
    }
    @Test void claim_soldOut_throws(){
        Coupon c=new Coupon();c.setId(1L);c.setStatus("ACTIVE");c.setTotalQuantity(1);c.setIssuedQuantity(1);
        when(couponRepo.findById(1L)).thenReturn(Optional.of(c));
        assertThrows(IllegalArgumentException.class,()->service.claim(1L,10L,1L));
    }
    @Test void useCoupon_fullReduction_success(){
        CouponRecord r=new CouponRecord();r.setId(1L);r.setCouponId(1L);r.setStatus("AVAILABLE");
        Coupon c=new Coupon();c.setId(1L);c.setCouponType("FULL_REDUCTION");c.setThresholdAmount(BigDecimal.valueOf(100));c.setDiscountAmount(BigDecimal.valueOf(20));c.setStatus("ACTIVE");
        when(recordRepo.findById(1L)).thenReturn(Optional.of(r));
        when(couponRepo.findById(1L)).thenReturn(Optional.of(c));
        BigDecimal discount=service.useCoupon(1L,100L,BigDecimal.valueOf(150));
        assertEquals(BigDecimal.valueOf(20),discount);assertEquals("USED",r.getStatus());
    }
}