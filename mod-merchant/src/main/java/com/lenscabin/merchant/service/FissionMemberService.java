package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.FissionMember;
import com.lenscabin.common.entity.FissionPlan;
import com.lenscabin.common.entity.FissionReward;
import com.lenscabin.common.entity.FissionWithdraw;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.FissionMemberRepository;
import com.lenscabin.common.repository.FissionPlanRepository;
import com.lenscabin.common.repository.FissionRewardRepository;
import com.lenscabin.common.repository.FissionWithdrawRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.merchant.dto.fission.FissionMemberDetail;
import com.lenscabin.merchant.dto.fission.FissionMemberListItem;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 知遇会员·入会会员分润明细聚合（merchant 端） */
@Service
public class FissionMemberService {

    private static final List<String> PAID_STATUSES = Arrays.asList("PAID", "SHIPPED", "DELIVERED");
    private static final BigDecimal DEFAULT_PRICE = BigDecimal.valueOf(297);
    private static final int DEFAULT_TEAM_SIZE = 7;
    private static final int DEFAULT_DIV_INVITES = 9;
    private static final BigDecimal DEFAULT_L1 = BigDecimal.valueOf(20);
    private static final BigDecimal DEFAULT_L2 = BigDecimal.valueOf(80);

    private final FissionMemberRepository fissionMemberRepo;
    private final FissionRewardRepository rewardRepo;
    private final FissionWithdrawRepository withdrawRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final FissionPlanRepository planRepo;
    private final OrderRepository orderRepo;

    public FissionMemberService(FissionMemberRepository fissionMemberRepo,
                                FissionRewardRepository rewardRepo,
                                FissionWithdrawRepository withdrawRepo,
                                StoreMemberRepository storeMemberRepo,
                                FissionPlanRepository planRepo,
                                OrderRepository orderRepo) {
        this.fissionMemberRepo = fissionMemberRepo;
        this.rewardRepo = rewardRepo;
        this.withdrawRepo = withdrawRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.planRepo = planRepo;
        this.orderRepo = orderRepo;
    }

    /** 本店入会会员列表（支持姓名/手机模糊过滤），数据量小，内存分页即可 */
    public List<FissionMemberListItem> list(Long storeId, String keyword) {
        List<FissionMember> members = fissionMemberRepo.findByStoreId(storeId);
        List<StoreMember> sms = storeMemberRepo.findByStoreId(storeId);
        Map<Long, StoreMember> smByUser = sms.stream()
                .collect(Collectors.toMap(StoreMember::getUserId, s -> s, (a, b) -> a, LinkedHashMap::new));

        List<FissionPlan> plans = planRepo.findByStoreIdAndStatus(storeId, "ACTIVE");
        String planName = plans.isEmpty() ? "知遇会员" : plans.get(0).getTitle();

        List<FissionMemberListItem> out = new ArrayList<>();
        for (FissionMember m : members) {
            FissionMemberListItem it = new FissionMemberListItem();
            it.memberId = m.getId();
            it.directCount = m.getDirectCount();
            it.teamCount = m.getTeamCount();
            it.balance = m.getBalance();
            it.totalEarned = m.getTotalEarned();
            it.joinedAt = m.getJoinedAt();
            it.planName = planName;
            StoreMember sm = smByUser.get(m.getUserId());
            if (sm != null) {
                it.name = sm.getName();
                it.phone = sm.getPhone();
            } else {
                it.name = "会员#" + m.getUserId();
                it.phone = "-";
            }
            out.add(it);
        }

        if (keyword != null && !keyword.isBlank()) {
            String k = keyword.trim();
            out = out.stream()
                    .filter(i -> (i.name != null && i.name.contains(k)) || (i.phone != null && i.phone.contains(k)))
                    .collect(Collectors.toList());
        }
        out.sort((a, b) -> b.joinedAt.compareTo(a.joinedAt));
        return out;
    }

    /** 单会员收益明细（zySheet 真实化） */
    public FissionMemberDetail detail(Long memberId) {
        FissionMember m = fissionMemberRepo.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("入会会员不存在: " + memberId));
        Long storeId = m.getStoreId();

        FissionPlan plan = planRepo.findById(m.getPlanId()).orElse(null);
        BigDecimal price = plan != null && plan.getPrice() != null ? plan.getPrice() : DEFAULT_PRICE;
        int teamSize = plan != null && plan.getTeamSize() != null ? plan.getTeamSize() : DEFAULT_TEAM_SIZE;
        int divInvites = plan != null && plan.getDividendThresholdInvites() != null
                ? plan.getDividendThresholdInvites() : DEFAULT_DIV_INVITES;
        BigDecimal l1 = plan != null && plan.getLevel1Rate() != null ? plan.getLevel1Rate() : DEFAULT_L1;
        BigDecimal l2 = plan != null && plan.getLevel2Rate() != null ? plan.getLevel2Rate() : DEFAULT_L2;

