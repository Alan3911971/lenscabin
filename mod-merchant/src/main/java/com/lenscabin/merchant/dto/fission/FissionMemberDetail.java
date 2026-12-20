package com.lenscabin.merchant.dto.fission;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 知遇会员·入会会员分润明细（预览 zySheet 的真实化版本）。
 * 分润规则原样保留：直推奖励、成团、分红解锁都照常结算进各自账户余额。
 * 数据来源：FissionMember（余额/直推数/成团数/分红解锁）、
 * FissionReward（逐笔直推奖励）、FissionWithdraw（提现）、
 * FissionPlan（比例/阈值/入会价）、Order（到店消费求和）。
 * 提现：会员在「我的钱包」发起，门店审核通过后由微信商家账号转账给用户。
 */
public class FissionMemberDetail {
    // —— 可继续操作所需的关联 id ——
    public Long memberId;                      // 会员档案 id（lc_store_member.id）→ 跳会员档案
    public Long fissionMemberId;               // 入会会员 id（lc_fission_member.id）
    public Long userId;                        // 站点用户 id
    public Long storeId;                       // 门店 id

    public String name;
    public String phone;
    public String planName;
    public LocalDateTime joinedAt;
    public BigDecimal balance;
    public BigDecimal directEarned;            // 直推已得（Σ 直推奖励）
    public BigDecimal price;                   // 入会价（回本参照）
    public Integer directCount;
    public Integer teamCount;
    public Boolean dividendUnlocked;           // 分红是否已解锁
    public int directProgressPct;              // 直推进度 %（直推数 / 分红直推阈值）
    public int teamSize;                       // 成团目标（成团阈值）
    public int dividendThresholdInvites;       // 分红解锁所需直推数
    public boolean teamUnlocked;               // 成团是否达成（teamCount >= teamSize）
    public BigDecimal consumed;                // 到店消费（关联订单求和）
    public boolean returnedCost;               // 是否已回本（直推≥2 且 直推已得≥入会价）
    public List<RewardRow> rewardLedger;
    public List<WithdrawRow> withdraws;
    public List<OrderRow> orders;              // 逐笔到店订单（下钻用）

    public static class RewardRow {
        public int seq;                        // 第 N 人
        public BigDecimal pct;                 // 该笔比例（odd→level1Rate / even→level2Rate）
        public BigDecimal amount;              // 该笔金额
        public Long orderId;                   // 关联订单 id（下钻用）
        public LocalDateTime createdAt;        // 结算时间
        public String status;                  // 奖励状态
    }

    public static class WithdrawRow {
        public Long id;                        // 提现 id（就地审核用）
        public BigDecimal amount;
        public BigDecimal feeAmount;
        public String status;
        public String realName;
        public LocalDateTime paidAt;
        public LocalDateTime createdAt;
    }

    public static class OrderRow {
        public Long id;                        // 订单 id
        public String orderNo;                 // 订单号
        public BigDecimal totalAmount;         // 订单金额
        public String status;                  // 订单状态
        public LocalDateTime payTime;          // 支付时间
    }
}
