package com.lenscabin.common.repository;
import com.lenscabin.common.entity.CouponRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;
public interface CouponRecordRepository extends JpaRepository<CouponRecord, Long> {
    List<CouponRecord> findByMemberIdOrderByClaimedAtDesc(Long memberId);
    List<CouponRecord> findByCouponId(Long couponId);
    List<CouponRecord> findByStoreIdOrderByClaimedAtDesc(Long storeId);
    List<CouponRecord> findByOrderId(Long orderId);

    /**
     * ★ 2026-10-22 新增：券核销的原子 UPDATE（幂等，防重复核销）。
     *
     * <p><b>为什么要原子 UPDATE</b>：原来是「查 status=AVAILABLE → 改实体 → save」的读-判-写，
     * 店员双击「确认开单」或两台设备同时提交，两个请求都会读到 AVAILABLE，
     * 一张券被抵两次钱。这里把「可用」判定放进 WHERE：影响 0 行 = 券已被核销/已过期/不属于该会员，
     * 调用方必须拒绝整单，<b>不许当成功</b>。</p>
     *
     * <p><b>order_id 语义</b>：本列指 {@code lc_spectacle_order.id}（配镜单主键），
     * 不是前台订单 {@code lc_order.id}。两张表自增序列独立、数值经常撞号，
     * 查账时必须按同一张表比对（见规矩 144）。</p>
     *
     * <p><b>member_id / store_id 一起校验</b>：不做「券 id 对就行」的宽松匹配 ——
     * 券记录 id 是自增的，猜一个号就能核销别人的券。</p>
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE lc_coupon_record SET status = 'USED', order_id = :orderId, "
            + " used_amount = :amt, used_at = NOW() "
            + " WHERE id = :id AND member_id = :memberId AND store_id = :storeId "
            + "   AND status = 'AVAILABLE'",
            nativeQuery = true)
    int redeem(@Param("id") Long id, @Param("memberId") Long memberId,
               @Param("storeId") Long storeId, @Param("orderId") Long orderId,
               @Param("amt") BigDecimal amt);

    /**
     * 该订单已核销的券面抵扣合计。
     *
     * <p>出付款码时要按「实收 − 已抵扣」出码，重入（补码）路径不能重复核销，
     * 所以金额一律<strong>回查账本</strong>而不是读请求参数 —— 账本是唯一事实来源。</p>
     */
    @Query(value = "SELECT IFNULL(SUM(used_amount),0) FROM lc_coupon_record "
            + " WHERE order_id = :orderId AND status = 'USED'", nativeQuery = true)
    BigDecimal sumUsedAmountByOrderId(@Param("orderId") Long orderId);
}
