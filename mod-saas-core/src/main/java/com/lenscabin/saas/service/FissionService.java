package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 297裂变核心服务（279模式：2人回本·7人成团·9人解锁分红）
 * <p>知遇会员：支付297元入会，礼包商品生成独立核销码，本人到店核销。</p>
 */
@Service
public class FissionService {
    private static final Logger log = LoggerFactory.getLogger(FissionService.class);

    /** 提现手续费率 1.3%：从申请金额中扣除，实际到账 = 申请额 × 98.7%（用户拍板 2026-10-16） */
    public static final BigDecimal WITHDRAW_FEE_RATE = new BigDecimal("0.013");

    private final FissionPlanRepository planRepo;
    private final FissionMemberRepository memberRepo;
    private final FissionRelationRepository relRepo;
    private final FissionRewardRepository rewardRepo;
    private final FissionTeamRepository teamRepo;
    private final FissionWithdrawRepository withdrawRepo;
    private final FissionVerifyCodeRepository verifyCodeRepo;
    private final FissionPlanProductRepository planProductRepo;
    private final UserRepository userRepo;
    private final UserOpenidBindRepository openidBindRepo;
    private final WechatTransferService wechatTransferService;

    public FissionService(FissionPlanRepository planRepo,
                          FissionMemberRepository memberRepo,
                          FissionRelationRepository relRepo,
                          FissionRewardRepository rewardRepo,
                          FissionTeamRepository teamRepo,
                          FissionWithdrawRepository withdrawRepo,
                          FissionVerifyCodeRepository verifyCodeRepo,
                          FissionPlanProductRepository planProductRepo,
                          UserRepository userRepo,
                          UserOpenidBindRepository openidBindRepo,
                          WechatTransferService wechatTransferService) {
        this.planRepo = planRepo;
        this.memberRepo = memberRepo;
        this.relRepo = relRepo;
        this.rewardRepo = rewardRepo;
        this.teamRepo = teamRepo;
        this.withdrawRepo = withdrawRepo;
        this.verifyCodeRepo = verifyCodeRepo;
        this.planProductRepo = planProductRepo;
        this.userRepo = userRepo;
        this.openidBindRepo = openidBindRepo;
        this.wechatTransferService = wechatTransferService;
    }

    /* ==================== 1. 297入会 ==================== */

    /**
     * 297入会：创建知遇会员、绑定推荐关系、结算直推奖励、生成核销码、加入成团
     * @param planId 活动ID
     * @param storeId 门店ID
     * @param userId 入会用户ID
     * @param orderNo 支付订单号
     * @param promoterId 推荐人用户ID（可为空）
     */
    @Transactional
    public Map<String, Object> joinMembership(Long planId, Long storeId, Long userId, String orderNo, Long promoterId) {
        FissionPlan plan = planRepo.findById(planId).orElseThrow(() -> new RuntimeException("活动不存在"));
        if (!"ACTIVE".equals(plan.getStatus())) throw new RuntimeException("活动已停用");

        // 防重复入会
        if (memberRepo.findByUserIdAndPlanId(userId, planId).isPresent()) {
            throw new RuntimeException("您已是知遇会员，请勿重复购买");
        }

        // 未显式带推荐人时，回退读取扫码锁定在 lc_user.invite_by 的邀请关系
        if (promoterId == null) {
            User inviter = userRepo.findById(userId).orElse(null);
            if (inviter != null && inviter.getInviteBy() != null && !inviter.getInviteBy().equals(userId)) {
                promoterId = inviter.getInviteBy();
            }
        }

        // 1. 创建知遇会员
        FissionMember member = new FissionMember();
        member.setUserId(userId);
        member.setStoreId(storeId);
        member.setPlanId(planId);
        member.setOrderNo(orderNo);
        member.setPromoterId(promoterId);
        member.setStatus("ACTIVE");
        memberRepo.save(member);

        // 2. 绑定推荐关系 + 结算直推奖励（仅直推）
        if (promoterId != null && !promoterId.equals(userId)) {
            FissionMember promoter = memberRepo.findByUserIdAndPlanId(promoterId, planId).orElse(null);
            if (promoter != null && "ACTIVE".equals(promoter.getStatus())) {
                settleDirectReward(plan, promoter, userId, orderNo);
            }
        }

        // 3. 生成礼包商品核销码
        generateVerifyCodes(plan, storeId, userId, orderNo);

        // 4. 加入成团（滑落补位）
        joinTeam(plan, storeId, userId, promoterId);

        // 5. 检查分红解锁
        checkDividendUnlock(plan, memberRepo.findByUserIdAndPlanId(userId, planId).get());

        Map<String, Object> result = new HashMap<>();
        result.put("memberId", member.getId());
        result.put("memberName", plan.getMemberName());
        result.put("status", "SUCCESS");
        return result;
    }

