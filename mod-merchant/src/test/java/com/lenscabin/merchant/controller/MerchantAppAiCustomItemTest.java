package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.entity.AiSalesAgentOrderDraft;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * AI 开单「商品库没有这款货时不阻塞开单」回归锁（2026-12-30）。
 *
 * <p>生产实测背景：用户拍了一张真实销货单（大宝/小宝两副），AI 处方识别全对、拆单正确，
 * 但草稿 #26/#27 的 frameName「国仔1015 C1」/「1008 C2」、lensName「轻松控1.56 PMC」
 * 在门店 1 的 34 款商品池里一个都匹配不上 → items 为空 →
 * 缺项「商品（编码未识别或商品库无此货）」→ 整单开不出来。
 * 导购拍完照还得手工重选商品，AI 只省了抄处方这一步。</p>
 *
 * <p>修复口径：匹配不上的商品按「自定义商品」建行（productId=null、matched=false），
 * 单价取草稿里 AI 从单据读到的值，绝不按商品库同类商品估算；
 * 含自定义商品时一律不参与套餐匹配（套餐按 id 严格相等，null 会凑出假命中导致少收钱）。</p>
 *
 * <p>纯 Mockito + 反射调私有 precheck，不起 Spring 上下文、不连库。</p>
 */
class MerchantAppAiCustomItemTest {

    private MerchantAppAiController controller;
    private MerchantProductRepository productRepo;
    private StoreRepository storeRepo;

    @BeforeEach
    void setUp() {
        productRepo = mock(MerchantProductRepository.class);
        storeRepo = mock(StoreRepository.class);

        controller = new MerchantAppAiController(
                mock(AiSalesAgentOrderDraftRepository.class),
                mock(SpectacleOrderRepository.class),
                mock(GuideOrderPricingService.class),
                new ObjectMapper(),
                mock(AgentRouter.class),
                mock(MerchantWechatPayService.class));

        ReflectionTestUtils.setField(controller, "productRepo", productRepo);
        ReflectionTestUtils.setField(controller, "storeRepo", storeRepo);

        Store st = new Store();
        st.setId(1L);
        st.setFactoryId(1L);
        when(storeRepo.findById(anyLong())).thenReturn(Optional.of(st));

        // 门店 1 的商品池：只有几款，刻意不含单据上的 1015 C1 / 1008 C2 / 轻松控
        List<MerchantProduct> pool = new ArrayList<>();
        pool.add(product(1L, "黑金系列复古圆框眼镜", "288.00"));
        pool.add(product(2L, "商务钛金方形眼镜", "458.00"));
        when(productRepo.findByFactoryVisibleToStore(anyLong(), anyLong())).thenReturn(pool);
    }

    private MerchantProduct product(Long id, String name, String price) {
        MerchantProduct p = new MerchantProduct();
        p.setId(id);
        p.setName(name);
        p.setStatus("ACTIVE");
        p.setRetailPrice(new BigDecimal(price));
        p.setType("FRAME");
        return p;
    }

