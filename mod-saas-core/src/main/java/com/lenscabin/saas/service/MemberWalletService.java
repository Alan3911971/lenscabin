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
     *
     * <p><b>★ 2026-11-15 改：原子 UPDATE + 返回落地后的钱包</b>
     * 原实现是「读实体 → add → save」，与本类 {@link #pay} 注释里点出的竞态是同一个：
     * 两名店员同时给同一顾客充值，双方都读到旧余额、各自加一笔、后写覆盖先写 ——
     * <b>顾客交了两次钱，账上只多一次</b>。充值比扣款更难被发现：扣款出问题还有「余额不足」
     * 这种硬信号，充值出问题只能在对账时看到「钱包总额」比「RECHARGE 流水合计」少一截。
     * 顺手修掉 {@code wallet.getCashBalance().add(...)} 在库里 {@code cash_balance} 为 NULL 时的 NPE
     * （实体字段默认值是 ZERO，但生产存量行可以整列 NULL）。
     *
     * <p>返回充值后的钱包：调用方要回显余额、写 {@code balance_after}，不该自己再算一遍。
     */
    @Transactional
    public MemberWallet recharge(Long memberId, Long storeId, BigDecimal amount) {
        return recharge(memberId, storeId, amount, "现金充值");
    }

    /**
     * 现金充值（带备注，供门店 App 记录「谁收的钱 / 哪种收款方式」）
     *
     * @param remark 写进 {@code lc_wallet_transaction.remark}，仅作人读留痕
     */
    @Transactional
    public MemberWallet recharge(Long memberId, Long storeId, BigDecimal amount, String remark) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("充值金额必须大于 0");
        }
        // 钱包不存在就建（flushAutomatically 会把这条 INSERT 先刷下去，后面的原子 UPDATE 才打得中）
        MemberWallet wallet = getOrCreate(memberId, storeId);
        int rows = walletRepo.addCash(wallet.getId(), amount);
        if (rows == 0) {
            throw new IllegalStateException("钱包不存在，充值未入账");
        }
        // clearAutomatically 让上面的实体失效，必须重新读一次拿真实余额
        MemberWallet fresh = walletRepo.findById(wallet.getId()).orElse(wallet);
        recordTx(fresh.getId(), "RECHARGE", amount, "CASH", null,
                remark == null ? "现金充值" : remark, nullSafe(fresh.getCashBalance()));
        return fresh;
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
        refundCapped(memberId, storeId, amount, orderId);
    }

    /**
     * 退款结果。为什么需要一个对象而不是 void：
     * 一笔退款金额里可能只有一部分是钱包付的（其余是微信扫码/现金），
     * 那部分<b>不能</b>凭「退款 500」就往钱包里塞 500 —— 那是凭空造钱。
     * 调用方要能区分「退进钱包多少」和「还得线下原路退多少」。
     */
    public static class RefundOutcome {
        public BigDecimal applied = BigDecimal.ZERO;   // 实际退进钱包的合计
        public BigDecimal bonus = BigDecimal.ZERO;     // 退进消费金（赠送余额）
        public BigDecimal cash = BigDecimal.ZERO;      // 退进现金余额
        public BigDecimal skipped = BigDecimal.ZERO;   // 超出「已扣未退」的部分（属微信/线下）
        public boolean isCapped() { return skipped.compareTo(BigDecimal.ZERO) > 0; }
    }

    /**
     * ★ 2026-10-22 新增：按「该订单已扣 − 该订单已退」封顶退款（幂等）。
     *
     * <p><b>为什么必须封顶</b>：App 售后审核和后台「确认收货」是两个入口，
     * 店员在 App 点一次、后台再点一次，或者接口被重复提交，原实现会把同一笔扣款退两遍
     * （每次都能读到同一批 CONSUME 流水）。钱多退出去是要不回来的。
     * 这里每笔退款前先算剩余可退，退到 0 就停。</p>
     *
     * <p><b>为什么不按「流水覆盖不了就补赠送余额」</b>（原口径）：那会让没扣过余额的老订单
     * 退款时凭空产生余额。现在查不到扣款流水就是可退 0，记入 {@code skipped} 由线下处理。</p>
     *
     * <p><b>账户顺序</b>：先消费金后现金 —— 与 {@link #pay} 的扣款顺序一致（先扣消费金），
     * 退款反过来补齐，账目才对得上。</p>
     */
    @Transactional
    public RefundOutcome refundCapped(Long memberId, Long storeId, BigDecimal amount, Long orderId) {
        RefundOutcome out = new RefundOutcome();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) return out;

        BigDecimal need = amount;
        BigDecimal bonusAvail;
        BigDecimal cashAvail;
        if (orderId != null) {
            BigDecimal[] consumed = sumByAccount(orderId, "CONSUME");
            BigDecimal[] refunded = sumByAccount(orderId, "REFUND");
            bonusAvail = consumed[1].subtract(refunded[1]).max(BigDecimal.ZERO);
            cashAvail = consumed[0].subtract(refunded[0]).max(BigDecimal.ZERO);
        } else {
            // 没有订单号可依据时只退消费金（沿用旧口径，不猜现金）
            bonusAvail = amount;
            cashAvail = BigDecimal.ZERO;
        }

        BigDecimal bonusTake = need.min(bonusAvail);
        need = need.subtract(bonusTake);
        BigDecimal cashTake = need.min(cashAvail);
        need = need.subtract(cashTake);

        out.bonus = bonusTake;
        out.cash = cashTake;
        out.skipped = need;
        out.applied = bonusTake.add(cashTake);
        if (out.applied.compareTo(BigDecimal.ZERO) <= 0) {
            // 一分都退不进钱包：不建钱包、不写流水，否则会凭空多出一个空钱包
            return out;
        }

        MemberWallet wallet = getOrCreate(memberId, storeId);
        if (bonusTake.compareTo(BigDecimal.ZERO) > 0) {
            wallet.setBonusBalance(nullSafe(wallet.getBonusBalance()).add(bonusTake));
            recordTx(wallet.getId(), "REFUND", bonusTake, "BONUS", orderId, "退款（消费金原路退回）");
        }
        if (cashTake.compareTo(BigDecimal.ZERO) > 0) {
            wallet.setCashBalance(nullSafe(wallet.getCashBalance()).add(cashTake));
            recordTx(wallet.getId(), "REFUND", cashTake, "CASH", orderId, "退款（现金原路退回）");
        }
        walletRepo.save(wallet);
        return out;
    }

    /** 该订单在钱包里扣掉的合计（CONSUME 流水，正数） */
    public BigDecimal consumedByOrder(Long orderId) {
        BigDecimal[] s = sumByAccount(orderId, "CONSUME");
        return s[0].add(s[1]);
    }

    /** 该订单已经退回钱包的合计（REFUND 流水，正数） */
    public BigDecimal refundedByOrder(Long orderId) {
        BigDecimal[] s = sumByAccount(orderId, "REFUND");
        return s[0].add(s[1]);
    }

    /** 该订单还剩多少可以退进钱包（已扣 − 已退，负数归零） */
    public BigDecimal refundableByOrder(Long orderId) {
        if (orderId == null) return BigDecimal.ZERO;
        return consumedByOrder(orderId).subtract(refundedByOrder(orderId)).max(BigDecimal.ZERO);
    }

    /** 按账户汇总某订单某类流水：返回 [现金, 消费金] */
    private BigDecimal[] sumByAccount(Long orderId, String txType) {
        BigDecimal cash = BigDecimal.ZERO;
        BigDecimal bonus = BigDecimal.ZERO;
        for (WalletTransaction tx : txRepo.findBySourceOrderIdAndTxType(orderId, txType)) {
            if (tx.getAmount() == null) continue;
            if ("CASH".equals(tx.getAccountType())) {
                cash = cash.add(tx.getAmount());
            } else {
                bonus = bonus.add(tx.getAmount());
            }
        }
        return new BigDecimal[]{cash, bonus};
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
        recordTx(walletId, type, amount, accountType, orderId, remark, null);
    }

    /**
     * 写流水。
     *
     * @param balanceAfter 记账后的账户余额。老调用方（{@link #pay} / {@link #refundCapped}）传 null，
     *                     沿用历史口径不填；充值这条链路明确填上，因为「充了多少 / 充完还有多少」
     *                     是店员当场要核对的，事后从流水反推要连加多行。
     */
    private void recordTx(Long walletId, String type, BigDecimal amount, String accountType,
                          Long orderId, String remark, BigDecimal balanceAfter) {
        WalletTransaction tx = new WalletTransaction();
        tx.setWalletId(walletId);
        tx.setTxType(type);
        tx.setAmount(amount);
        tx.setAccountType(accountType);
        tx.setSourceOrderId(orderId);
        tx.setRemark(remark);
        tx.setBalanceAfter(balanceAfter);
        txRepo.save(tx);
    }
}
