package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.entity.ShareInviteReward;
import com.lenscabin.common.entity.SharePurchaseReward;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.ShareInviteRewardRepository;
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
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 分享拉新奖励（2026-11-17）：分享人把小程序分享给好友，好友授权登录成功
 * （手机号绑定完成），分享人获得一张 ¥10 无门槛券。
 *
 * <h3>设计要点</h3>
 * <ul>
 *   <li><b>幂等硬闸门</b>：{@code lc_share_invite_reward (inviter_id, invitee_id)} 唯一键。
 *       同一个被邀请人只能给同一个分享人贡献一次奖励；先查一次只是让正常路径不撞索引。</li>
 *   <li><b>REQUIRES_NEW</b>：发券挂在登录链路上，绝不能因为发券失败把登录搞挂。
 *       独立事务 + 调用方 try/catch，两层保险。</li>
 *   <li><b>发放量原子递增</b>：走 {@code incIssued}（与券核销 incUsed 同一铁律），
 *       限量模板不可能超发；本模板默认不限量（total_quantity=0）。</li>
 *   <li><b>模板券自举</b>：按固定券号 {@code SHARE_INVITE_10} 查找，找不到才创建。
 *       发版时会在生产手工 INSERT 一条，代码自举只是兜底。</li>
 * </ul>
 */
@Service
public class ShareInviteRewardService {

    private static final Logger log = LoggerFactory.getLogger(ShareInviteRewardService.class);

    /** 系统券模板券号（幂等锚点，勿改） */
    public static final String TEMPLATE_COUPON_NO = "SHARE_INVITE_10";

    /** 单次奖励面额 */
    public static final BigDecimal REWARD_AMOUNT = new BigDecimal("10.00");

    private final ShareInviteRewardRepository rewardRepo;
    private final CouponRepository couponRepo;
    private final CouponRecordRepository recordRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final UserRepository userRepo;
    // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：首购奖励统计用
    private final com.lenscabin.common.repository.SharePurchaseRewardRepository sharePurchaseRewardRepo;

    public ShareInviteRewardService(ShareInviteRewardRepository rewardRepo,
                                    CouponRepository couponRepo,
                                    CouponRecordRepository recordRepo,
                                    StoreMemberRepository storeMemberRepo,
                                    UserRepository userRepo,
                                    com.lenscabin.common.repository.SharePurchaseRewardRepository sharePurchaseRewardRepo) {
        this.rewardRepo = rewardRepo;
        this.couponRepo = couponRepo;
        this.recordRepo = recordRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.userRepo = userRepo;
        this.sharePurchaseRewardRepo = sharePurchaseRewardRepo;
    }

    /**
     * 被邀请人授权成功后发放奖励（幂等，可安全重复调用）。
     *
     * @return {issued:bool, reason?, amount, couponRecordId}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Map<String, Object> reward(Long storeId, Long inviterId, Long inviteeId) {
        Map<String, Object> r = new HashMap<>();
        r.put("issued", false);

        if (inviterId == null || inviteeId == null || inviterId.equals(inviteeId)) {
            r.put("reason", "INVALID");
            return r;
        }
        if (rewardRepo.findByInviterIdAndInviteeId(inviterId, inviteeId).isPresent()) {
            r.put("reason", "ALREADY_REWARDED");
            return r;
        }
        // 被邀请人已给任何人贡献过奖励 → 不再算新邀请（inviteBy 首次锁定后不可覆盖，
        // 此处是防御并发/历史脏数据的双保险）
        if (rewardRepo.existsByInviteeId(inviteeId)) {
            r.put("reason", "ALREADY_REWARDED");
            return r;
        }
        if (userRepo.findById(inviterId).isEmpty()) {
            r.put("reason", "INVITER_NOT_FOUND");
            return r;
        }

        Long effectiveStoreId = storeId == null ? 1L : storeId;

        // 分享人会员档：券记录挂在 store member 维度上，没有就补建（防止老用户没会员档时发不出）
        StoreMember inviterMember = storeMemberRepo.findByStoreIdAndUserId(effectiveStoreId, inviterId).orElse(null);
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

        // 券模板（自举兜底：正常应发版前已在库里 INSERT）
        Coupon tpl = ensureTemplate(effectiveStoreId);

        // 发券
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

        ShareInviteReward rw = new ShareInviteReward();
        rw.setStoreId(effectiveStoreId);
        rw.setInviterId(inviterId);
        rw.setInviteeId(inviteeId);
        rw.setCouponId(tpl.getId());
        rw.setCouponRecordId(rec.getId());
        rw.setRewardAmount(REWARD_AMOUNT);
        rw.setStatus("ISSUED");
        rw.setCreatedAt(LocalDateTime.now());
        rewardRepo.save(rw); // 并发重复时撞唯一键整事务回滚，由调用方捕获

        r.put("issued", true);
        r.put("amount", REWARD_AMOUNT);
        r.put("couponRecordId", rec.getId());
        log.info("[ShareReward] 分享拉新发券成功 inviter={} invitee={} couponRecord={} ¥{}",
                inviterId, inviteeId, rec.getId(), REWARD_AMOUNT);
        return r;
    }

    /** 查询某用户的奖励明细（小程序「分享有礼」页） */
    @Transactional(readOnly = true)
    public Map<String, Object> summary(Long inviterUserId, Long storeId) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long effectiveStoreId = storeId == null ? 1L : storeId;
        var rewards = rewardRepo.findByInviterIdOrderByCreatedAtDesc(inviterUserId);
        var items = new java.util.ArrayList<Map<String, Object>>();
        for (ShareInviteReward rw : rewards) {
            Map<String, Object> m = new LinkedHashMap<>();
            User invitee = userRepo.findById(rw.getInviteeId()).orElse(null);
            if (invitee != null) {
                m.put("inviteeId", invitee.getId());
                m.put("name", invitee.getNickname() != null && !invitee.getNickname().isBlank()
                        ? invitee.getNickname() : "微信好友");
                m.put("avatar", invitee.getAvatar() != null ? invitee.getAvatar() : "");
            } else {
                m.put("inviteeId", rw.getInviteeId());
                m.put("name", "微信好友");
                m.put("avatar", "");
            }
            m.put("amount", rw.getRewardAmount());
            m.put("couponRecordId", rw.getCouponRecordId());
            m.put("status", rw.getStatus());
            m.put("createdAt", rw.getCreatedAt() != null ? rw.getCreatedAt().toString() : "");
            items.add(m);
        }
        r.put("success", true);
        r.put("rewardAmount", REWARD_AMOUNT);
        r.put("couponCount", items.size());
        r.put("rewards", items);

        // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：叠加「好友首购得 ¥30 券」的统计
        try {
            var purchaseRewards = sharePurchaseRewardRepo
                    .findByInviterIdOrderByCreatedAtDesc(inviterUserId);
            var purchaseItems = new java.util.ArrayList<Map<String, Object>>();
            for (SharePurchaseReward pw : purchaseRewards) {
                Map<String, Object> m = new LinkedHashMap<>();
                User invitee = userRepo.findById(pw.getInviteeId()).orElse(null);
                m.put("inviteeId", pw.getInviteeId());
                m.put("name", invitee != null && invitee.getNickname() != null
                        && !invitee.getNickname().isBlank() ? invitee.getNickname() : "微信好友");
                m.put("amount", pw.getRewardAmount());
                m.put("couponRecordId", pw.getCouponRecordId());
                m.put("status", pw.getStatus());
                m.put("createdAt", pw.getCreatedAt() != null ? pw.getCreatedAt().toString() : "");
                purchaseItems.add(m);
            }
            r.put("purchaseRewardAmount", com.lenscabin.saas.service.SharePurchaseRewardService.REWARD_AMOUNT);
            r.put("purchaseCouponCount", purchaseItems.size());
            r.put("purchaseRewards", purchaseItems);
        } catch (Exception e) {
            log.warn("[ShareReward] 首购奖励统计失败: {}", e.getMessage());
        }
        return r;
    }

    /** 券模板查找，缺则自举创建（兜底路径；表无 coupon_no 唯一键，极小概率并发双建，无害） */
    private Coupon ensureTemplate(Long storeId) {
        return couponRepo.findByStoreIdAndCouponNo(storeId, TEMPLATE_COUPON_NO).orElseGet(() -> {
            log.warn("[ShareReward] 券模板 {} 不存在，自动创建（正常应在发版时手工 INSERT）", TEMPLATE_COUPON_NO);
            Coupon c = new Coupon();
            c.setStoreId(storeId);
            c.setTitle("分享好友奖励券");
            c.setCouponNo(TEMPLATE_COUPON_NO);
            c.setCouponType("NO_THRESHOLD"); // ¥10 无门槛
            c.setDiscountAmount(REWARD_AMOUNT);
            c.setThresholdAmount(BigDecimal.ZERO);
            c.setChannel("ALL");
            c.setApplicableScope("ALL");
            c.setTotalQuantity(0);   // 不限量
            c.setLimitPerPerson(0);  // 不走常规领取通道（本服务直插记录，无每人限领概念）
            c.setStartTime(LocalDateTime.now());
            c.setEndTime(null);      // 长期有效
            c.setStatus("ACTIVE");
            c.setRemark("系统券：小程序分享好友授权成功自动发放（勿下架，下架等于停活动）");
            return couponRepo.save(c);
        });
    }
}
