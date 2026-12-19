package com.lenscabin.saas.service;

import com.lenscabin.common.entity.QuotaConsumption;
import com.lenscabin.common.repository.QuotaConsumptionRepository;
import com.lenscabin.common.repository.StoreQuotaTryonRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * P1.1 / D2-A：chargeTryonQuota 扣账判定单元测试。
 * 纯 Mockito，不发网络请求、不触数据库、不装配 Spring。
 * 契约：
 *  - 原子扣减影响 1 行 → true，写一条 TRYON 流水；
 *  - 原子扣减影响 0 行（余额不足/无额度行）→ false，且不写流水；
 *  - storeId == null（无门店不限制）→ true，且不触碰两个仓库。
 */
class HuoshanTryonServiceQuotaTest {

    private StoreQuotaTryonRepository tryonRepo;
    private QuotaConsumptionRepository consRepo;
    private HuoshanTryonService service;

    @BeforeEach
    void setUp() {
        tryonRepo = mock(StoreQuotaTryonRepository.class);
        consRepo = mock(QuotaConsumptionRepository.class);
        service = new HuoshanTryonService(tryonRepo, consRepo);
    }

    @Test
    void charge_returnsTrueAndWritesLedger_whenAtomicDeductOneRow() {
        when(tryonRepo.readBalance(1001L)).thenReturn(5L);
        when(tryonRepo.deductBalanceAtomic(1001L, 1)).thenReturn(1);

        assertTrue(service.chargeTryonQuota(1001L), "扣减成功应返回 true");
        verify(consRepo, times(1)).save(any(QuotaConsumption.class));
    }

    @Test
    void charge_returnsFalseAndSkipsLedger_whenAtomicDeductZeroRow() {
        when(tryonRepo.readBalance(1002L)).thenReturn(2L);
        when(tryonRepo.deductBalanceAtomic(1002L, 1)).thenReturn(0);

        assertFalse(service.chargeTryonQuota(1002L), "扣减0行必须返回 false（D2-A 不交付成功图）");
        verify(consRepo, never()).save(any(QuotaConsumption.class));
        verifyNoInteractions(consRepo);
    }

    @Test
    void charge_passesThrough_whenStoreIdIsNull() {
        assertTrue(service.chargeTryonQuota(null), "无门店ID不限制，应直接放行 true");
        verifyNoInteractions(tryonRepo);
        verifyNoInteractions(consRepo);
    }

    @Test
    void balanceInsufficientError_splitQuotaFromRateLimit_afterPhase1() {
        // 阶段1生产入口口径锁定：真欠费命中；429/rate limit 限流不命中；空值不命中。
        assertTrue(HuoshanTryonService.isBalanceInsufficientError("余额不足，请充值"));
        assertTrue(HuoshanTryonService.isBalanceInsufficientError("insufficient balance on account"));
        assertTrue(HuoshanTryonService.isBalanceInsufficientError("额度不足"));
        assertFalse(HuoshanTryonService.isBalanceInsufficientError("429 Too Many Requests, rate limit exceeded"));
        assertFalse(HuoshanTryonService.isBalanceInsufficientError(null));
        assertFalse(HuoshanTryonService.isBalanceInsufficientError(""));
    }
}
