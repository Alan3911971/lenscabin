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
     * 支付扣款(优先扣消费金，不足扣现金)
     */
    @Transactional
    public boolean pay(Long memberId, Long storeId, BigDecimal amount, Long orderId) {
        MemberWallet wallet = getOrCreate(memberId, storeId);
        BigDecimal total = wallet.getTotalBalance();
        if (total.compareTo(amount) < 0) return false; // 余额不足

        BigDecimal remaining = amount;
        // 先扣消费金
        if (wallet.getBonusBalance().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal bonusDeduct = wallet.getBonusBalance().min(remaining);
            wallet.setBonusBalance(wallet.getBonusBalance().subtract(bonusDeduct));
            remaining = remaining.subtract(bonusDeduct);
            recordTx(wallet.getId(), "CONSUME", bonusDeduct, "BONUS", orderId, "消费金抵扣");
        }
        // 再扣现金
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            wallet.setCashBalance(wallet.getCashBalance().subtract(remaining));
            recordTx(wallet.getId(), "CONSUME", remaining, "CASH", orderId, "现金扣款");
        }
        walletRepo.save(wallet);
        return true;
    }

    /**
     * 退款
     */
    @Transactional
    public void refund(Long memberId, Long storeId, BigDecimal amount, Long orderId) {
        MemberWallet wallet = getOrCreate(memberId, storeId);
        wallet.setCashBalance(wallet.getCashBalance().add(amount));
        walletRepo.save(wallet);
        recordTx(wallet.getId(), "REFUND", amount, "CASH", orderId, "退款");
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
