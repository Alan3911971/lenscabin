package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.StoreInventoryLog;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreInventoryLogRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import com.lenscabin.merchant.service.StoreShelfService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * 商品四类区分 + 自定义商品闭环回归锁（2026-12-30，LC-PROD-KIND-1230）。
 *
 * <p>用户口径（2026-12-30）：</p>
 * <ul>
 *   <li>商品列表必须区分 成品 / 套餐 / 镜架 / 镜片；</li>
 *   <li>自定义商品自动入库，开单后自动出库，完成闭环；</li>
 *   <li>自定义商品没补全信息，不能在商城上架；</li>
 *   <li>手动开单和智能开单不受限制。</li>
 * </ul>
 *
 * <p>纯 Mockito + 反射，不起 Spring 上下文、不连库。</p>
 */
class MerchantProductKindLoopTest {

    private MerchantAppAiController aiController;
    private MerchantProductRepository productRepo;
    private StoreRepository storeRepo;
    private StoreFrameInventoryRepository frameInvRepo;
    private StoreInventoryLogRepository invLogRepo;

    @BeforeEach
    void setUp() {
        productRepo = mock(MerchantProductRepository.class);
        storeRepo = mock(StoreRepository.class);
        frameInvRepo = mock(StoreFrameInventoryRepository.class);
        invLogRepo = mock(StoreInventoryLogRepository.class);

        aiController = new MerchantAppAiController(
                mock(AiSalesAgentOrderDraftRepository.class),
                mock(SpectacleOrderRepository.class),
                mock(GuideOrderPricingService.class),
                new ObjectMapper(),
                mock(AgentRouter.class),
                mock(MerchantWechatPayService.class));

        ReflectionTestUtils.setField(aiController, "productRepo", productRepo);
        ReflectionTestUtils.setField(aiController, "storeRepo", storeRepo);
        ReflectionTestUtils.setField(aiController, "frameInvRepo", frameInvRepo);
        ReflectionTestUtils.setField(aiController, "invLogRepo", invLogRepo);

        Store st = new Store();
        st.setId(1L);
        st.setFactoryId(1L);
        when(storeRepo.findById(anyLong())).thenReturn(Optional.of(st));
    }

    // ==================== 一、商品四类 ====================

    @Test
    void productTypes_mustCoverFourKinds() {
        Map<String, String> types = MerchantProductController.PRODUCT_TYPES;
        assertEquals("成品", types.get(MerchantProduct.TYPE_FINISHED), "成品必须是一等公民类型");
        assertEquals("套餐", types.get(MerchantProduct.TYPE_PACKAGE), "套餐必须是一等公民类型");
        assertEquals("镜架", types.get(MerchantProduct.TYPE_FRAME));
        assertEquals("镜片", types.get(MerchantProduct.TYPE_LENS));
        // 存量 7 类不能被挤掉
        assertTrue(types.containsKey(MerchantProduct.TYPE_SUNGLASSES));
        assertTrue(types.containsKey(MerchantProduct.TYPE_KIDS));
    }

    @Test
    void typeFilter_mustActuallyFilter() throws Exception {
        // 回归锁：type 参数此前只收不用 —— 进了 model 却从未参与过滤，
        // 页面选「镜架」列表照样全量，界面在骗人。
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantProductController.java");
        assertTrue(src.contains("final String fType"),
                "type 必须先归一成 fType 再参与过滤");
        assertTrue(src.contains("fType.equals(p.getType()"),
                "过滤条件必须真的比对 p.getType()，否则等于没过滤");
    }

    /** 向上找仓库根：surefire 的 user.dir 可能是模块目录也可能是仓库根，两种都要能读到 */
    private String readRepo(String rel) throws Exception {
        java.nio.file.Path cur = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            java.nio.file.Path p = cur.resolve(rel);
            if (java.nio.file.Files.isRegularFile(p)) {
                return java.nio.file.Files.readString(p, java.nio.charset.StandardCharsets.UTF_8);
            }
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }

    // ==================== 二、待补全禁止上架 ====================

