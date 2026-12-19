package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MemberWallet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface MemberWalletRepository extends JpaRepository<MemberWallet, Long> {
    Optional<MemberWallet> findByMemberId(Long memberId);
    Optional<MemberWallet> findByMemberIdAndStoreId(Long memberId, Long storeId);
    // WALLET-BE-002: 会员多商家钱包列表(按商家隔离)
    List<MemberWallet> findAllByMemberIdOrderByStoreIdAsc(Long memberId);

    /**
     * ★ 2026-10-20 新增：原子扣款，防并发扣穿。
     *
     * <p><b>为什么要原子 UPDATE</b>：Service 层原来「findByStoreId 读余额 → 判断够不够 → 改实体 → save」
     * 是典型的读-判-写竞态 —— 两名店员同时给同一顾客结账，会都读到"够"、都扣成功，余额能扣成负数。
     * 本项目 token 扣费已踩过同一个坑（见共享记忆「扣费必须原子 UPDATE」）。
     *
     * <p><b>扣款顺序</b>：沿用 Service 原有口径「先扣赠送余额(bonus)，不够再扣现金(cash)」，
     * 全部在一条 SQL 里用 CASE WHEN 完成，不存在中间态。
     *
     * <p><b>冻结余额(frozen) 不可用</b>：可用额 = bonus + cash - frozen，与
     * {@link MemberWallet#getTotalBalance()} 口径一致。
     *
     * <p><b>★ SET 顺序不可调换</b>：MySQL 对单表 UPDATE 的多列 SET 是<b>从左到右</b>求值的，
     * 后面的表达式读到的是<b>已被前面的 SET 改过的值</b>。这里必须<b>先算 cash、再算 bonus</b>：
     * cash 那行引用的 bonus_balance 尚未被改，是旧值，算式才正确。
     * 反过来写（bonus 在前）会让 cash 重复扣掉已清零的那部分，<b>扣成负余额</b>。
     *
     * <p><b>返回值语义</b>：影响 0 行 = 余额不足或已被别人抢先扣 → 调用方必须拒绝，不许当成功。
     * 列名已对生产表核过：{@code bonus_balance} / {@code cash_balance} / {@code frozen_balance}。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE lc_member_wallet SET "
            // cash 必须在 bonus 之前 —— 见上方「SET 顺序不可调换」
            + " cash_balance = IFNULL(cash_balance,0) - (:amt - LEAST(IFNULL(bonus_balance,0), :amt)), "
            + " bonus_balance = IFNULL(bonus_balance,0) - LEAST(IFNULL(bonus_balance,0), :amt), "
            + " updated_at = NOW() "
            + " WHERE id = :wid "
            + "   AND (IFNULL(bonus_balance,0) + IFNULL(cash_balance,0) - IFNULL(frozen_balance,0)) >= :amt",
            nativeQuery = true)
    int deductIfEnough(@Param("wid") Long walletId, @Param("amt") BigDecimal amount);

    /**
     * ★ 2026-11-15 新增：原子加款（充值）。
     *
     * <p>与 {@link #deductIfEnough} 同一个理由 ——「读余额 → add → save」是读-改-写竞态，
     * 两名店员同时给同一顾客充值会互相覆盖，顾客交两次钱只入账一次。
     * 充值没有「余额不足」这种硬信号，出问题只能在对账时发现，所以这里必须是单条 UPDATE。
     *
     * <p>只加现金余额（{@code cash_balance}）：消费金（{@code bonus_balance}）是营销赠送，
     * 走 {@code BONUS_GRANT} 那套规则发放，不由店员手工充进来 —— 两本账不能混。
     *
     * <p>{@code IFNULL} 不是可有可无：生产存量行 {@code cash_balance} 可能整列 NULL，
     * 直接 {@code cash_balance + :amt} 会算出 NULL 把余额冲掉。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE lc_member_wallet SET "
            + " cash_balance = IFNULL(cash_balance,0) + :amt, "
            + " updated_at = NOW() "
            + " WHERE id = :wid",
            nativeQuery = true)
    int addCash(@Param("wid") Long walletId, @Param("amt") BigDecimal amount);
}