    /** 模拟生产实测那张草稿：镜架/镜片在商品库里都找不到，镜架单价 42 来自单据均摊 */
    private AiSalesAgentOrderDraft draft() {
        AiSalesAgentOrderDraft d = new AiSalesAgentOrderDraft();
        d.setId(26L);
        d.setStoreId(1L);
        d.setDraftStatus("PENDING");
        d.setCustomerName("大宝");
        d.setCustomerPhone("13800138000");
        d.setPrescription("{\"rightSph\":-2.25,\"leftSph\":-2.00,\"leftCyl\":-0.25,\"leftAxis\":100,\"pd\":55}");
        d.setFrameName("国仔1015 C1");
        d.setFramePrice(new BigDecimal("42.00"));
        d.setLensName("轻松控1.56 PMC");
        d.setLensPrice(BigDecimal.ZERO);
        d.setTotalAmount(new BigDecimal("562.00"));
        d.setItemsJson("[{\"code\":null,\"qty\":1}]");   // 生产实测落库就是这个形状
        return d;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> precheck(AiSalesAgentOrderDraft d) throws Exception {
        Method m = MerchantAppAiController.class.getDeclaredMethod("precheck",
                AiSalesAgentOrderDraft.class, Long.class, String.class, String.class,
                BigDecimal.class, String.class, String.class, Long.class);
        m.setAccessible(true);
        return (Map<String, Object>) m.invoke(controller, d, 1L, "", "", null, "", "", null);
    }

    @Test
    void unmatchedGoods_mustNotBlockOrder() throws Exception {
        Map<String, Object> pc = precheck(draft());

        List<String> miss = (List<String>) pc.get("missing");
        assertFalse(miss.contains("商品（编码未识别或商品库无此货）"),
                "商品库没有这款货时不得再算缺项 —— 生产实测就是被这一项卡死开不出单");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");
        assertEquals(2, items.size(), "镜架与镜片各建一条自定义商品行");
    }

    @Test
    void customItem_keepsSlipPriceAndFlagsUnmatched() throws Exception {
        Map<String, Object> pc = precheck(draft());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");
        Map<String, Object> frame = items.stream()
                .filter(it -> "FRAME".equals(it.get("type"))).findFirst().orElseThrow();

        assertEquals("国仔1015 C1", frame.get("name"), "名称照草稿原样保留");
        assertNull(frame.get("productId"), "库外商品不得编造 productId");
        assertEquals(Boolean.FALSE, frame.get("matched"), "必须标记为未匹配，前端据此提示");
        assertEquals(0, new BigDecimal("42.00").compareTo((BigDecimal) frame.get("price")),
                "单价必须取草稿里 AI 从单据读到的 42，绝不按商品库同类商品估算");
    }

    @Test
    void customItem_neverJoinsPackageMatch() throws Exception {
        Map<String, Object> pc = precheck(draft());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> candidates = (List<Map<String, Object>>) pc.get("packageCandidates");
        assertTrue(candidates.isEmpty(),
                "含 productId=null 的自定义商品时一律不参与套餐匹配（按 id 严格相等，null 会凑出假命中导致少收钱）");
        assertNull(pc.get("package"));
    }

    @Test
    void unmatchedCodes_stillReportedForGuide() throws Exception {
        Map<String, Object> pc = precheck(draft());

        @SuppressWarnings("unchecked")
        List<String> unmatched = (List<String>) pc.get("unmatchedCodes");
        assertTrue(unmatched.contains("国仔1015 C1"), "仍要告知导购哪些是库外商品");
        assertTrue(unmatched.contains("轻松控1.56 PMC"));
    }

    @Test
    void matchedGoods_stillUseProductPrice() throws Exception {
        AiSalesAgentOrderDraft d = draft();
        d.setFrameName("黑金系列复古圆框眼镜");   // 商品库里有这款

        Map<String, Object> pc = precheck(d);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");
        Map<String, Object> frame = items.stream()
                .filter(it -> "FRAME".equals(it.get("type"))).findFirst().orElseThrow();

        assertEquals(1L, frame.get("productId"), "匹配得上就必须挂真实商品 id");
        assertEquals(Boolean.TRUE, frame.get("matched"));
        assertEquals(0, new BigDecimal("288.00").compareTo((BigDecimal) frame.get("price")),
                "匹配得上时用商品库零售价，不受草稿 framePrice 影响");
    }

    /* ============ 坑 2026-12-30-20：编造 LC-001 把单据 42 元镜架覆盖成 288 元商品 ============ */

    private AiSalesAgentOrderDraft slipDraftWithFabricatedCode() {
        AiSalesAgentOrderDraft d = draft();
        d.setId(33L);
        d.setCustomerName("小宝");
        d.setFrameName("小宝 1008 C2");
        d.setFramePrice(new BigDecimal("42.00"));
        d.setLensName("轻松控 1.56 PMC");
        d.setLensPrice(new BigDecimal("520.00"));
        d.setTotalAmount(new BigDecimal("565.00"));   // 520 + 42 + 运费 6÷2=3
        d.setItemsJson("[{\"code\":\"LC-001\",\"qty\":1}]");
        return d;
    }

    @Test
    @SuppressWarnings("unchecked")
    void fabricatedCode_mustNotReplaceSlipPriceWith288Product() throws Exception {
        Map<String, Object> pc = precheck(slipDraftWithFabricatedCode());
        List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");

        assertEquals(2, items.size(), "镜架与镜片应各建一条按单据价的自定义商品行");
        for (Map<String, Object> it : items) {
            assertNull(it.get("productId"), "编造编码不得挂上商品库里另一款商品");
            assertNotEquals(new BigDecimal("288.00"), it.get("price"), "明细中绝不能出现 288 元商品价");
        }
        Map<String, Object> frame = items.stream()
                .filter(it -> "FRAME".equals(it.get("type"))).findFirst().orElseThrow();
        Map<String, Object> lens = items.stream()
                .filter(it -> "LENS".equals(it.get("type"))).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("42.00").compareTo((BigDecimal) frame.get("price")),
                "镜架必须是单据共价均摊 42 元");
        assertEquals(0, new BigDecimal("520.00").compareTo((BigDecimal) lens.get("price")),
                "镜片必须是单据 520 元");
        assertEquals(0, new BigDecimal("562.00").compareTo((BigDecimal) pc.get("goodsTotal")),
                "商品合计按单据明细 42+520=562（运费 3 元计入实收 565）");
        assertEquals(0, new BigDecimal("565.00").compareTo((BigDecimal) pc.get("declaredAmount")),
                "实收按单据明细还原 565 元，不得被 288 覆盖");
    }

