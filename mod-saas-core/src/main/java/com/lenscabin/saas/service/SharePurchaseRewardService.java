package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.entity.SharePurchaseReward;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.SharePurchaseRewardRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 分享有礼 —「好友首次购买」奖励（2026-11-17，LC-SHARE-FIRSTBUY-1117）。
 *
 * <p>规则：被邀请人（从分享链接进来的人）<b>首次购买</b>（首单支付成功）后，
 * 分享人获得一张 ¥30 优惠券。这条奖励与「授权登录得 ¥10 券」并行，各发各的。</p>
 *
 * <h3>触发时机</h3>
 * <p>挂在<b>订单支付成功</b>的那一刻（微信支付回调落 PAID / 门店确认收款），
 * 而不是下单时 —— 「购买成功」以钱到账为准，未付款不算。</p>
 *
 * <h3>三重校验</h3>
 * <ol>
 *   <li><b>必须有邀请关系</b>：{@code lc_user.invite_by} 非空（分享人是谁）；</li>
 *   <li><b>必须是首单</b>：该用户此前没有任何已支付订单（用订单数判定，
 *       不依赖前端传的 flag）；</li>
 *   <li><b>幂等</b>：唯一键 {@code uk_inviter_invitee (inviter_id, invitee_id)}，
 *       同一被邀请人只贡献一次首购奖励。</li>
 * </ol>
 *
 * <h3>与授权奖励的关系</h3>
 * <p>授权奖励（¥10）在 {@link ShareInviteRewardService}，两者表不同、唯一键独立，
 * 互不影响：同一对邀请关系可以先拿 ¥10（授权时），首单付款后再拿 ¥30。</p>
 */
@Service
public class SharePurchaseRewardService {

    private static final Logger log = LoggerFactory.getLogger(SharePurchaseRewardService.class);

    /** 首购奖励券模板券号（幂等锚点，勿改） */
    public static final String TEMPLATE_COUPON_NO = "SHARE_FIRST_BUY_30";

    /** 首购奖励面额 */
    public static final BigDecimal REWARD_AMOUNT = new BigDecimal("30.00");

    private final SharePurchaseRewardRepository rewardRepo;
    private final CouponRepository couponRepo;
    private final CouponRecordRepository recordRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final UserRepository userRepo;

    public SharePurchaseRewardService(SharePurchaseRewardRepository rewardRepo,
                                      CouponRepository couponRepo,
                                      CouponRecordRepository recordRepo,
                                      StoreMemberRepository storeMemberRepo,
                                      UserRepository userRepo) {
        this.rewardRepo = rewardRepo;
        this.couponRepo = couponRepo;
        this.recordRepo = recordRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.userRepo = userRepo;
    }