    @Test
    void incompleteProduct_mustNotBeListedByShelfService() {
        MerchantProduct p = new MerchantProduct();
        p.setId(9L);
        p.setFactoryId(1L);
        p.setName("国仔1015 C1");
        p.setStatus("INACTIVE");
        p.setInfoIncomplete(Boolean.TRUE);
        when(productRepo.findById(9L)).thenReturn(Optional.of(p));

        StoreShelfService svc = new StoreShelfService(productRepo, storeRepo);
        Map<String, Object> r = svc.shelf(9L, "ACTIVE", 1L, null);

        assertEquals(Boolean.FALSE, r.get("success"), "待补全商品上架必须被拒");
        assertTrue(String.valueOf(r.get("message")).contains("补全"),
                "拒绝原因必须说清是待补全，不能含糊");
        verify(productRepo, never()).save(any());
    }

    @Test
    void completedProduct_canBeListed() {
        MerchantProduct p = new MerchantProduct();
        p.setId(9L);
        p.setFactoryId(1L);
        p.setName("国仔1015 C1");
        p.setStatus("INACTIVE");
        p.setInfoIncomplete(Boolean.FALSE);   // 已补全
        when(productRepo.findById(9L)).thenReturn(Optional.of(p));

        StoreShelfService svc = new StoreShelfService(productRepo, storeRepo);
        Map<String, Object> r = svc.shelf(9L, "ACTIVE", 1L, null);

        assertEquals(Boolean.TRUE, r.get("success"), "补全后必须允许上架，不能永久锁死");
    }

    @Test
    void toggleStatus_mustBlockIncomplete() {
        MerchantProduct p = new MerchantProduct();
        p.setId(9L);
        p.setFactoryId(1L);
        p.setName("国仔1015 C1");
        p.setStatus("INACTIVE");
        p.setInfoIncomplete(Boolean.TRUE);
        when(productRepo.findById(9L)).thenReturn(Optional.of(p));

        MerchantProductController c = new MerchantProductController(
                mock(com.lenscabin.common.repository.LensProductRepository.class),
                productRepo,
                mock(com.lenscabin.common.repository.StoreProductRepository.class),
                mock(com.lenscabin.common.repository.CategoryRepository.class),
                mock(com.lenscabin.common.repository.ProductRepository.class));

        Map<String, Object> r = c.toggleProductStatus(9L, "ACTIVE");
        assertEquals(Boolean.FALSE, r.get("success"), "toggle-status 也必须拦住待补全商品");
        verify(productRepo, never()).save(any());
    }

    // ==================== 三、自定义商品建档 + 入库 + 出库 ====================

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> archive(List<Map<String, Object>> items) throws Exception {
        Method m = MerchantAppAiController.class.getDeclaredMethod("archiveCustomProducts",
                List.class, Long.class, Long.class, String.class);
        m.setAccessible(true);
        return (List<Map<String, Object>>) m.invoke(aiController, items, 1L, 1L, "GO20261230TEST");
    }

    private Map<String, Object> customItem(String name, String type, String price) {
        Map<String, Object> it = new LinkedHashMap<>();
        it.put("code", name);
        it.put("productId", null);
        it.put("name", name);
        it.put("type", type);
        it.put("qty", 1);
        it.put("price", new BigDecimal(price));
        it.put("matched", false);
        return it;
    }