    @Test
    void realCode_matchingDraftName_stillUsesProductPrice() throws Exception {
        AiSalesAgentOrderDraft d = slipDraftWithFabricatedCode();
        d.setFrameName("黑金系列复古圆框眼镜");   // 与 LC-001 命中的商品同名 → 真编码
        d.setItemsJson("[{\"code\":\"LC-001\",\"qty\":1}]");
        // 给商品补 productNo=LC-001
        productRepo.findByFactoryVisibleToStore(anyLong(), anyLong()).get(0).setProductNo("LC-001");

        Map<String, Object> pc = precheck(d);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");
        Map<String, Object> frame = items.stream()
                .filter(it -> "LC-001".equals(it.get("code"))).findFirst().orElseThrow();
        assertEquals(1L, frame.get("productId"), "照片上真实出现且品名一致时仍按编码匹配");
        assertEquals(0, new BigDecimal("288.00").compareTo((BigDecimal) frame.get("price")));
    }

    /** 新版 Agent 把 frameName/lensName 合成进 items_json：库外品名必须按草稿单据价建自定义商品行 */
    @Test
    @SuppressWarnings("unchecked")
    void nameItemsInJson_mustBecomeCustomItemsWithSlipPrice() throws Exception {
        AiSalesAgentOrderDraft d = slipDraftWithFabricatedCode();
        d.setItemsJson("[{\"code\":\"小宝 1008 C2\",\"qty\":1},{\"code\":\"轻松控 1.56 PMC\",\"qty\":1}]");

        Map<String, Object> pc = precheck(d);
        List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");
        assertEquals(2, items.size(), "草稿里的镜架名和镜片名都要建行，不得因查不到商品而清空");
        Map<String, Object> frame = items.stream()
                .filter(it -> "FRAME".equals(it.get("type"))).findFirst().orElseThrow();
        Map<String, Object> lens = items.stream()
                .filter(it -> "LENS".equals(it.get("type"))).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("42.00").compareTo((BigDecimal) frame.get("price")));
        assertEquals(0, new BigDecimal("520.00").compareTo((BigDecimal) lens.get("price")));
        assertEquals(0, new BigDecimal("562.00").compareTo((BigDecimal) pc.get("goodsTotal")));
        assertEquals(0, new BigDecimal("565.00").compareTo((BigDecimal) pc.get("declaredAmount")));
    }
}
