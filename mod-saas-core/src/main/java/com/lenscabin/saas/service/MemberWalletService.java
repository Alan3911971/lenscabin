package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class MemberWalletService {

    private final MemberWalletRepository walletRepo;
    private final WalletTransactionRepository txRepo;

    public MemberWalletService(MemberWalletRepository walletRepo,
                                WalletTransactionRepository txRepo) {
        this.walletRepo = walletRepo;
        this.txRepo = txRepo;
    }

    /**
     * 获取或创建钱包
     */
    public MemberWallet getOrCreate(Long memberId, Long storeId) {
        return walletRepo.findByMemberIdAndStoreId(memberId, storeId)
                .orElseGet(() -> {
                    MemberWallet w = new MemberWallet();
                    w.setMemberId(memberId);
                    w.setStoreId(storeId);
                    return walletRepo.save(w);
                });
    }

    /**
     * 现金充值
     */
    @Transactional
    public void recharge(Long memberId, Long storeId, BigDecimal amount) {
        MemberWallet wallet = getOrCreate(memberId, storeId);
        wallet.setCashBalance(wallet.getCashBalance().add(amount));
        walletRepo.save(wallet);
        recordTx(wallet.getId(), "RECHARGE", amount, "CASH", null, "现金充值");
    }

    /**
     * 支付扣款（优先扣消费金，不足扣现金）
     *
     * <p><b>★ 2026-10-20 重写：并发安全</b>
     * 原来写法是「先 findByMemberIdAndStoreId 读余额 → 判断够不够 → 改实体 → save」，
     * 这是<b>典型的读-判-写竞态</b>：两名店员同时给同一顾客结账，会<b>都读到够、都扣成功</b>，
     * 余额能扣成负数（本项目 token 扣费已踩过同一个坑，见共享记忆「扣费必须原子 UPDATE」）。
     * <p>现改为单条原子 UPDATE：<b>影响 0 行即拒绝</b>，绝不允许余额变负。
     */
    @Transactional
    public boolean pay(Long memberId, Long storeId, BigDecimal amount, Long orderId) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) return false;
        MemberWallet wallet = getOrCreate(memberId, storeId);

        // ① 先用一条原子 UPDATE 判余额：够才扣，不够影响 0 行 —— 这是防并发扣穿的关键
        int ok = walletRepo.deductIfEnough(wallet.getId(), amount);
        if (ok == 0) {
            return false;   // 余额不足 / 被别人抢先扣了，一律拒绝
        }

        // ② 扣成功了，再算实际从哪个账户扣的（先消费金后现金），逐笔记流水。
        // ★ 必须用「扣款前」的赠送余额来算，不能用扣后的余额反推：
        //   2026-10-22 实测发现原实现用扣后余额，结果赠送 170.50 扣 100 元被记成
        //   「赠送 70.50 + 现金 29.50」—— 而该会员现金余额本来是 0，等于凭空记了一笔现金扣款，
        //   退款按流水原路退回时就会退出现金。这里与 deductIfEnough 的 SQL 口径对齐：
        //   赠送余额扣 min(扣前赠送, 金额)，其余进现金。
        BigDecimal bonusBefore = nullSafe(wallet.getBonusBalance());
        BigDecimal usedBonus = bonusBefore.min(amount);
        if (usedBonus.compareTo(BigDecimal.ZERO) < 0) usedBonus = BigDecimal.ZERO;
        BigDecimal usedCash = amount.subtract(usedBonus);

        if (usedBonus.compareTo(BigDecimal.ZERO) > 0) {
            recordTx(wallet.getId(), "CONSUME", usedBonus, "BONUS", orderId, "消费金抵扣");
        }
        if (usedCash.compareTo(BigDecimal.ZERO) > 0) {
            recordTx(wallet.getId(), "CONSUME", usedCash, "CASH", orderId, "现金扣款");
        }
        return true;
    }

    /**
     * 退款。
     *
     * <p><b>★ 2026-10-20 改：按原路退回</b>
     * 原来无条件加回 {@code cash_balance}。本项目的余额<b>只有赠送余额</b>（盲盒发放，顾客不充值现金），
     * 原单扣的是 {@code bonus_balance}，退款却加到现金余额 —— <b>账目性质就错了</b>，
     * 顾客退单后现金余额会莫名变正数。
     * <p>现按该订单的扣款流水 {@code account_type} 原路退回：扣消费金就退消费金，扣现金才退现金。
     * 查不到流水时<b>退回赠送余额</b>（与本项目实际只有赠送余额的事实一致），不猜。
     */
    @Transactional
    public void refund(Long memberId, Long storeId, BigDecimal amount, Long orderId) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) return;
        MemberWallet wallet = getOrCreate(memberId, storeId);

        BigDecimal bonusRefund = BigDecimal.ZERO;
        BigDecimal cashRefund = BigDecimal.ZERO;
        if (orderId != null) {
            // 按该订单的扣款流水分摊退款：先按流水原路，流水覆盖不了的差额记赠送余额
            BigDecimal need = amount;
            for (WalletTransaction tx : txRepo.findBySourceOrderIdAndTxType(orderId, "CONSUME")) {
                if (need.compareTo(BigDecimal.ZERO) <= 0) break;
                if (tx.getAmount() == null) continue;
                BigDecimal part = tx.getAmount().min(need);
                if ("CASH".equals(tx.getAccountType())) {
                    cashRefund = cashRefund.add(part);
                } else {
                    bonusRefund = bonusRefund.add(part);
                }
                need = need.subtract(part);
            }
            if (need.compareTo(BigDecimal.ZERO) > 0) {
                bonusRefund = bonusRefund.add(need);
            }
        } else {
            bonusRefund = amount;   // 没有订单号可依据时，只退赠送余额
        }

        if (bonusRefund.compareTo(BigDecimal.ZERO) > 0) {
            wallet.setBonusBalance(nullSafe(wallet.getBonusBalance()).add(bonusRefund));
            recordTx(wallet.getId(), "REFUND", bonusRefund, "BONUS", orderId, "退款（消费金原路退回）");
        }
        if (cashRefund.compareTo(BigDecimal.ZERO) > 0) {
            wallet.setCashBalance(nullSafe(wallet.getCashBalance()).add(cashRefund));
            recordTx(wallet.getId(), "REFUND", cashRefund, "CASH", orderId, "退款（现金原路退回）");
        }
        walletRepo.save(wallet);
    }

    private BigDecimal nullSafe(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    /**
     * 查询流水
     */
    public List<WalletTransaction> getTransactions(Long walletId) {
        return txRepo.findByWalletIdOrderByCreatedAtDesc(walletId);
    }

    // ===== WALLET-BE-002: 余额按商家隔离 =====

    /**
     * 会员全部钱包(按商家分组展示用, 每商家一个钱包)
     */
    public List<MemberWallet> getWalletsByMember(Long memberId) {
        return walletRepo.findAllByMemberIdOrderByStoreIdAsc(memberId);
    }

    /**
     * 会员在指定商家的钱包(不存在返回 null, 由调用方决定是否创建)
     */
    public MemberWallet getByStore(Long memberId, Long storeId) {
        return walletRepo.findByMemberIdAndStoreId(memberId, storeId).orElse(null);
    }

    /**
     * 会员在指定商家的流水(按商家隔离: 先定位钱包, 再查该钱包流水)
     */
    public List<WalletTransaction> getTransactionsByMemberStore(Long memberId, Long storeId) {
        MemberWallet wallet = getByStore(memberId, storeId);
        if (wallet == null) return new ArrayList<>();
        return getTransactions(wallet.getId());
    }

    private void recordTx(Long walletId, String type, BigDecimal amount, String accountType, Long orderId, String remark) {
        WalletTransaction tx = new WalletTransaction();
        tx.setWalletId(walletId);
        tx.setTxType(type);
        tx.setAmount(amount);
        tx.setAccountType(accountType);
        tx.setSourceOrderId(orderId);
        tx.setRemark(remark);
        txRepo.save(tx);
    }
}
