package com.lenscabin.saas.service;

import com.lenscabin.common.entity.AiActionPrice;
import com.lenscabin.common.entity.AiCreditLog;
import com.lenscabin.common.entity.StoreAiCredit;
import com.lenscabin.common.repository.AiActionPriceRepository;
import com.lenscabin.common.repository.AiCreditLogRepository;
import com.lenscabin.common.repository.StoreAiCreditRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * AI 积分服务（2026-11-30 上线）
 *
 * <p><b>口径</b>：对外只谈「积分」，token 只进流水做成本核算，不向店主展示。
 * 定价按动作查 {@code lc_ai_action_price}，未登记的动作落到 DEFAULT（1 分）。</p>
 *
 * <p><b>红线</b>：</p>
 * <ol>
 *   <li>扣分只走 {@code deductCreditsAtomic}，影响 0 行即余额不足，调用方必须拒绝业务；</li>
 *   <li>扣了分必须写流水（CONSUME），退还也写（REFUND），保证 balance = SUM(change_amount)；</li>
 *   <li>失败不扣分：任务异常时必须 {@link #refund}，与 WorkBuddy「生成失败不消耗积分」一致；</li>
 *   <li>加积分（充值/赠送）只走本服务的 {@link #topup} / {@link #gift}，禁止在 Controller 里直接 setBalance。</li>
 * </ol>
 */
@Service
public class AiCreditService {

    private static final Logger log = LoggerFactory.getLogger(AiCreditService.class);

    /** 动作定价里登记为 0 分的（内部自测）直接放行 */
    public static final String ACTION_DEFAULT = "DEFAULT";

    private final StoreAiCreditRepository creditRepo;
    private final AiCreditLogRepository logRepo;
    private final AiActionPriceRepository priceRepo;

    public AiCreditService(StoreAiCreditRepository creditRepo,
                           AiCreditLogRepository logRepo,
                           AiActionPriceRepository priceRepo) {
        this.creditRepo = creditRepo;
        this.logRepo = logRepo;
        this.priceRepo = priceRepo;
    }

    /** 扣分结果 */
    public static class ChargeResult {
        public final boolean ok;
        public final int credits;
        public final Integer balance;

        ChargeResult(boolean ok, int credits, Integer balance) {
            this.ok = ok;
            this.credits = credits;
            this.balance = balance;
        }
    }

    /** 确保门店有积分账户行（新店 / 历史店补齐），并发冲突可忽略 */
    @Transactional
    public void ensureAccount(Long storeId) {
        if (storeId == null || creditRepo.findByStoreId(storeId).isPresent()) {
            return;
        }
        try {
            StoreAiCredit c = new StoreAiCredit();
            c.setStoreId(storeId);
            c.setBalance(0);
            c.setTotalRecharged(0);
            c.setTotalConsumed(0);
            creditRepo.saveAndFlush(c);
        } catch (Exception e) {
            log.warn("[AiCredit] 并发创建积分账户冲突（可忽略）storeId={}", storeId);
        }
    }

    /** 查动作定价，未登记落 DEFAULT，再没有就 1 分 */
    public int creditsOf(String actionKey) {
        String key = (actionKey == null || actionKey.isEmpty()) ? ACTION_DEFAULT : actionKey;
        AiActionPrice p = priceRepo.findById(key).orElse(null);
        if (p == null && !ACTION_DEFAULT.equals(key)) {
            p = priceRepo.findById(ACTION_DEFAULT).orElse(null);
        }
        int credits = (p == null || p.getCredits() == null) ? 1 : p.getCredits();
        return Math.max(credits, 0);
    }

    public String nameOf(String actionKey) {
        if (actionKey == null) return "其他AI操作";
        AiActionPrice p = priceRepo.findById(actionKey).orElse(null);
        return p == null ? "其他AI操作" : p.getActionName();
    }

    /**
     * 扣积分。返回 ok=false 表示余额不足（或账户行不存在），调用方必须拒绝业务。
     */
    @Transactional
    public ChargeResult charge(Long storeId, String actionKey, String remark) {
        int credits = creditsOf(actionKey);
        if (credits <= 0) {
            return new ChargeResult(true, 0, readBalance(storeId));
        }
        ensureAccount(storeId);
        int rows = creditRepo.deductCreditsAtomic(storeId, credits);
        Integer bal = readBalance(storeId);
        if (rows == 0) {
            log.info("[AiCredit] 积分不足 storeId={} action={} need={} balance={}", storeId, actionKey, credits, bal);
            return new ChargeResult(false, credits, bal);
        }
        writeLog(storeId, -credits, bal, "CONSUME", actionKey, remark, 0L, null);
        return new ChargeResult(true, credits, bal);
    }

    /**
     * 把本次调用的真实 token 回填到刚写的那条扣分流水上。
     *
     * <p>扣费是「调用前预扣」，那一刻只有动作价、还没有 token，所以 charge 写的 tokens 只能是 0。
     * 调用结束后由 ModelRouterService 调本方法补齐，否则 lc_ai_credit_log 永远算不出真实成本，
     * 只能反过来查 lc_ai_call_log。</p>
     *
     * <p>只回填 tokens 仍为 0 的那条，避免同一动作并发调用时把别人的数覆盖掉。</p>
     */
    @Transactional
    public void fillTokens(Long storeId, String actionKey, long tokens) {
        if (storeId == null || actionKey == null || tokens <= 0) return;
        try {
            AiCreditLog row = logRepo.findFirstByStoreIdAndActionKeyAndRefTypeOrderByIdDesc(storeId, actionKey, "CONSUME");
            if (row != null && (row.getTokens() == null || row.getTokens() == 0L)) {
                row.setTokens(tokens);
                logRepo.save(row);
            }
        } catch (Exception e) {
            // 补 token 只影响核算，绝不能让它在业务链路里抛出去
            log.warn("[AiCredit] 回填 token 失败 storeId={} action={} tokens={}: {}", storeId, actionKey, tokens, e.getMessage());
        }
    }

    /** 退还积分（任务失败/异常时调用，保证「失败不扣分」） */    @Transactional
    public void refund(Long storeId, String actionKey, int credits, String remark) {
        if (credits <= 0) return;
        ensureAccount(storeId);
        creditRepo.refundCreditsAtomic(storeId, credits);
        Integer bal = readBalance(storeId);
        writeLog(storeId, credits, bal, "REFUND", actionKey, remark, 0L, null);
    }

    /** 赠送积分（新店开通等） */
    @Transactional
    public void gift(Long storeId, int amount, String remark) {
        if (amount <= 0) return;
        ensureAccount(storeId);
        creditRepo.addBalanceAtomic(storeId, amount);
        Integer bal = readBalance(storeId);
        writeLog(storeId, amount, bal, "GIFT", null, remark, 0L, null);
    }

    /** 充值积分（后台充值 / 购买回调），refId 为外部支付单号，幂等由调用方保证 */
    @Transactional
    public void topup(Long storeId, int amount, Long refId, String remark) {
        if (amount <= 0) return;
        ensureAccount(storeId);
        creditRepo.addBalanceAtomic(storeId, amount);
        Integer bal = readBalance(storeId);
        writeLog(storeId, amount, bal, "TOPUP", null, remark, 0L, refId);
    }

    public Integer readBalance(Long storeId) {
        if (storeId == null) return 0;
        Integer b = creditRepo.readBalance(storeId);
        return b == null ? 0 : b;
    }

    public List<AiCreditLog> recentLogs(Long storeId, int limit) {
        return limit > 50
                ? logRepo.findTop200ByStoreIdOrderByIdDesc(storeId)
                : logRepo.findTop50ByStoreIdOrderByIdDesc(storeId);
    }

    /** 对账：账户余额应等于流水合计 */
    public long sumLog(Long storeId) {
        Long s = logRepo.sumChangeByStoreId(storeId);
        return s == null ? 0 : s;
    }

    private void writeLog(Long storeId, int change, Integer balanceAfter, String refType,
                          String actionKey, String remark, Long tokens, Long externalRefId) {
        try {
            AiCreditLog l = new AiCreditLog();
            l.setStoreId(storeId);
            l.setChangeAmount(change);
            l.setBalanceAfter(balanceAfter == null ? 0 : balanceAfter);
            l.setRefType(refType);
            l.setActionKey(actionKey);
            l.setActionName(nameOf(actionKey));
            l.setTokens(tokens == null ? 0L : tokens);
            l.setRemark(remark == null ? null : (remark.length() > 480 ? remark.substring(0, 480) : remark));
            l.setRefId(externalRefId);
            logRepo.save(l);
        } catch (Exception e) {
            // 流水写失败不能吞掉余额变动，但必须留痕，便于人工对账
            log.error("[AiCredit] 积分流水写入失败 storeId={} change={} type={} action={}", storeId, change, refType, actionKey, e);
        }
    }
}

