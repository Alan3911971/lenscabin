package com.lenscabin.merchant.template;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.entity.FactoryWarehouse;
import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.FactoryWarehouseRepository;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.merchant.config.MerchantStoreScope;
import com.lenscabin.merchant.controller.MerchantInboundController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 新增入库页重设计 + 商家级总仓回归（2026-12-28，LC-INB-BOARD-1228）。
 *
 * 真实缺陷：save() 不写 totalQty/totalAmount（线上 id=1/2 为 NULL）、把零售价当入库进价
 * （商品表另有 costPrice）、「入库日期」死字段、空单可提交、complete() 后端存在但列表页只有
 * 「只读」占位导致待审核单永远无法入库；且系统没有商家级总仓实体（用户口径：一商家一总仓，
 * 新建商家即该商家新总仓）。
 *
 * 纯静态 + Mockito 真实调用 + 真实 Thymeleaf 渲染：不起 Spring、不连库。
 */
class MerchantInboundBoardTest {

    @AfterEach
    void clearSession() { RequestContextHolder.resetRequestAttributes(); }

    private String readRepo(String rel) throws Exception {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }

    private String res(String path) throws Exception {
        try (java.io.InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "资源缺失: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void bindSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("merchantRole", "FACTORY_ADMIN");
        session.setAttribute("storeId", 1L);
        session.setAttribute("factoryId", 1L);
        session.setAttribute("merchantUser", "admin");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static MerchantProduct product(long id, String name, String cost, String retail, int stock, String status, String scope) {
        MerchantProduct p = new MerchantProduct();
        p.setId(id);
        p.setName(name);
        p.setProductCode("LC-" + id);
        p.setCostPrice(cost == null ? null : new BigDecimal(cost));
        p.setRetailPrice(new BigDecimal(retail));
        p.setStock(stock);
        p.setStatus(status);
        p.setGoodsScope(scope);
        p.setMainImage("/uploads/p" + id + ".jpg");
        return p;
    }

    private static FactoryWarehouse warehouse(long id) {
        FactoryWarehouse w = new FactoryWarehouse();
        w.setId(id);
        w.setFactoryId(1L);
        w.setWarehouseName("Demo眼镜工厂总仓");
        w.setWarehouseCode("WH-F1");
        w.setStatus("ACTIVE");
        return w;
    }

    private static Store store(long id, String name) {
        Store s = new Store();
        s.setId(id);
        s.setFactoryId(1L);
        s.setStoreName(name);
        s.setStoreCode("ST" + id);
        s.setStatus("ACTIVE");
        return s;
    }

    private static class Rig {
        InboundOrderRepository inbound = mock(InboundOrderRepository.class);
        StoreStaffRepository staff = mock(StoreStaffRepository.class);
        MerchantProductRepository products = mock(MerchantProductRepository.class);
        FactoryWarehouseRepository warehouses = mock(FactoryWarehouseRepository.class);
        FactoryRepository factories = mock(FactoryRepository.class);
        StoreRepository stores = mock(StoreRepository.class);
        MerchantInboundController controller;

        Rig() {
            controller = new MerchantInboundController(inbound, staff, products, warehouses,
                    factories, stores, new ObjectMapper(), new MerchantStoreScope(stores));
        }

        void base() {
            when(inbound.findAllByOrderByCreatedAtDesc()).thenReturn(new ArrayList<>());
            when(staff.findByStoreIdOrderByCreatedAtDesc(1L)).thenReturn(List.of());
            when(stores.findByFactoryId(1L)).thenReturn(List.of(store(1L, "旗舰店")));
            when(products.findByFactoryId(1L)).thenReturn(List.of(
                    product(2L, "商务钛金方形眼镜", "180.00", "458.00", 130, "ACTIVE", "both"),
                    product(6L, "1.74超薄近视镜片", "120.00", "398.00", 180, "ACTIVE", "both"),
                    product(9L, "无成本价商品", null, "288.00", 10, "ACTIVE", "both"),
                    product(10L, "停用商品", "10.00", "88.00", 5, "INACTIVE", "both"),
                    product(11L, "商城专供", "10.00", "88.00", 5, "ACTIVE", "mall_only")));
            when(products.findById(2L)).thenReturn(Optional.of(product(2L, "商务钛金方形眼镜", "180.00", "458.00", 130, "ACTIVE", "both")));
            when(products.findById(6L)).thenReturn(Optional.of(product(6L, "1.74超薄近视镜片", "120.00", "398.00", 180, "ACTIVE", "both")));
            when(stores.findById(1L)).thenReturn(Optional.of(store(1L, "旗舰店")));
            Factory f = new Factory();
            f.setId(1L); f.setFactoryName("Demo眼镜工厂");
            when(factories.findById(1L)).thenReturn(Optional.of(f));
        }
    }

    // ==================== 静态口径 ====================

    @Test
    void warehouseEntity_isFactoryScopedAndUnique() throws Exception {
        String src = readRepo("mod-common/src/main/java/com/lenscabin/common/entity/FactoryWarehouse.java");
        assertTrue(src.contains("@Table(name = \"lc_factory_warehouse\")"), "缺少商家总仓表");
        assertTrue(src.contains("unique = true"), "factory_id 必须唯一：一个商家一个总仓");
        assertTrue(src.contains("private Long factoryId"), "缺少商家归属");
        assertTrue(src.contains("新建"), "未记录「新建商家即新总仓」口径");
        String order = readRepo("mod-common/src/main/java/com/lenscabin/common/entity/InboundOrder.java");
        assertTrue(order.contains("private String warehouseType"), "入库单未记录仓库类型");
        assertTrue(order.contains("private Long warehouseId"), "入库单未记录仓库归属");
        assertTrue(order.contains("private String warehouseName"), "入库单未记录仓库名称快照");
    }

    @Test
    void controller_locksServerSideRecalcAndWarehouseScope() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantInboundController.java");
        for (String k : new String[]{"o.setTotalQty(totalQty)", "o.setTotalAmount(totalAmount)",
                "getCostPrice()", "unitPrice", "ensureTotalWarehouse", "resolveWarehouse",
                "warehouseOptions", "createWarehouse", "setWarehouseType", "setWarehouseId",
                "setWarehouseName", "已存在相同入库单", "parseItems"}) {
            assertTrue(src.contains(k), "Controller 缺少关键口径: " + k);
        }
        assertFalse(src.contains("@RequestParam(required = false) String inboundDate"),
                "「入库日期」死字段仍被接收（实体无该列，旧版接收后丢弃）");
        assertTrue(src.contains("TYPE_LABELS"), "缺少中文类型映射");
        assertTrue(src.contains("STATUS_LABELS"), "缺少中文状态映射");
    }

    @Test
    void templates_followDesignSystemAndSafeRendering() throws Exception {
        String create = res("templates/merchant/inbound-create.html");
        for (String k : new String[]{"fragments/list-standard :: stats", "<span class=\"sx-n\">1</span>",
                "<span class=\"sx-n\">2</span>", "<span class=\"sx-n\">3</span>",
                "name=\"warehouse\"", "ib-wh-card", "新建总仓", "入库口径说明",
                "costPrice", "textContent", "createElement", "validateForm"}) {
            assertTrue(create.contains(k), "新增入库页缺少: " + k);
        }
        assertFalse(create.contains(".innerHTML") || create.contains("innerHTML =") || create.contains("innerHTML="),
                "禁止 innerHTML 拼服务端文本（注释里的禁令文字不算）");
        assertFalse(create.contains("#numbers.maxValue"), "禁止 Thymeleaf 不存在的表达式");
        assertTrue(create.contains("th:replace=\"~{layout :: head"), "head 片段写法异常");
        assertTrue(create.indexOf("<style>") > create.indexOf("<div th:replace=\"~{layout :: scripts}\"></div>"),
                "私有样式必须在 scripts 之后，否则会被 th:replace 的 head 吞掉");

        String list = res("templates/merchant/inbounds.html");
        for (String k : new String[]{"complete/", "完成入库", "amountText", "warehouseName", "alert-success", "alert-danger", "口径"}) {
            assertTrue(list.contains(k), "列表页缺少: " + k);
        }
    }

    // ==================== Controller 真实调用 ====================

    @Test
    void create_aggregatesRealPoolAndFactoryWarehouse() {
        bindSession();
        Rig r = new Rig(); r.base();
        FactoryWarehouse w = warehouse(11L);
        when(r.warehouses.findByFactoryId(1L)).thenReturn(Optional.empty());
        when(r.warehouses.save(any())).thenAnswer(inv -> { FactoryWarehouse x = inv.getArgument(0); x.setId(11L); return x; });

        Model model = new ExtendedModelMap();
        assertEquals("inbound-create", r.controller.create(model));
        Map<String, Object> m = model.asMap();
        assertEquals("新增入库", m.get("pageTitle"));
        assertTrue(m.containsKey("stats") && m.containsKey("ibProducts") && m.containsKey("ibSuppliers")
                && m.containsKey("ibStaff") && m.containsKey("ibRecent") && m.containsKey("todayText"));
        @SuppressWarnings("unchecked")
        Map<String, Object> total = (Map<String, Object>) m.get("ibTotal");
        assertEquals(true, total.get("exists"));
        assertEquals("Demo眼镜工厂总仓", total.get("name"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> opts = (List<Map<String, Object>>) m.get("ibWarehouses");
        assertEquals("TOTAL:11", opts.get(0).get("value"));
        assertEquals("STORE:1", opts.get(1).get("value"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pool = (List<Map<String, Object>>) m.get("ibProducts");
        assertEquals(3, pool.size(), "仅 ACTIVE 且非 mall_only 可入库");
        assertEquals("180.00", pool.get(0).get("costValue"));
        assertEquals("", pool.get(2).get("costValue"));
        assertEquals(true, pool.get(2).get("costMissing"));
        assertEquals("¥458.00", pool.get(0).get("retailText"));
        verify(r.warehouses, times(1)).save(any());
    }

    @Test
    void save_recalculatesTotalsAndWritesWarehouse() {
        bindSession();
        Rig r = new Rig(); r.base();
        when(r.warehouses.findByFactoryId(1L)).thenReturn(Optional.of(warehouse(11L)));
        String items = "[{\"productId\":2,\"unitPrice\":180.00,\"qty\":3},"
                + "{\"productId\":6,\"unitPrice\":120.00,\"qty\":2}]";
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        assertEquals("redirect:/merchant/inventory/inbounds",
                r.controller.save("测试供应商", "店长张", "PURCHASE", "TOTAL:11", items, "验收", ra));

        ArgumentCaptor<InboundOrder> cap = ArgumentCaptor.forClass(InboundOrder.class);
        verify(r.inbound, times(1)).save(cap.capture());
        InboundOrder o = cap.getValue();
        assertEquals(5, o.getTotalQty(), "服务端应重算总数量");
        assertEquals(new BigDecimal("780.00"), o.getTotalAmount(), "服务端应重算入库成本（180×3+120×2）");
        assertEquals("TOTAL", o.getWarehouseType());
        assertEquals(11L, o.getWarehouseId());
        assertEquals("Demo眼镜工厂总仓", o.getWarehouseName());
        assertEquals("PENDING", o.getStatus());
        assertTrue(o.getOrderNo().startsWith("RK"));
        assertTrue(String.valueOf(ra.getFlashAttributes().get("success")).contains("¥780.00"));
    }

    @Test
    void save_rejectsEmptyItemsAndDuplicateSubmit() {
        bindSession();
        Rig r = new Rig(); r.base();
        when(r.warehouses.findByFactoryId(1L)).thenReturn(Optional.of(warehouse(11L)));
        RedirectAttributesModelMap empty = new RedirectAttributesModelMap();
        r.controller.save("测试供应商", "", "PURCHASE", "TOTAL:11", "[]", "", empty);
        assertNotNull(empty.getFlashAttributes().get("error"));
        verify(r.inbound, never()).save(any());

        // 伪仓库 id 拒绝
        RedirectAttributesModelMap badWh = new RedirectAttributesModelMap();
        r.controller.save("测试供应商", "", "PURCHASE", "TOTAL:999",
                "[{\"productId\":2,\"unitPrice\":180,\"qty\":1}]", "", badWh);
        assertNotNull(badWh.getFlashAttributes().get("error"));
        verify(r.inbound, never()).save(any());

        // 首次保存后，10 秒内同内容再提交应复用而不二次写库
        String items = "[{\"productId\":2,\"unitPrice\":180,\"qty\":1}]";
        r.controller.save("测试供应商", "", "PURCHASE", "TOTAL:11", items, "", new RedirectAttributesModelMap());
        ArgumentCaptor<InboundOrder> cap = ArgumentCaptor.forClass(InboundOrder.class);
        verify(r.inbound).save(cap.capture());
        InboundOrder saved = cap.getValue();
        when(r.inbound.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(saved));
        RedirectAttributesModelMap dup = new RedirectAttributesModelMap();
        r.controller.save("测试供应商", "", "PURCHASE", "TOTAL:11", items, "", dup);
        verify(r.inbound, times(1)).save(any());
        assertTrue(String.valueOf(dup.getFlashAttributes().get("success")).contains("未重复创建"));
    }

    @Test
    void complete_addsStockWithSameUnitPriceScope() {
        bindSession();
        Rig r = new Rig(); r.base();
        InboundOrder o = new InboundOrder();
        o.setId(7L);
        o.setStatus("PENDING");
        o.setItemsJson("[{\"id\":2,\"productId\":2,\"unitPrice\":180.00,\"price\":180.00,\"qty\":3,\"quantity\":3}]");
        when(r.inbound.findById(7L)).thenReturn(Optional.of(o));
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        assertEquals("redirect:/merchant/inventory/inbounds", r.controller.complete(7L, ra));
        ArgumentCaptor<MerchantProduct> cap = ArgumentCaptor.forClass(MerchantProduct.class);
        verify(r.products).save(cap.capture());
        assertEquals(133, cap.getValue().getStock(), "库存应按明细数量累加 130→133");
        assertEquals("APPROVED", o.getStatus());
        assertEquals(3, o.getTotalQty());
        assertEquals(new BigDecimal("540.00"), o.getTotalAmount());
        assertTrue(String.valueOf(ra.getFlashAttributes().get("success")).contains("¥540.00"));
    }

    @Test
    void createWarehouse_isIdempotent() {
        bindSession();
        Rig r = new Rig(); r.base();
        when(r.warehouses.findByFactoryId(1L)).thenReturn(Optional.of(warehouse(11L)));
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        assertEquals("redirect:/merchant/inventory/inbounds/create", r.controller.createWarehouse(ra));
        verify(r.warehouses, never()).save(any());
        assertTrue(String.valueOf(ra.getFlashAttributes().get("success")).contains("已存在"));
    }

    // ==================== 真实 Thymeleaf 渲染 ====================

    @Test
    void pages_renderFullyWithDataAndEmptyState() {
        bindSession();
        Rig r = new Rig(); r.base();
        when(r.warehouses.findByFactoryId(1L)).thenReturn(Optional.of(warehouse(11L)));

        Model cm = new ExtendedModelMap();
        r.controller.create(cm);
        String createHtml = render("inbound-create", cm.asMap());
        assertTrue(createHtml.contains("</html>"), "新增入库页渲染截断");
        assertTrue(createHtml.contains("Demo眼镜工厂总仓"), "未渲染商家总仓信息卡");
        assertTrue(createHtml.contains("TOTAL:11") && createHtml.contains("STORE:1"), "未渲染仓库下拉");
        assertTrue(createHtml.contains("¥458.00") && createHtml.contains("待填成本价"), "成本价口径未渲染");
        assertTrue(createHtml.contains("入库口径说明"), "缺少口径说明");

        Model lm = new ExtendedModelMap();
        r.controller.list(null, null, null, lm);
        String listHtml = render("inbounds", lm.asMap());
        assertTrue(listHtml.contains("</html>"), "列表页渲染截断");
        assertTrue(listHtml.contains("暂无入库单"), "缺少真实空态");
        assertTrue(listHtml.contains("入库成本总额"), "缺少指标卡");

        // 有数据场景：手写一张已入库单，验证完成入库入口只在 PENDING 出现
        InboundOrder pending = new InboundOrder();
        pending.setId(8L); pending.setOrderNo("RK202612280001"); pending.setInboundType("PURCHASE");
        pending.setStatus("PENDING"); pending.setTotalQty(3); pending.setTotalAmount(new BigDecimal("540.00"));
        pending.setWarehouseType("TOTAL"); pending.setWarehouseId(11L); pending.setWarehouseName("Demo眼镜工厂总仓");
        pending.setCreatedAt(LocalDateTime.now()); pending.setStoreId(1L); pending.setSupplierName("测试供应商");
        when(r.inbound.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(pending));
        Model lm2 = new ExtendedModelMap();
        r.controller.list(null, null, null, lm2);
        String list2 = render("inbounds", lm2.asMap());
        assertTrue(list2.contains("</html>"), "有数据列表页渲染截断");
        assertTrue(list2.contains("complete/8"), "待审核单缺少完成入库入口");
        assertTrue(list2.contains("¥540.00") && list2.contains("Demo眼镜工厂总仓"), "金额/仓库未渲染");
        assertFalse(list2.contains(">PENDING<") || list2.contains(">APPROVED<"), "模板仍吐英文状态码");
    }

    private static Path templatesDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c.resolve("merchant");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    private static String render(String template, Map<String, Object> vars) {
        org.thymeleaf.spring6.SpringTemplateEngine e = new org.thymeleaf.spring6.SpringTemplateEngine();
        org.springframework.context.support.StaticApplicationContext actx =
                new org.springframework.context.support.StaticApplicationContext();
        actx.refresh();
        org.thymeleaf.templateresolver.FileTemplateResolver r = new org.thymeleaf.templateresolver.FileTemplateResolver();
        r.setPrefix(templatesDir().toString() + java.io.File.separator);
        r.setSuffix(".html");
        r.setCharacterEncoding(StandardCharsets.UTF_8.name());
        r.setCacheable(false);
        e.setTemplateResolver(r);
        e.setTemplateEngineMessageSource(actx);
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest();
        req.setContextPath("");
        org.springframework.mock.web.MockHttpServletResponse resp = new org.springframework.mock.web.MockHttpServletResponse();
        org.thymeleaf.web.IWebExchange exchange = org.thymeleaf.web.servlet.JakartaServletWebApplication
                .buildApplication(new org.springframework.mock.web.MockServletContext()).buildExchange(req, resp);
        Map<String, Object> all = new HashMap<>(vars);
        return e.process(template, new org.thymeleaf.context.WebContext(
                exchange, java.util.Locale.SIMPLIFIED_CHINESE, all));
    }
}