    /**
     * 好友首次购买 → 给分享人发 ¥30 券（幂等，可安全重复调用）。
     *
     * @param storeId       门店ID
     * @param inviteeUserId 购买者（被邀请人）用户ID
     * @param paidOrderCount 该用户<b>含本单在内</b>的已支付订单数；只有等于 1 才是首单
     * @param orderId       触发订单（lc_spectacle_order.id），用于台账追溯
     * @return {issued:bool, reason?, amount, couponRecordId}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Map<String, Object> reward(Long storeId, Long inviteeUserId, long paidOrderCount, Long orderId) {
        Map<String, Object> r = new HashMap<>();
        r.put("issued", false);

        if (inviteeUserId == null) {
            r.put("reason", "INVALID");
            return r;
        }
        User invitee = userRepo.findById(inviteeUserId).orElse(null);
        if (invitee == null || invitee.getInviteBy() == null) {
            // 没有邀请关系 = 不是通过分享进来的，不发
            r.put("reason", "NO_INVITER");
            return r;
        }
        Long inviterId = invitee.getInviteBy();
        if (inviterId.equals(inviteeUserId)) {
            r.put("reason", "SELF_INVITE");
            return r;
        }
        if (paidOrderCount != 1L) {
            // 不是首单（0 说明订单数没算对，>1 说明是老客）
            r.put("reason", paidOrderCount > 1 ? "NOT_FIRST_ORDER" : "NO_PAID_ORDER");
            return r;
        }
        if (rewardRepo.findByInviterIdAndInviteeId(inviterId, inviteeUserId).isPresent()) {
            r.put("reason", "ALREADY_REWARDED");
            return r;
        }
        if (userRepo.findById(inviterId).isEmpty()) {
            r.put("reason", "INVITER_NOT_FOUND");
            return r;
        }

        Long effectiveStoreId = storeId == null ? 1L : storeId;

        // 分享人会员档：没有就补建（防止老用户没会员档时发不出）
        StoreMember inviterMember = storeMemberRepo
                .findByStoreIdAndUserId(effectiveStoreId, inviterId).orElse(null);
        if (inviterMember == null) {
            inviterMember = new StoreMember();
            inviterMember.setStoreId(effectiveStoreId);
            inviterMember.setUserId(inviterId);
            inviterMember.setChannel("ONLINE");
            inviterMember.setMemberLevel("NORMAL");
            inviterMember.setPoints(0);
            inviterMember.setStatus("ACTIVE");
            inviterMember.setCreatedAt(LocalDateTime.now());
        }
        inviterMember.setLastVisitAt(LocalDateTime.now());
        inviterMember.setUpdatedAt(LocalDateTime.now());
        inviterMember = storeMemberRepo.save(inviterMember);

        Coupon tpl = ensureTemplate(effectiveStoreId);

        CouponRecord rec = new CouponRecord();
        rec.setCouponId(tpl.getId());
        rec.setMemberId(inviterMember.getId());
        rec.setStoreId(effectiveStoreId);
        rec.setStatus("AVAILABLE");
        rec.setClaimedAt(LocalDateTime.now());
        rec = recordRepo.save(rec);

        if (couponRepo.incIssued(tpl.getId()) == 0) {
            throw new IllegalStateException("券模板 " + TEMPLATE_COUPON_NO + " 已发完");
        }

        SharePurchaseReward rw = new SharePurchaseReward();
        rw.setStoreId(effectiveStoreId);
        rw.setInviterId(inviterId);
        rw.setInviteeId(inviteeUserId);
        rw.setOrderId(orderId);
        rw.setCouponId(tpl.getId());
        rw.setCouponRecordId(rec.getId());
        rw.setRewardAmount(REWARD_AMOUNT);
        rw.setStatus("ISSUED");
        rw.setCreatedAt(LocalDateTime.now());
        rewardRepo.save(rw); // 并发重复时撞唯一键整事务回滚，由调用方捕获

        r.put("issued", true);
        r.put("amount", REWARD_AMOUNT);
        r.put("couponRecordId", rec.getId());
        r.put("inviterId", inviterId);
        log.info("[SharePurchaseReward] 好友首购发券成功 inviter={} invitee={} order={} couponRecord={} ¥{}",
                inviterId, inviteeUserId, orderId, rec.getId(), REWARD_AMOUNT);
        return r;
    }

    /** 券模板查找，缺则自举创建（兜底路径；发版时会在生产手工 INSERT） */
    private Coupon ensureTemplate(Long storeId) {
        return couponRepo.findByStoreIdAndCouponNo(storeId, TEMPLATE_COUPON_NO).orElseGet(() -> {
            log.warn("[SharePurchaseReward] 券模板 {} 不存在，自动创建（正常应在发版时手工 INSERT）",
                    TEMPLATE_COUPON_NO);
            Coupon c = new Coupon();
            c.setStoreId(storeId);
            c.setTitle("好友首购奖励券");
            c.setCouponNo(TEMPLATE_COUPON_NO);
            c.setCouponType("NO_THRESHOLD"); // ¥30 无门槛
            c.setDiscountAmount(REWARD_AMOUNT);
            c.setThresholdAmount(BigDecimal.ZERO);
            c.setChannel("ALL");
            c.setApplicableScope("ALL");
            c.setTotalQuantity(0);   // 不限量
            c.setLimitPerPerson(0);
            c.setStartTime(LocalDateTime.now());
            c.setEndTime(null);      // 长期有效
            c.setStatus("ACTIVE");
            c.setRemark("系统券：邀请好友首次购买成功自动发放（勿下架，下架等于停活动）");
            return couponRepo.save(c);
        });
    }
}
