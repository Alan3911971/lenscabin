package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.saas.service.MemberWalletService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 售后结算：把顾客已经付出的「会员余额」和「券」各自退回原账户。
 *
 * <p><b>为什么要有这个类</b>（2026-10-22）：AI 开单 / 手动开单已经把券核销、余额扣成真实账目，
 * 但售后只有「微信原路退款」一条路。结果是：券白烧、余额留在店里、微信那部分还可能被多退
 * —— 因为退款单上的金额是整单口径，里面含券和余额。</p>
 *
 * <p><b>两个入口必须同一套算法</b>：店员端 App 售后审核（{@code /merchant/api/app/refund/audit}）
 * 和后台退款管理「确认收货」（{@code /merchant/refunds/receive/{id}}）。分别实现必然分裂，
 * 所以抽到这里，两边都注入本 service。</p>
 *
 * <p><b>三条硬口径</b>：</p>
 * <ol>
 *   <li><b>余额封顶退</b>：走 {@code MemberWalletService.refundCapped}，按「该单已扣 − 该单已退」
 *       封顶。重复确认收货、两个入口先后触发，都不会多退一分钱。</li>
 *   <li><b>整单退货才退券</b>：券是整单权益，部分退款视为已消耗。恢复语句带
 *       {@code order_id + status='USED'} 双条件，退过的不会再退。</li>
 *   <li><b>不凭空造钱</b>：退款额扣掉余额与券面额后剩下的，才是支付渠道该退的钱，
 *       由调用方决定走微信退款还是线下。本 service 只算不动渠道。</li>
 * </ol>
 */
@Service
public class AfterSaleSettlementService {

    private static final Logger log = LoggerFactory.getLogger(AfterSaleSettlementService.class);

    private final MemberWalletService walletService;
    private final CouponRecordRepository couponRecordRepo;
    private final CouponRepository couponRepo;
    private final StoreMemberRepository memberRepo;

    public AfterSaleSettlementService(MemberWalletService walletService,
                                      CouponRecordRepository couponRecordRepo,
                                      CouponRepository couponRepo,
                                      StoreMemberRepository memberRepo) {
        this.walletService = walletService;
        this.couponRecordRepo = couponRecordRepo;
        this.couponRepo = couponRepo;
        this.memberRepo = memberRepo;
    }

    /**
     * 结算一张售后单。幂等：重复调用不会多退余额、不会重复退券。
     *
     * @param rf      售后单（需已有 refundAmount）
     * @param so      关联配镜单
     * @param storeId 当前门店（订单无 storeId 时兜底用）
     * @return 结算构成：balanceRefund / balanceBonus / balanceCash / couponRestored /
     *         cashPending（渠道待退）/ walletSkipped / couponWholeOrderOnly
     */
    @Transactional
    public Map<String, Object> settle(StoreRefund rf, SpectacleOrder so, Long storeId) {
        Map<String, Object> m = new LinkedHashMap<>();
        BigDecimal amount = rf.getRefundAmount() == null ? BigDecimal.ZERO : rf.getRefundAmount();
        if (amount.compareTo(BigDecimal.ZERO) < 0) amount = BigDecimal.ZERO;
        Long effStoreId = so.getStoreId() != null ? so.getStoreId() : storeId;

        // ---- ① 余额原路退回 ----
        Long memberId = so.getMemberId();
        if (memberId == null && effStoreId != null && rf.getCustomerPhone() != null
                && !rf.getCustomerPhone().trim().isEmpty()) {
            StoreMember sm = memberRepo
                    .findByStoreIdAndPhone(effStoreId, rf.getCustomerPhone().trim()).orElse(null);
            if (sm != null) memberId = sm.getId();
        }
        BigDecimal balanceRefund = BigDecimal.ZERO;
        BigDecimal skippedByBalance = amount;
        if (memberId != null && amount.compareTo(BigDecimal.ZERO) > 0) {
            MemberWalletService.RefundOutcome out =
                    walletService.refundCapped(memberId, effStoreId, amount, so.getId());
            balanceRefund = out.applied;
            skippedByBalance = out.skipped;
            m.put("balanceBonus", out.bonus);
            m.put("balanceCash", out.cash);
        }
        m.put("balanceRefund", balanceRefund);
        m.put("walletSkipped", skippedByBalance);

        // ---- ② 整单退货退券 ----
        BigDecimal actualPaid = so.getActualPayAmount() == null ? BigDecimal.ZERO : so.getActualPayAmount();
        boolean wholeOrder = amount.compareTo(BigDecimal.ZERO) > 0
                && (actualPaid.compareTo(BigDecimal.ZERO) <= 0 || amount.compareTo(actualPaid) >= 0);
        BigDecimal couponRestored = BigDecimal.ZERO;
        if (wholeOrder) {
            for (CouponRecord cr : couponRecordRepo.findByOrderId(so.getId())) {
                if (!"USED".equals(cr.getStatus() == null ? "" : cr.getStatus())) continue;
                if (couponRecordRepo.restore(cr.getId(), so.getId()) > 0) {
                    couponRepo.decUsed(cr.getCouponId());
                    couponRestored = couponRestored.add(
                            cr.getUsedAmount() == null ? BigDecimal.ZERO : cr.getUsedAmount());
                }
            }
        }
        m.put("couponRestored", couponRestored);
        m.put("couponWholeOrderOnly", !wholeOrder && amount.compareTo(BigDecimal.ZERO) > 0);

        // ---- ③ 剩下的钱只能走原收款渠道 ----
        BigDecimal cashPending = amount.subtract(balanceRefund).subtract(couponRestored)
                .max(BigDecimal.ZERO);
        m.put("cashPending", cashPending);

        log.info("[售后结算] 售后单#{} 订单={} 退款额={} 余额退回={} 券退回={} 待渠道退={}",
                rf.getId(), so.getId(), amount, balanceRefund, couponRestored, cashPending);
        return m;
    }

    /**
     * 渠道该退多少：退款额扣掉已退进钱包的余额与券面额，且不低于 0。
     *
     * <p>后台「确认收货」真正调微信退款时用它算金额。原来直接用退款单金额，
     * 在「券 + 余额 + 微信」混合支付的单子上会多退。</p>
     *
     * <p><b>注意</b>：本方法应在 {@link #settle} 之后调用，这样钱包退款流水已落库，
     * 读到的已退额是准的。</p>
     */
    public BigDecimal channelRefundAmount(StoreRefund rf, SpectacleOrder so) {
        BigDecimal amount = rf.getRefundAmount() == null ? BigDecimal.ZERO : rf.getRefundAmount();
        BigDecimal walletRefunded = so.getId() == null ? BigDecimal.ZERO
                : walletService.refundedByOrder(so.getId());
        BigDecimal couponUsed = so.getId() == null ? BigDecimal.ZERO
                : couponRecordRepo.sumUsedAmountByOrderId(so.getId());
        return amount.subtract(walletRefunded).subtract(couponUsed).max(BigDecimal.ZERO);
    }
}