    /* ==================== 1.1 支付成功自动入会（支付回调调用） ==================== */

    /**
     * 支付回调触发的自动入会：订单命中活动礼包商品 → 直接入会。
     *
     * <p>2026-11-30 新增：此前全系统只有 {@code POST /api/v1/fission/join} 一个入会入口，
     * 微信/支付宝支付回调只改订单状态，导致顾客真付了 297 元却永远不是会员
     * （会员中心那句「支付成功后自动开通」是空话）。此方法做成幂等：
     * 同一用户同一活动重复回调只返回 ALREADY_MEMBER，不重复建会员、不重复发分润。</p>
     */
    @Transactional
    public Map<String, Object> autoJoinByOrder(Long planId, Long storeId, Long userId, String orderNo) {
        Map<String, Object> r = new HashMap<>();
        if (planId == null || userId == null) {
            r.put("status", "PARAM_MISSING");
            return r;
        }
        if (memberRepo.findByUserIdAndPlanId(userId, planId).isPresent()) {
            r.put("status", "ALREADY_MEMBER");
            return r;
        }
        FissionPlan plan = planRepo.findById(planId).orElse(null);
        if (plan == null || !"ACTIVE".equals(plan.getStatus())) {
            r.put("status", "PLAN_INACTIVE");
            return r;
        }
        Long promoterId = null;
        User u = userRepo.findById(userId).orElse(null);
        if (u != null && u.getInviteBy() != null && !u.getInviteBy().equals(userId)) {
            promoterId = u.getInviteBy();
        }
        try {
            Map<String, Object> joined = joinMembership(planId, storeId == null ? 1L : storeId, userId, orderNo, promoterId);
            joined.put("status", "SUCCESS");
            return joined;
        } catch (Exception e) {
            log.warn("[Fission] 支付后自动入会失败 userId={} planId={} order={} err={}", userId, planId, orderNo, e.getMessage());
            r.put("status", "FAIL");
            r.put("error", e.getMessage());
            return r;
        }
    }

    /* ==================== 2. 直推奖励（2人回本） ==================== */

    /**
     * 直推奖励。
     *
     * <p>2026-12-03 老板口径调整：<b>店主赚的是卖货分成的钱，不是拉人头的钱。</b>
     * 两级费率都配成 0 时，这里只记「我邀请了谁」的关系和直推人数，不发一分奖励。
     * 想恢复按人头奖励，把 lc_fission_plan.level1rate / level2rate 改回非 0 即可，代码不用动。
     *
     * <p>历史逻辑（费率非 0 时仍按原样生效）：第1/3/5人 20%，第2/4/6人 80%，两人累计回本。
     */
    private void settleDirectReward(FissionPlan plan, FissionMember promoter, Long inviteeId, String orderNo) {
        int directCount = promoter.getDirectCount() == null ? 0 : promoter.getDirectCount();
        directCount++;
        promoter.setDirectCount(directCount);

        // 推广关系与是否给钱无关，「我邀请了谁」始终要能展示
        FissionRelation rel = new FissionRelation();
        rel.setPromoterId(promoter.getUserId());
        rel.setInviteeId(inviteeId);
        rel.setStoreId(plan.getStoreId());
        rel.setLevel(1);
        relRepo.save(rel);

        BigDecimal r1 = plan.getLevel1Rate() == null ? BigDecimal.ZERO : plan.getLevel1Rate();
        BigDecimal r2 = plan.getLevel2Rate() == null ? BigDecimal.ZERO : plan.getLevel2Rate();
        if (r1.signum() == 0 && r2.signum() == 0) {
            memberRepo.save(promoter);
            return;
        }

        // 第奇数个 → level1Rate，第偶数个 → level2Rate
        BigDecimal rate = (directCount % 2 == 1) ? r1 : r2;
        BigDecimal reward = plan.getPrice().multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        // 记录奖励
        FissionReward fr = new FissionReward();
        fr.setPlanId(plan.getId());
        fr.setPromoterId(promoter.getUserId());
        fr.setOrderId(null);
        fr.setRewardAmount(reward);
        fr.setLevel(1);
        fr.setStatus("SETTLED");
        rewardRepo.save(fr);

        // 更新余额
        promoter.setTotalEarned(promoter.getTotalEarned().add(reward));
        promoter.setBalance(promoter.getBalance().add(reward));
        memberRepo.save(promoter);
    }

