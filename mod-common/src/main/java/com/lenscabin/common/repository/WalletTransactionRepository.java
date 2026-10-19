package com.lenscabin.common.repository;

import com.lenscabin.common.entity.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {
    List<WalletTransaction> findByWalletIdOrderByCreatedAtDesc(Long walletId);
    List<WalletTransaction> findBySourceOrderId(Long sourceOrderId);

    /**
     * ★ 2026-10-20 新增：按订单取扣款流水，用来判断退款该原路退回消费金还是现金。
     * 原来 refund() 无条件加回 cash_balance，而本项目余额只有赠送余额（盲盒发放），
     * 原单扣 bonus、退款加 cash —— 账目性质就错了。
     */
    List<WalletTransaction> findBySourceOrderIdAndTxType(Long sourceOrderId, String txType);
}