    @Test
    void customProduct_mustBeArchivedAsIncompleteAndInbound() throws Exception {
        // 商品库里没有这款
        when(productRepo.findByFactoryVisibleToStore(anyLong(), anyLong())).thenReturn(new ArrayList<>());
        when(productRepo.save(any(MerchantProduct.class))).thenAnswer(inv -> {
            MerchantProduct p = inv.getArgument(0);
            p.setId(77L);
            return p;
        });
        when(frameInvRepo.findByStoreIdAndFrameId(anyLong(), anyLong())).thenReturn(Optional.empty());

        List<Map<String, Object>> items = new ArrayList<>();
        items.add(customItem("国仔1015 C1", "FRAME", "42.00"));

        List<Map<String, Object>> archived = archive(items);

        assertEquals(1, archived.size(), "自定义商品必须建档");
        // 建档口径：待补全 + 不可上架 + 记来源单号
        org.mockito.ArgumentCaptor<MerchantProduct> cap =
                org.mockito.ArgumentCaptor.forClass(MerchantProduct.class);
        verify(productRepo).save(cap.capture());
        MerchantProduct saved = cap.getValue();
        assertEquals(Boolean.TRUE, saved.getInfoIncomplete(), "建档必须标记待补全");
        assertEquals("INACTIVE", saved.getStatus(), "建档必须下架，绝不能直接进商城");
        assertEquals("GO20261230TEST", saved.getSourceOrderNo(), "必须记来源单号便于回溯");
        assertEquals(MerchantProduct.TYPE_FRAME, saved.getType());

        // 明细行回填真实商品 id，闭环才接得上
        assertEquals(77L, items.get(0).get("productId"), "建档后必须回填 productId");

        // 自动入库：门店仓 +1 且写流水
        org.mockito.ArgumentCaptor<StoreFrameInventory> invCap =
                org.mockito.ArgumentCaptor.forClass(StoreFrameInventory.class);
        verify(frameInvRepo).save(invCap.capture());
        assertEquals(1, invCap.getValue().getQuantity(), "自定义商品必须自动入库 1 件");

        org.mockito.ArgumentCaptor<StoreInventoryLog> logCap =
                org.mockito.ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals("INBOUND", logCap.getValue().getOperationType(), "入库必须写 INBOUND 流水");
        assertEquals(1, logCap.getValue().getQuantity());
    }

    @Test
    void sameNameProduct_mustBeReusedNotDuplicated() throws Exception {
        MerchantProduct exist = new MerchantProduct();
        exist.setId(55L);
        exist.setFactoryId(1L);
        exist.setName("国仔1015 C1");
        exist.setInfoIncomplete(Boolean.TRUE);
        when(productRepo.findByFactoryVisibleToStore(anyLong(), anyLong())).thenReturn(List.of(exist));
        when(frameInvRepo.findByStoreIdAndFrameId(anyLong(), anyLong())).thenReturn(Optional.empty());

        List<Map<String, Object>> items = new ArrayList<>();
        items.add(customItem("国仔1015 C1", "FRAME", "42.00"));

        archive(items);

        verify(productRepo, never()).save(any(MerchantProduct.class));
        assertEquals(55L, items.get(0).get("productId"), "同名必须复用已有商品，不能每次开单都建重复档");
    }

    @Test
    void outbound_mustDeductAndWriteLog() throws Exception {
        StoreFrameInventory inv = new StoreFrameInventory();
        inv.setStoreId(1L);
        inv.setFrameId(77L);
        inv.setQuantity(1);
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 77L)).thenReturn(Optional.of(inv));

        Method m = MerchantAppAiController.class.getDeclaredMethod("outboundStoreStock",
                Long.class, Long.class, String.class, int.class, String.class, String.class);
        m.setAccessible(true);
        m.invoke(aiController, 1L, 77L, "国仔1015 C1", 1, "测试员", "开单自动出库");

        assertEquals(0, inv.getQuantity(), "开单后必须自动出库，闭环才完成");

        org.mockito.ArgumentCaptor<StoreInventoryLog> logCap =
                org.mockito.ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals("OUTBOUND", logCap.getValue().getOperationType());
        assertEquals(-1, logCap.getValue().getQuantity(), "出库流水数量必须为负");
    }

    @Test
    void archiveFailure_mustNotThrow() throws Exception {
        // 用户明确「手动开单和智能开单不受限制」：建档写库炸了也绝不能把一笔真实成交拒掉
        when(productRepo.findByFactoryVisibleToStore(anyLong(), anyLong())).thenThrow(new RuntimeException("库挂了"));

        List<Map<String, Object>> items = new ArrayList<>();
        items.add(customItem("国仔1015 C1", "FRAME", "42.00"));

        List<Map<String, Object>> archived = archive(items);
        assertTrue(archived.isEmpty(), "失败时如实返回空，不假装建档成功");
        assertNull(items.get(0).get("productId"), "失败时不得回填假 id");
    }
}
