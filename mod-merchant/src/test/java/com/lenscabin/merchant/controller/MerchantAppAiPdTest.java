package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * AI 开单瞳距（PD）落库契约回归锁（2026-12-30）。
 *
 * <p>生产实测发现：草稿 #28/#29 的 prescription 里 PD55 / PD50 识别正确，
 * 但确认开单后 lc_spectacle_order.left_pd/right_pd 与 lc_order.pd 全为 NULL，
 * 配镜无瞳距无法加工。根因是提示词模板输出单值 {@code "pd": 62}，
 * 而落库只读 {@code leftPd}/{@code rightPd}，两边口径不一致。</p>
 *
 * <p>修复口径：分眼优先、单值兜底；单值时左右眼同值；都缺失时留 null，绝不编造 0。</p>
 */
class MerchantAppAiPdTest {

    private MerchantAppAiController controller;
    private Method leftPd;
    private Method rightPd;

    @BeforeEach
    void setUp() throws Exception {
        controller = new MerchantAppAiController(
                mock(AiSalesAgentOrderDraftRepository.class),
                mock(SpectacleOrderRepository.class),
                mock(GuideOrderPricingService.class),
                new ObjectMapper(),
                mock(AgentRouter.class),
                mock(MerchantWechatPayService.class));
        leftPd = MerchantAppAiController.class.getDeclaredMethod("leftPd", Map.class);
        leftPd.setAccessible(true);
        rightPd = MerchantAppAiController.class.getDeclaredMethod("rightPd", Map.class);
        rightPd.setAccessible(true);
    }

    private BigDecimal resolve(Method m, Map<String, Object> rx) throws Exception {
        return (BigDecimal) m.invoke(controller, rx);
    }

    @Test
    void singlePd_fillsBothEyes() throws Exception {
        // 生产真实销货单草稿形状：{"rightSph":-2.25,...,"pd":55}
        Map<String, Object> rx = new LinkedHashMap<>();
        rx.put("pd", 55);

        assertEquals(0, new BigDecimal("55").compareTo(resolve(leftPd, rx)),
                "提示词模板的单值 pd 必须落到左眼瞳距");
        assertEquals(0, new BigDecimal("55").compareTo(resolve(rightPd, rx)),
                "提示词模板的单值 pd 必须落到右眼瞳距");
    }

    @Test
    void splitPd_takesPrecedenceOverSingle() throws Exception {
        Map<String, Object> rx = new LinkedHashMap<>();
        rx.put("leftPd", 55);
        rx.put("rightPd", 54);
        rx.put("pd", 60);

        assertEquals(0, new BigDecimal("55").compareTo(resolve(leftPd, rx)));
        assertEquals(0, new BigDecimal("54").compareTo(resolve(rightPd, rx)),
                "分眼 PD(R)/PD(L) 优先于单值 pd，不得被覆盖");
    }

    @Test
    void partialSplitPd_fallsBackToSingle() throws Exception {
        Map<String, Object> rx = new LinkedHashMap<>();
        rx.put("leftPd", 55);
        rx.put("pd", 54);

        assertEquals(0, new BigDecimal("55").compareTo(resolve(leftPd, rx)));
        assertEquals(0, new BigDecimal("54").compareTo(resolve(rightPd, rx)),
                "只给了单眼时，另一眼回退到单值 pd");
    }

    @Test
    void missingPd_staysNull() throws Exception {
        Map<String, Object> rx = new LinkedHashMap<>();
        rx.put("rightSph", -2.25);
        rx.put("leftSph", -2.00);

        assertNull(resolve(leftPd, rx), "没有瞳距时留 null，绝不编造 0 或常见值");
        assertNull(resolve(rightPd, rx));
        assertNull(resolve(leftPd, null), "处方为空时不得抛异常");
        assertNull(resolve(rightPd, null));
    }

    @Test
    void stringPd_andInvalidPd() throws Exception {
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("pd", "55.5");
        assertEquals(0, new BigDecimal("55.5").compareTo(resolve(leftPd, ok)));
        assertEquals(0, new BigDecimal("55.5").compareTo(resolve(rightPd, ok)));

        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("pd", "有涂改");
        assertNull(resolve(leftPd, bad), "读不清的瞳距一律 null，不猜测");
        assertNull(resolve(rightPd, bad));
    }
}
