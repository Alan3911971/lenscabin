package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class BlindBoxService {

    private final BlindBoxRepository blindBoxRepo;
    private final BlindBoxPrizeRepository prizeRepo;
    private final BlindBoxRecordRepository recordRepo;
    private final MemberWalletRepository walletRepo;

    public BlindBoxService(BlindBoxRepository blindBoxRepo,
                            BlindBoxPrizeRepository prizeRepo,
                            BlindBoxRecordRepository recordRepo,
                            MemberWalletRepository walletRepo) {
        this.blindBoxRepo = blindBoxRepo;
        this.prizeRepo = prizeRepo;
        this.recordRepo = recordRepo;
        this.walletRepo = walletRepo;
    }

    /**
     * 开盲盒 — 按概率抽奖
     */
    @Transactional
    public BlindBoxRecord openBox(Long blindBoxId, Long memberId, Long storeId) {
        BlindBox box = blindBoxRepo.findById(blindBoxId).orElse(null);
        if (box == null || !"ACTIVE".equals(box.getStatus())) return null;

        List<BlindBoxPrize> prizes = prizeRepo.findByBlindBoxIdAndStatus(blindBoxId, "ACTIVE");
        if (prizes.isEmpty()) return null;

        // 概率抽奖
        BlindBoxPrize won = drawPrize(prizes);
        if (won == null) return null;

        // 扣库存
        if (won.getTotalQuantity() > 0) {
            if (won.getUsedQuantity() >= won.getTotalQuantity()) return null;
            won.setUsedQuantity(won.getUsedQuantity() + 1);
            if (won.getUsedQuantity() >= won.getTotalQuantity()) {
                won.setStatus("EXHAUSTED");
            }
            prizeRepo.save(won);
        }

        // 生成开盒记录
        BlindBoxRecord record = new BlindBoxRecord();
        record.setBlindBoxId(blindBoxId);
        record.setPrizeId(won.getId());
        record.setMemberId(memberId);
        record.setStoreId(storeId);
        record.setPrizeType(won.getPrizeType());
        record.setPrizeName(won.getPrizeName());
        record.setPrizeValue(won.getPrizeValue());
        record.setDiscountRate(won.getDiscountRate());
        record.setStatus("CLAIMED");
        record.setClaimedAt(LocalDateTime.now());
        recordRepo.save(record);

        // 如果是消费余额类，发放到钱包
        if ("CONSUME_BALANCE".equals(won.getPrizeType()) && won.getDailyAmount() > 0) {
            grantBonusBalance(memberId, storeId, BigDecimal.valueOf(won.getDailyAmount()).divide(BigDecimal.valueOf(100)));
        }

        return record;
    }

    /**
     * 概率抽奖算法
     */
    private BlindBoxPrize drawPrize(List<BlindBoxPrize> prizes) {
        double rand = ThreadLocalRandom.current().nextDouble();
        double cumulative = 0.0;
        for (BlindBoxPrize p : prizes) {
            double prob = p.getProbability() != null ? p.getProbability().doubleValue() : (1.0 / prizes.size());
            cumulative += prob;
            if (rand <= cumulative) return p;
        }
        return prizes.get(prizes.size() - 1); // 保底最后一个
    }

    /**
     * 发放消费余额到会员钱包
     */
    private void grantBonusBalance(Long memberId, Long storeId, BigDecimal amount) {
        MemberWallet wallet = walletRepo.findByMemberIdAndStoreId(memberId, storeId)
                .orElseGet(() -> {
                    MemberWallet w = new MemberWallet();
                    w.setMemberId(memberId);
                    w.setStoreId(storeId);
                    return w;
                });
        wallet.setBonusBalance(wallet.getBonusBalance().add(amount));
        walletRepo.save(wallet);
    }

    /**
     * 计算盲盒优惠金额
     */
    public BigDecimal calcDiscount(BlindBoxRecord record, BigDecimal orderAmount) {
        if (record == null || !"CLAIMED".equals(record.getStatus())) return BigDecimal.ZERO;
        switch (record.getPrizeType()) {
            case "DISCOUNT":
                if (record.getDiscountRate() != null) {
                    return orderAmount.multiply(BigDecimal.ONE.subtract(record.getDiscountRate()))
                            .setScale(2, RoundingMode.HALF_UP);
                }
                return record.getPrizeValue() != null ? record.getPrizeValue() : BigDecimal.ZERO;
            case "FREE_ORDER":
                return orderAmount; // 全额免单
            case "CONSUME_BALANCE":
                return record.getPrizeValue() != null ? record.getPrizeValue() : BigDecimal.ZERO;
            default:
                return BigDecimal.ZERO;
        }
    }

    /**
     * 核销盲盒记录
     */
    @Transactional
    public void consumeRecord(Long recordId, BigDecimal consumedAmount) {
        recordRepo.findById(recordId).ifPresent(r -> {
            r.setConsumedAmount(r.getConsumedAmount().add(consumedAmount));
            r.setStatus("USED");
            recordRepo.save(r);
        });
    }
}
