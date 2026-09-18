package com.lenscabin.common.repository;
import com.lenscabin.common.entity.CouponRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface CouponRecordRepository extends JpaRepository<CouponRecord, Long> {
    List<CouponRecord> findByMemberIdOrderByClaimedAtDesc(Long memberId);
    List<CouponRecord> findByCouponId(Long couponId);
    List<CouponRecord> findByStoreIdOrderByClaimedAtDesc(Long storeId);
}