    /* ==================== 3. 7人成团 + 滑落补位 ==================== */

    /**
     * 成团算法：新会员优先加入推荐人团队，满则滑落上级，再公排；满员则团长拿奖金出局
     */
    @Transactional
    public void joinTeam(FissionPlan plan, Long storeId, Long userId, Long promoterId) {
        int teamSize = plan.getTeamSize() == null ? 7 : plan.getTeamSize();

        /* 2026-11-30（知遇会员成团口径修正）：
           推荐人自己还没当过团长（例如他入会时被公排进了别人的团）时，先由推荐人当团长开一个新团，
           新会员进他的团。否则公排会把直推的人一路塞进历史老团，7 人成团奖永远发给老团长，
           推荐人推荐满 6 人却一分钱成团奖都拿不到（实测：#84 直推 6 人，180 奖全给了历史团长 user9）。 */
        if (promoterId != null && !promoterId.equals(userId)) {
            FissionMember promoterMember = memberRepo.findByUserIdAndPlanId(promoterId, plan.getId()).orElse(null);
            if (promoterMember != null && "ACTIVE".equals(promoterMember.getStatus())
                    && findLeaderFormingTeam(plan.getId(), promoterId) == null) {
                FissionTeam leadTeam = new FissionTeam();
                leadTeam.setStoreId(storeId);
                leadTeam.setPlanId(plan.getId());
                leadTeam.setLeaderId(promoterId);
                leadTeam.setMemberIds(promoterId + "," + userId);
                leadTeam.setMemberCount(2);
                leadTeam.setStatus("FORMING");
                teamRepo.save(leadTeam);
                if (2 >= teamSize) completeTeam(leadTeam, plan);
                return;
            }
        }

        // 尝试找到可加入的团队：推荐人 → 上级 → 公排
        FissionTeam targetTeam = findTargetTeam(plan, userId, promoterId);

        if (targetTeam == null) {
            // 无团队可加入：自己创建新团队当团长
            FissionTeam newTeam = new FissionTeam();
            newTeam.setStoreId(storeId);
            newTeam.setPlanId(plan.getId());
            newTeam.setLeaderId(userId);
            newTeam.setMemberIds(String.valueOf(userId));
            newTeam.setMemberCount(1);
            newTeam.setStatus("FORMING");
            teamRepo.save(newTeam);
            return;
        }

        // 加入团队
        List<Long> members = parseMemberIds(targetTeam.getMemberIds());
        if (!members.contains(userId)) {
            members.add(userId);
            targetTeam.setMemberIds(members.stream().map(String::valueOf).collect(Collectors.joining(",")));
            targetTeam.setMemberCount(members.size());
            teamRepo.save(targetTeam);
        }

        // 判断是否满员成团
        if (targetTeam.getMemberCount() >= teamSize) {
            completeTeam(targetTeam, plan);
        }
    }

