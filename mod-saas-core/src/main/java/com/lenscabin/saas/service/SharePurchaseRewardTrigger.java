package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 「好友首次购买」奖励的统一触发点（2026-11-17，LC-SHARE-FIRSTBUY-1117）。
 *
 * <p><b>为什么要单独一个 trigger 类</b>：订单置 PAID 的地方散落在
 * 微信支付回调（site-api）、支付通知控制器（site-api）、门店确认收款（merchant）
 * 等多处。每处都直接写发券逻辑会重复且容易漏 —— 全部改调这一个方法。</p>
 *
 * <p><b>绝不影响主链路</b>：发券失败只记 warn，订单状态照走。
 * 支付成功是钱的事，比发券重要得多。</p>
 */
@Service
public class SharePurchaseRewardTrigger {

    private static final Logger log = LoggerFactory.getLogger(SharePurchaseRewardTrigger.class);

    /** 视为「已购买」的订单状态 */
    private static final List<String> PAID_STATUSES =
            List.of("PAID", "SHIPPED", "DELIVERED", "PROCESSING", "PENDING_PROCESS",
                    "PENDING_DELIVERY", "COMPLETED");

    private final SharePurchaseRewardService rewardService;
    private final OrderRepository orderRepo;
    private final UserRepository userRepo;

    public SharePurchaseRewardTrigger(SharePurchaseRewardService rewardService,
                                      OrderRepository orderRepo,
                                      UserRepository userRepo) {
        this.rewardService = rewardService;
        this.orderRepo = orderRepo;
        this.userRepo = userRepo;
    }

    /**
     * 订单支付成功后调用：判断是不是好友首单，是则给分享人发 ¥30 券。
     *
     * @param siteOrderId 配镜单ID（{@code lc_spectacle_order.id}），用于台账追溯
     * @param orderNo     前台订单号（{@code lc_order.order_no}），用它反查买家
     */
    public void onOrderPaid(Long siteOrderId, String orderNo) {
        try {
            if (orderNo == null || orderNo.isBlank()) return;
            var opt = orderRepo.findByOrderNo(orderNo);
            if (opt.isEmpty()) return;
            Order order = opt.get();
            Long buyerId = order.getUserId();
            if (buyerId == null) return;

            User buyer = userRepo.findById(buyerId).orElse(null);
            if (buyer == null || buyer.getInviteBy() == null) {
                // 不是通过分享进来的，没有分享人
                return;
            }

            // 首单判定：该买家已支付订单数（含本单）。只有恰好 1 单才是首单。
            // 注意：本方法在订单状态已置 PAID 之后调用，所以计数天然含本单。
            long paidCount = orderRepo.countByUserIdAndStatusIn(buyerId, PAID_STATUSES);
            if (paidCount != 1L) {
                if (paidCount > 1) {
                    log.info("[SharePurchaseReward] 非首单不触发 buyer={} 已支付订单数={}", buyerId, paidCount);
                }
                return;
            }

            Map<String, Object> r = rewardService.reward(order.getSiteId(), buyerId, paidCount, siteOrderId);
            if (Boolean.TRUE.equals(r.get("issued"))) {
                log.info("[SharePurchaseReward] 好友首购奖励已发放 buyer={} order={} amount={}",
                        buyerId, orderNo, r.get("amount"));
            }
        } catch (Exception e) {
            // 发券失败绝不影响订单/支付主链路
            log.warn("[SharePurchaseReward] 首购奖励触发失败（不影响主链路）orderNo={}: {}",
                    orderNo, e.getMessage());
        }
    }
}
