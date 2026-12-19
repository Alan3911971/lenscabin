package com.lenscabin.common.repository;
import com.lenscabin.common.entity.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
public interface CouponRepository extends JpaRepository<Coupon, Long> {
    List<Coupon> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<Coupon> findByStoreIdAndStatus(Long storeId, String status);

    /** 按券号取模板（分享拉新等系统券用固定 couponNo 做幂等锚点，2026-11-17） */
    Optional<Coupon> findByStoreIdAndCouponNo(Long storeId, String couponNo);

    /**
     * 券模板「已发放数 +1」（2026-11-17 随分享拉新发券接入）。
     *
     * <p>与 {@link #incUsed} 同一铁律：{@code issued_quantity} 是发放闸门，
     * 读-改-写会丢更新，限量券可能超发。{@code total_quantity <= 0} 视为不限量。</p>
     */
    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query(value = "UPDATE lc_coupon SET issued_quantity = IFNULL(issued_quantity,0) + 1 "
            + " WHERE id = :id AND (total_quantity <= 0 OR issued_quantity < total_quantity)",
            nativeQuery = true)
    int incIssued(@Param("id") Long id);

    /**
     * 券模板「已使用数 +1」（2026-10-22 随券核销接入）。
     *
     * <p>为什么必须原子递增：{@code lc_coupon.used_quantity} 同时是「是否发完」的闸门
     * （预检里 {@code usedQuantity >= totalQuantity} 就判不可用）。读-改-写会丢更新，
     * 一张限量 100 的券可能被核销 120 次。</p>
     *
     * <p>{@code clearAutomatically=false}：调用点手里还有刚 flush 的订单实体，
     * clear 会把它踢出持久化上下文，后续 {@code setStatus("PAID")} 就落不了库。</p>
     */
    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query(value = "UPDATE lc_coupon SET used_quantity = IFNULL(used_quantity,0) + 1 "
            + " WHERE id = :id AND (total_quantity <= 0 OR used_quantity < total_quantity)",
            nativeQuery = true)
    int incUsed(@Param("id") Long id);

    /**
     * 券模板「已使用数 -1」（2026-10-22 随整单退货退券新增）。
     *
     * <p>{@code GREATEST(...,0)} 兜底：used_quantity 同时是发放闸门，
     * 万一被减成负数，{@code usedQuantity >= totalQuantity} 就恒 false，
     * 这张限量券会被无限发放 —— 宁可少减一次也不能越过 0。</p>
     */
    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query(value = "UPDATE lc_coupon SET used_quantity = GREATEST(IFNULL(used_quantity,0) - 1, 0) "
            + " WHERE id = :id", nativeQuery = true)
    int decUsed(@Param("id") Long id);
}