package com.lenscabin.saas.service;

import com.lenscabin.common.entity.AiCallLog;
import com.lenscabin.common.repository.AiCallLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 调用日志的独立事务写入器。
 *
 * <p>── 为什么必须单独一个 Bean（2026-11-04 从生产包取回，此前 git 丢失）──────────
 * {@link ModelRouterService} 的 chatCompletion / chatCompletionWithImages 都是
 * {@code @Transactional}：额度扣减、流水、日志在同一事务里。如果调用最终失败要
 * {@code throw ModelCallException}，整个事务回滚，**那条 FAILED 的调用日志会跟着一起消失**，
 * 于是「明明报错了，日志里查不到」。
 *
 * <p>这里用 {@code REQUIRES_NEW} 把日志写进独立事务：主事务回滚不影响日志落库。
 * 代价是日志写成功而主事务回滚时会出现「有日志无业务」的记录，这是可接受的取舍——
 * 排查问题最需要的是「失败也要留痕」。
 *
 * <p>调用方要自己 try/catch：日志写入失败绝不能让主业务失败（观测类功能不阻断主链）。
 */
@Service
public class AiCallLogWriter {

    private final AiCallLogRepository aiCallLogRepo;

    public AiCallLogWriter(AiCallLogRepository aiCallLogRepo) {
        this.aiCallLogRepo = aiCallLogRepo;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveIndependent(AiCallLog callLog) {
        aiCallLogRepo.save(callLog);
    }
}
