package com.lenscabin.common.repository;
import com.lenscabin.common.entity.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface CouponRepository extends JpaRepository<Coupon, Long> {
    List<Coupon> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<Coupon> findByStoreIdAndStatus(Long storeId, String status);
}