        FissionMemberDetail d = new FissionMemberDetail();
        d.fissionMemberId = m.getId();
        d.userId = m.getUserId();
        d.storeId = storeId;
        d.planName = plan != null ? plan.getTitle() : "知遇会员";
        d.joinedAt = m.getJoinedAt();
        d.balance = m.getBalance() == null ? BigDecimal.ZERO : m.getBalance();
        d.directCount = m.getDirectCount() == null ? 0 : m.getDirectCount();
        d.teamCount = m.getTeamCount() == null ? 0 : m.getTeamCount();
        d.dividendUnlocked = m.getDividendUnlocked() != null && m.getDividendUnlocked();
        d.price = price;
        d.teamSize = teamSize;
        d.dividendThresholdInvites = divInvites;
        d.directProgressPct = (int) Math.min(100, Math.round((double) d.directCount / divInvites * 100));
        d.teamUnlocked = d.teamCount >= teamSize;

        StoreMember sm = storeMemberRepo.findByStoreIdAndUserId(storeId, m.getUserId()).orElse(null);
        if (sm != null) {
            d.memberId = sm.getId();           // 会员档案 id → 跳档案页
            d.name = sm.getName();
            d.phone = sm.getPhone();
        } else {
            d.name = "会员#" + m.getUserId();
            d.phone = "-";
        }

        // 直推奖励台账（按时间升序；repo 默认降序，这里反转）
        List<FissionReward> rewards = rewardRepo.findByPromoterIdOrderByCreatedAtDesc(m.getUserId());
        Collections.reverse(rewards);
        BigDecimal directEarned = BigDecimal.ZERO;
        List<FissionMemberDetail.RewardRow> ledger = new ArrayList<>();
        int seq = 0;
        for (FissionReward r : rewards) {
            seq++;
            FissionMemberDetail.RewardRow row = new FissionMemberDetail.RewardRow();
            row.seq = seq;
            row.pct = (seq % 2 == 1) ? l1 : l2;
            BigDecimal amt = r.getRewardAmount() == null ? BigDecimal.ZERO : r.getRewardAmount();
            row.amount = amt;
            row.orderId = r.getOrderId();
            row.createdAt = r.getCreatedAt();
            row.status = r.getStatus();
            ledger.add(row);
            directEarned = directEarned.add(amt);
        }
        d.rewardLedger = ledger;
        d.directEarned = directEarned;
        d.returnedCost = d.directCount >= 2 && directEarned.compareTo(price) >= 0;

        // 到店消费：该会员已支付/已发货/已完成订单总额（业务口径，可调）
        List<Order> orders = orderRepo.findByUserIdAndStatusIn(m.getUserId(), PAID_STATUSES);
        BigDecimal consumed = BigDecimal.ZERO;
        List<FissionMemberDetail.OrderRow> orderRows = new ArrayList<>();
        for (Order o : orders) {
            consumed = consumed.add(o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount());
            FissionMemberDetail.OrderRow or = new FissionMemberDetail.OrderRow();
            or.id = o.getId();
            or.orderNo = o.getOrderNo();
            or.totalAmount = o.getTotalAmount();
            or.status = o.getStatus();
            or.payTime = o.getPayTime();
            orderRows.add(or);
        }
        d.consumed = consumed;
        d.orders = orderRows;

        // 提现记录（仅本店）
        List<FissionWithdraw> wds = withdrawRepo.findByUserIdOrderByCreatedAtDesc(m.getUserId());
        List<FissionMemberDetail.WithdrawRow> wrows = new ArrayList<>();
        for (FissionWithdraw w : wds) {
            if (w.getStoreId() != null && !w.getStoreId().equals(storeId)) continue;
            FissionMemberDetail.WithdrawRow wr = new FissionMemberDetail.WithdrawRow();
            wr.id = w.getId();                 // 就地审核用
            wr.amount = w.getAmount();
            wr.feeAmount = w.getFeeAmount();
            wr.status = w.getStatus();
            wr.realName = w.getRealName();
            wr.paidAt = w.getPaidAt();
            wr.createdAt = w.getCreatedAt();
            wrows.add(wr);
        }
        d.withdraws = wrows;

        return d;
    }
}