    /** 查找可加入的团队：推荐人团队 → 推荐人上级团队 → 公排 */
    private FissionTeam findTargetTeam(FissionPlan plan, Long userId, Long promoterId) {
        // 0. 没有推荐人：自己开团当团长，不进公排（否则自然流量会员一进来就被塞进别人的团）
        if (promoterId == null || promoterId.equals(userId)) {
            return null;
        }
        // 1. 推荐人的团队（推荐人是团长的未满团队）
        if (promoterId != null) {
            FissionTeam pTeam = findLeaderFormingTeam(plan.getId(), promoterId);
            if (pTeam != null) return pTeam;
            // 2. 推荐人的上级（推荐人的推荐人）
            FissionMember promoter = memberRepo.findByUserIdAndPlanId(promoterId, plan.getId()).orElse(null);
            if (promoter != null && promoter.getPromoterId() != null) {
                FissionTeam gpTeam = findLeaderFormingTeam(plan.getId(), promoter.getPromoterId());
                if (gpTeam != null) return gpTeam;
            }
        }
        // 3. 公排：找最早未满的团队
        List<FissionTeam> forming = teamRepo.findByPlanIdAndStatus(plan.getId(), "FORMING");
        for (FissionTeam t : forming) {
            if (!t.getLeaderId().equals(userId) && t.getMemberCount() < plan.getTeamSize()) {
                return t;
            }
        }
        return null;
    }

    /** 查找某用户作为团长的未满团队 */
    private FissionTeam findLeaderFormingTeam(Long planId, Long leaderId) {
        List<FissionTeam> teams = teamRepo.findByPlanIdAndStatusOrderByCreatedAtDesc(planId, "FORMING");
        for (FissionTeam t : teams) {
            if (t.getLeaderId().equals(leaderId) && t.getMemberCount() < 7) {
                return t;
            }
        }
        return null;
    }

    /** 成团：团长获得成团奖金，团队完成，团长出局重新创建团队 */
    @Transactional
    public void completeTeam(FissionTeam team, FissionPlan plan) {
        team.setStatus("COMPLETED");
        team.setCompletedAt(LocalDateTime.now());
        team.setBonusPaid(true);
        teamRepo.save(team);

        // 团长获得成团奖金
        // 2026-12-03：老板口径改为「店主只赚卖货分成的钱」，team_bonus 配 0 时只记成团次数、不发钱
        FissionMember leader = memberRepo.findByUserIdAndPlanId(team.getLeaderId(), plan.getId()).orElse(null);
        if (leader != null) {
            BigDecimal bonus = plan.getTeamBonus() == null ? BigDecimal.ZERO : plan.getTeamBonus();
            leader.setTeamCount(leader.getTeamCount() + 1);
            if (bonus.signum() > 0) {
                leader.setTotalEarned(leader.getTotalEarned().add(bonus));
                leader.setBalance(leader.getBalance().add(bonus));

                // 记录成团奖励
                FissionReward fr = new FissionReward();
                fr.setPlanId(plan.getId());
                fr.setPromoterId(leader.getUserId());
                fr.setOrderId(null);
                fr.setRewardAmount(bonus);
                fr.setLevel(0);
                fr.setStatus("SETTLED");
                rewardRepo.save(fr);
            }
            memberRepo.save(leader);

            // 检查分红解锁
            checkDividendUnlock(plan, leader);
        }

        // 团长出局：自动创建新团队重新排队（保留直推的2人滑落到新团队）
        FissionTeam newTeam = new FissionTeam();
        newTeam.setStoreId(team.getStoreId());
        newTeam.setPlanId(plan.getId());
        newTeam.setLeaderId(team.getLeaderId());
        newTeam.setMemberIds(String.valueOf(team.getLeaderId()));
        newTeam.setMemberCount(1);
        newTeam.setStatus("FORMING");
        teamRepo.save(newTeam);
    }

    /** 解析member_ids字符串 */
    private List<Long> parseMemberIds(String memberIds) {
        if (memberIds == null || memberIds.isBlank()) return new ArrayList<>();
        return Arrays.stream(memberIds.split(","))
                .filter(s -> !s.isBlank())
                .map(Long::parseLong)
                .collect(Collectors.toList());
    }

