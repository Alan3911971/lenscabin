package com.lenscabin.api.service;

import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 小程序下单时的券核销（2026-11-17）。
 *
 * <p><b>为什么单独一个 service</b>：{@code CouponRecordRepository.redeem} 是
 * {@code @Modifying} 的原子 UPDATE，必须在事务里执行；而下单主流程
 * （{@code ApiOrderController.create}）里夹着微信支付 HTTP 调用，不适合整方法开事务，
 * 所以只把核销这一步放进独立事务。</p>
 *
 * <p><b>返回 false 的语义</b>：券已被用过 / 不属于该会员 / 不是 AVAILABLE，
 * 调用方必须当失败处理并撤销整单，<b>不许当成功继续</b>（与商户端开单同一铁律）。</p>
 */
@Service
public class CouponRedeemService {

    private static final Logger log = LoggerFactory.getLogger(CouponRedeemService.class);

    private final CouponRecordRepository couponRecordRepo;
    private final CouponRepository couponRepo;

    public CouponRedeemService(CouponRecordRepository couponRecordRepo, CouponRepository couponRepo) {
        this.couponRecordRepo = couponRecordRepo;
        this.couponRepo = couponRepo;
    }

    /**
     * 核销一张券到指定配镜单。
     *
     * @param orderId 必须是 {@code lc_spectacle_order.id}（不是 {@code lc_order.id}，
     *                两表自增序列独立会撞号，见规矩 144）
     * @return true=核销成功；false=券已被占用，调用方须撤销订单
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean redeem(Long recordId, Long memberId, Long storeId, Long orderId, BigDecimal amount) {
        if (recordId == null || memberId == null || storeId == null || orderId == null) {
            return false;
        }
        try {
            // 核销前先记下券模板 id：redeem 带 clearAutomatically，之后实体不再停留在会话里
            Long couponId = couponRecordRepo.findById(recordId)
                    .map(CouponRecord::getCouponId).orElse(null);

            int rows = couponRecordRepo.redeem(recordId, memberId, storeId, orderId,
                    amount == null ? BigDecimal.ZERO : amount);
            if (rows == 0) {
                log.warn("[CouponRedeem] 核销未命中（券已用/不属于该会员） recordId={} memberId={} orderId={}",
                        recordId, memberId, orderId);
                return false;
            }
            // 模板「已使用数 +1」与券核销必须同源：漏掉它统计页的使用量会永远停在 0，
            // 且限量券的 used>=total 闸门失效（2026-11-17 实测发现）。
            if (couponId != null) {
                try {
                    couponRepo.incUsed(couponId);
                } catch (Exception ie) {
                    log.warn("[CouponRedeem] incUsed 失败 couponId={}: {}", couponId, ie.getMessage());
                }
            }
            log.info("[CouponRedeem] 券已核销 recordId={} memberId={} spectacleOrderId={} 抵扣={}",
                    recordId, memberId, orderId, amount);
            return true;
        } catch (Exception e) {
            log.error("[CouponRedeem] 核销异常 recordId={}: {}", recordId, e.getMessage());
            return false;
        }
    }

    /**
     * 取消订单时把本单核销的券退回（幂等）。
     *
     * <p>只退 {@code order_id = 本单} 且状态为 USED 的记录：订单重复取消、并发取消
     * 都不会把券刷多次；换一张单再退也退不动别人的券。</p>
     *
     * @return 实际退回的券张数
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public int restoreByOrder(Long spectacleOrderId) {
        if (spectacleOrderId == null) return 0;
        int restored = 0;
        for (CouponRecord rec : couponRecordRepo.findByOrderId(spectacleOrderId)) {
            if (!"USED".equals(rec.getStatus())) continue;
            try {
                if (couponRecordRepo.restore(rec.getId(), spectacleOrderId) > 0) {
                    restored++;
                    Long cid = rec.getCouponId();
                    if (cid != null) {
                        try { couponRepo.decUsed(cid); } catch (Exception ignore) { }
                    }
                }
            } catch (Exception e) {
                log.warn("[CouponRedeem] 退券失败 recordId={}: {}", rec.getId(), e.getMessage());
            }
        }
        if (restored > 0) {
            log.info("[CouponRedeem] 订单取消退券 {} 张 spectacleOrderId={}", restored, spectacleOrderId);
        }
        return restored;
    }
}
