package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
@Service
public class CouponService {
    private final CouponRepository couponRepo; private final CouponRecordRepository recordRepo;
    public CouponService(CouponRepository couponRepo, CouponRecordRepository recordRepo){this.couponRepo=couponRepo;this.recordRepo=recordRepo;}
    @Transactional
    public CouponRecord claim(Long couponId, Long memberId, Long storeId){
        Coupon c=couponRepo.findById(couponId).orElse(null);
        if(c==null||!"ACTIVE".equals(c.getStatus())) throw new IllegalArgumentException("coupon inactive");
        if(c.getEndTime()!=null&&LocalDateTime.now().isAfter(c.getEndTime())) throw new IllegalArgumentException("expired");
        if(c.getTotalQuantity()>0&&c.getIssuedQuantity()>=c.getTotalQuantity()) throw new IllegalArgumentException("sold out");
        long claimed=recordRepo.findByCouponId(couponId).stream().filter(r->r.getMemberId().equals(memberId)).count();
        if(claimed>=c.getLimitPerPerson()) throw new IllegalArgumentException("limit reached");
        c.setIssuedQuantity(c.getIssuedQuantity()+1); couponRepo.save(c);
        CouponRecord r=new CouponRecord(); r.setCouponId(couponId); r.setMemberId(memberId); r.setStoreId(storeId);
        return recordRepo.save(r);
    }
    @Transactional
    public BigDecimal useCoupon(Long recordId, Long orderId, BigDecimal orderAmount){
        CouponRecord r=recordRepo.findById(recordId).orElse(null);
        if(r==null||!"AVAILABLE".equals(r.getStatus())) throw new IllegalArgumentException("unavailable");
        Coupon c=couponRepo.findById(r.getCouponId()).orElse(null);
        if(c==null) throw new IllegalArgumentException("not found");
        BigDecimal discount=BigDecimal.ZERO;
        switch(c.getCouponType()){
            case "FULL_REDUCTION": if(orderAmount.compareTo(c.getThresholdAmount())>=0) discount=c.getDiscountAmount(); break;
            case "DISCOUNT": discount=orderAmount.multiply(BigDecimal.ONE.subtract(c.getDiscountRate())).setScale(2,RoundingMode.HALF_UP); break;
            case "NO_THRESHOLD": discount=c.getDiscountAmount(); break;
        }
        if(discount.compareTo(BigDecimal.ZERO)<=0) throw new IllegalArgumentException("condition not met");
        r.setStatus("USED"); r.setOrderId(orderId); r.setUsedAmount(discount); r.setUsedAt(LocalDateTime.now());
        c.setUsedQuantity(c.getUsedQuantity()+1); couponRepo.save(c); recordRepo.save(r);
        return discount;
    }
}