    /* ==================== 4. 核销码生成 ==================== */

    /** 为礼包中的每个商品生成独立核销码 */
    @Transactional
    public void generateVerifyCodes(FissionPlan plan, Long storeId, Long userId, String orderNo) {
        List<FissionPlanProduct> products = planProductRepo.findByPlanIdOrderBySortOrder(plan.getId());
        if (products.isEmpty()) {
            // 未配置礼包商品，不生成核销码
            return;
        }
        for (FissionPlanProduct pp : products) {
            FissionVerifyCode vc = new FissionVerifyCode();
            vc.setOrderNo(orderNo);
            vc.setUserId(userId);
            vc.setPlanId(plan.getId());
            vc.setProductId(pp.getProductId());
            vc.setProductName(pp.getProductName());
            vc.setCode(generateCode());
            vc.setStatus("UNUSED");
            vc.setValidType("LONG");
            verifyCodeRepo.save(vc);
        }
    }

    /** 生成8位核销码 */
    private String generateCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        Random r = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            sb.append(chars.charAt(r.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /** 核销：商家扫码/输码 */
    @Transactional
    public Map<String, Object> verifyCode(String code, Long storeId, Long staffId) {
        FissionVerifyCode vc = verifyCodeRepo.findByCode(code).orElseThrow(() -> new RuntimeException("核销码不存在"));
        if ("USED".equals(vc.getStatus())) throw new RuntimeException("该核销码已使用");
        if ("EXPIRED".equals(vc.getStatus())) throw new RuntimeException("该核销码已过期");
        vc.setStatus("USED");
        vc.setUsedAt(LocalDateTime.now());
        vc.setUsedStoreId(storeId);
        vc.setUsedStaffId(staffId);
        verifyCodeRepo.save(vc);

        Map<String, Object> result = new HashMap<>();
        result.put("productId", vc.getProductId());
        result.put("productName", vc.getProductName());
        result.put("userId", vc.getUserId());
        result.put("status", "USED");
        return result;
    }

    /* ==================== 5. 分红解锁 ==================== */

    /** 检查分红解锁：累计3个成团 或 直推满9人 */
    private void checkDividendUnlock(FissionPlan plan, FissionMember member) {
        int teams = member.getTeamCount() == null ? 0 : member.getTeamCount();
        int directs = member.getDirectCount() == null ? 0 : member.getDirectCount();
        int thresholdTeams = plan.getDividendThresholdTeams() == null ? 3 : plan.getDividendThresholdTeams();
        int thresholdInvites = plan.getDividendThresholdInvites() == null ? 9 : plan.getDividendThresholdInvites();
        if (teams >= thresholdTeams || directs >= thresholdInvites) {
            if (!Boolean.TRUE.equals(member.getDividendUnlocked())) {
                member.setDividendUnlocked(true);
                memberRepo.save(member);
            }
        }
    }

    /* ==================== 6. 提现 ==================== */

    /**
     * 申请提现（2026-12-02 改：只登记 + 冻结余额，不再自动打款）
     * <p>用户口径「走」母店审核模式：会员申请只落 PENDING，由母店/厂商在分成结算页审核，
     * 审核通过才真正发起微信商家转账（见 {@link #payWithdrawByAudit}）。
     * 余额在申请时即扣减（冻结语义），驳回或转账失败时退回。</p>
     */
    @Transactional
    public FissionWithdraw applyWithdraw(Long userId, Long storeId, Long planId, BigDecimal amount, String payMethod, String payAccount, String realName) {
        FissionPlan plan = planRepo.findById(planId).orElseThrow(() -> new RuntimeException("活动不存在"));
        FissionMember member = memberRepo.findByUserIdAndPlanId(userId, planId).orElseThrow(() -> new RuntimeException("您不是知遇会员"));

        BigDecimal withdrawMin = plan.getWithdrawMin() == null ? new BigDecimal("100") : plan.getWithdrawMin();
        if (amount.compareTo(withdrawMin) < 0) {
            throw new RuntimeException("最低提现" + withdrawMin + "元");
        }
        if (member.getBalance().compareTo(amount) < 0) {
            throw new RuntimeException("余额不足");
        }

        // 提现手续费 1.3%：从申请金额中扣除，实际到账 = amount - fee（用户拍板 2026-10-16）
        BigDecimal fee = amount.multiply(WITHDRAW_FEE_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal payAmount = amount.subtract(fee);
        if (payAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new RuntimeException("扣除手续费后可转账金额不足");
        }

        // 微信 transfer-bills 规则：转账金额 ≥2000 元必填收款人真实姓名（按实际转账金额判定）
        int amountCents = payAmount.multiply(new BigDecimal("100")).intValue();
        if (amountCents >= 200000 && (realName == null || realName.trim().isEmpty())) {
            throw new RuntimeException("提现金额 ≥2000 元，请填写收款人真实姓名");
        }

        // 取收款人小程序 openid 先校验一次，避免审核时才发现转不出去
        User user = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        String openid = resolveOpenid(user);
        if (openid == null || openid.isEmpty()) {
            throw new RuntimeException("未获取到用户 openid，无法发起转账");
        }

        // 冻结余额：申请即扣，驳回/转账失败退回
        member.setBalance(member.getBalance().subtract(amount));
        memberRepo.save(member);

        FissionWithdraw w = new FissionWithdraw();
        w.setUserId(userId);
        w.setStoreId(storeId);
        w.setPlanId(planId);
        w.setAmount(amount);
        w.setFeeAmount(fee);
        w.setStatus("PENDING");
        w.setPayMethod(payMethod == null ? "WECHAT" : payMethod);
        w.setPayAccount(payAccount);
        w.setRealName(realName);
        return withdrawRepo.save(w);
    }

    /**
     * 母店/厂商审核打款：真正发起微信商家转账（用户确认收款模式）
     * <p>只允许 PENDING；微信受理后把状态改成返回的中间态（避免重复点打款造成重复转账），
     * 只有微信 SUCCESS 才置 PAID，最终以 {@link #handleTransferNotify} 回调为准。</p>
     */
    public Map<String, Object> payWithdrawByAudit(Long withdrawId, String realNameOverride) {
        Map<String, Object> r = new LinkedHashMap<>();
        FissionWithdraw w = withdrawRepo.findById(withdrawId).orElse(null);
        if (w == null) {
            r.put("success", false);
            r.put("message", "提现记录不存在");
            return r;
        }
        if (!"PENDING".equals(w.getStatus())) {
            r.put("success", false);
            r.put("message", "状态是 " + w.getStatus() + "，不能再打款");
            return r;
        }
        if (w.getAmount() == null || w.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            r.put("success", false);
            r.put("message", "金额无效");
            return r;
        }
        User u = userRepo.findById(w.getUserId()).orElse(null);
        String openid = resolveOpenid(u);
        if (openid == null || openid.isEmpty()) {
            r.put("success", false);
            r.put("message", "该会员没有小程序 openid，无法转账");
            return r;
        }
        String realName = w.getRealName();
        if (realNameOverride != null && !realNameOverride.trim().isEmpty()) {
            realName = realNameOverride.trim();
        }
        // 转账金额 = 申请额 − 手续费（1.3%），手续费必须真扣，不能按申请额全额转出
        BigDecimal fee = w.getFeeAmount() != null
                ? w.getFeeAmount()
                : w.getAmount().multiply(WITHDRAW_FEE_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal payAmount = w.getAmount().subtract(fee);
        if (payAmount.compareTo(BigDecimal.ZERO) <= 0) {
            r.put("success", false);
            r.put("message", "扣除手续费后可转账金额不足");
            return r;
        }
        int cents = payAmount.movePointRight(2).intValue();
        // 微信按实际转账金额判定：≥2000 元必填真实姓名
        if (cents >= 200000 && (realName == null || realName.trim().isEmpty())) {
            r.put("success", false);
            r.put("message", "实付金额 ≥ 2000 元，微信要求收款人真实姓名");
            return r;
        }
        String outBillNo = "FW" + w.getStoreId() + w.getUserId() + w.getId();
        WechatTransferService.TransferResult tr;
        try {
            tr = wechatTransferService.transferToBalance(openid, outBillNo, cents, null,
                    "知遇会员佣金提现 #" + w.getId(),
                    (realName == null || realName.trim().isEmpty()) ? null : realName.trim());
        } catch (Exception e) {
            // 发起失败：状态保持 PENDING，余额仍冻结，可重试；失败原因留痕便于对账
            markPayFail(w, "发起转账异常：" + e.getMessage());
            r.put("success", false);
            r.put("message", "发起转账失败：" + e.getMessage() + "（记录仍待审核，可重试）");
            return r;
        }
        if (tr == null) {
            r.put("success", false);
            r.put("message", "微信没返回结果，请稍后重试或到商户平台确认是否已受理");
            return r;
        }
        String state = tr.state;
        boolean accepted = "ACCEPTED".equals(state) || "PROCESSING".equals(state)
                || "WAIT_USER_CONFIRM".equals(state) || "SUCCESS".equals(state);
        if (!accepted) {
            markPayFail(w, "微信拒绝：" + tr.raw);
            r.put("success", false);
            r.put("message", "微信拒绝了这次转账：" + tr.raw);
            r.put("state", state);
            return r;
        }

        w.setOutBillNo(outBillNo);
        w.setTransferBillNo(tr.transferBillNo);
        w.setTransferStatus(state);
        w.setPackageInfo(tr.packageInfo);
        if (realName != null && !realName.trim().isEmpty()) w.setRealName(realName.trim());
        w.setTransferSceneId("1005");
        if ("SUCCESS".equals(state)) {
            w.setStatus("PAID");
            w.setPaidAt(LocalDateTime.now());
        } else {
            // 受理中：改中间态，页面上不再出现打款按钮，防重复转账
            w.setStatus(state);
        }
        w.setAuditRemark("母店审核打款 " + LocalDateTime.now().withNano(0)
                + " 实付 " + payAmount + "（申请 " + w.getAmount() + " 扣手续费 " + fee + "）→ " + state);
        withdrawRepo.save(w);

        r.put("success", true);
        r.put("state", state);
        r.put("packageInfo", tr.packageInfo);
        if ("SUCCESS".equals(state)) {
            r.put("message", "已打款成功");
        } else if ("WAIT_USER_CONFIRM".equals(state)) {
            r.put("message", "已提交转账，等会员在微信里确认收款");
        } else {
            r.put("message", "微信已受理（" + state + "），到账结果以微信回调为准");
        }
        return r;
    }

    /** 取单条提现记录（确认收款闭环用） */
    public FissionWithdraw getWithdrawById(Long withdrawId) {
        return withdrawRepo.findById(withdrawId).orElse(null);
    }

    /**
     * 微信商家转账结果回调处理（由 FissionTransferNotifyController 调用，按 out_bill_no 幂等更新）
     * state 取值：ACCEPTED / PROCESSING / WAIT_USER_CONFIRM / SUCCESS / FAIL / CANCELLED
     */
    @Transactional
    public void handleTransferNotify(Map<String, String> notify) {
        if (notify == null) return;
        String outBillNo = notify.get("outBillNo");
        String state = notify.get("state");
        if (outBillNo == null || outBillNo.isEmpty()) return;
        FissionWithdraw w = withdrawRepo.findByOutBillNo(outBillNo);
        if (w == null) {
            log.warn("转账回调：未找到 out_bill_no={} 对应的提现记录", outBillNo);
            return;
        }
        if ("SUCCESS".equals(state)) {
            w.setStatus("PAID");
            w.setPaidAt(LocalDateTime.now());
        } else if ("FAIL".equals(state) || "CANCELLED".equals(state)) {
            // 转账失败/用户取消：退回余额
            w.setStatus("CANCELLED");
            FissionMember m = memberRepo.findByUserIdAndPlanId(w.getUserId(), w.getPlanId()).orElse(null);
            if (m != null) {
                m.setBalance(m.getBalance().add(w.getAmount()));
                memberRepo.save(m);
            }
        } else {
            // ACCEPTED / PROCESSING / WAIT_USER_CONFIRM 等中间态：原样记录
            w.setStatus(state);
        }
        withdrawRepo.save(w);
    }

    /** 提现审核：通过 */
    @Transactional
    public void approveWithdraw(Long withdrawId) {
        FissionWithdraw w = withdrawRepo.findById(withdrawId).orElseThrow(() -> new RuntimeException("提现记录不存在"));
        w.setStatus("PAID");
        w.setPaidAt(LocalDateTime.now());
        withdrawRepo.save(w);
    }

    /**
     * 取可用于商家转账的 openid。
     * <p>小程序登录把 openid 存在 {@code lc_user_openid_bind}（不写 lc_user.mini_openid），
     * 所以依次回退：mini_openid → openid 老字段 → 绑定表 WECHAT（取最近一次绑定）。</p>
     */
    private String resolveOpenid(User u) {
        if (u == null) return null;
        if (u.getMiniOpenid() != null && !u.getMiniOpenid().isEmpty()) return u.getMiniOpenid();
        if (u.getOpenid() != null && !u.getOpenid().isEmpty()) return u.getOpenid();
        try {
            String latest = null;
            for (UserOpenidBind b : openidBindRepo.findByUserIdOrderByCreatedAtAsc(u.getId())) {
                if ("WECHAT".equals(b.getMpType()) && b.getOpenid() != null && !b.getOpenid().isEmpty()) {
                    latest = b.getOpenid();
                }
            }
            return latest;
        } catch (Exception e) {
            log.warn("解析会员 openid 失败 userId={}: {}", u.getId(), e.getMessage());
            return null;
        }
    }

    /** 打款失败留痕：状态不动（仍 PENDING 可重试），把原因写进 audit_remark */
    private void markPayFail(FissionWithdraw w, String msg) {
        try {
            String m = msg == null ? "" : msg;
            if (m.length() > 180) m = m.substring(0, 180) + "…";
            w.setAuditRemark("打款失败 " + LocalDateTime.now().withNano(0) + "：" + m);
            withdrawRepo.save(w);
        } catch (Exception ignore) {
            log.warn("写打款失败原因失败 withdrawId={}", w.getId());
        }
    }

    /** 提现审核：拒绝并退回余额（只允许 PENDING，防止重复驳回重复退钱） */
    @Transactional
    public void rejectWithdraw(Long withdrawId, String remark) {
        FissionWithdraw w = withdrawRepo.findById(withdrawId).orElseThrow(() -> new RuntimeException("提现记录不存在"));
        if (!"PENDING".equals(w.getStatus())) {
            throw new RuntimeException("状态是 " + w.getStatus() + "，不能驳回");
        }
        FissionMember member = memberRepo.findByUserIdAndPlanId(w.getUserId(), w.getPlanId()).orElse(null);
        if (member != null) {
            member.setBalance(member.getBalance().add(w.getAmount()));
            memberRepo.save(member);
        }
        w.setStatus("REJECTED");
        w.setAuditRemark(remark);
        withdrawRepo.save(w);
    }

    /* ==================== 7. 查询 ==================== */

    /** 我的知遇会员信息 */
    public FissionMember getMyMembership(Long userId, Long planId) {
        return memberRepo.findByUserIdAndPlanId(userId, planId).orElse(null);
    }

    /** 我的团队（作为团长的团队） */
    public List<FissionTeam> getMyTeams(Long userId) {
        return teamRepo.findByLeaderIdOrderByCreatedAtDesc(userId);
    }

    /** 我的奖励明细 */
    public List<FissionReward> getMyRewards(Long userId) {
        return rewardRepo.findByPromoterIdOrderByCreatedAtDesc(userId);
    }

    /** 我的核销码 */
    public List<FissionVerifyCode> getMyVerifyCodes(Long userId) {
        return verifyCodeRepo.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /** 我的提现记录 */
    public List<FissionWithdraw> getMyWithdraws(Long userId) {
        return withdrawRepo.findByUserIdOrderByCreatedAtDesc(userId);
    }
}
