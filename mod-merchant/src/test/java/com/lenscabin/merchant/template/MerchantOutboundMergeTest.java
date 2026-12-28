package com.lenscabin.merchant.template;

import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.merchant.config.MerchantStoreScope;
import com.lenscabin.merchant.controller.MerchantOutboundController;
import com.lenscabin.merchant.controller.MerchantWarehouseController;
import com.lenscabin.merchant.service.TransferService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 出库入口合并回归测试（2026-12-27，LC-OUT-MERGE-1227）。
 *
 * <p>合并前：侧栏「总仓出库」(/merchant/warehouse/outbound -> TransferOrder)、
 * 「配货出库与结算」(/merchant/inventory/transfers?direction=outbound -> 同一张 TransferOrder)
 * 与「出库管理」(/merchant/inventory/outbounds -> OutboundOrder) 三处入口并存，
 * 菜单重复、两套口径、两套视觉。合并后只保留「出库管理」一个入口，商家双视图、
 * 门店单视图，旧路由全部 302 到合并页；锁死菜单唯一性、双表聚合、中文标签、
 * 角色边界与真实 Thymeleaf 渲染。</p>
 */
class MerchantOutboundMergeTest {

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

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

    private void bindSession(String role, Long storeId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("merchantRole", role);
        session.setAttribute("storeId", storeId);
        session.setAttribute("merchantUser", "FACTORY_ADMIN".equals(role) ? "admin" : "store-user");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private MerchantOutboundController controller(OutboundOrderRepository outboundRepo,
                                                   StoreRepository storeRepo,
                                                   TransferService transferService) {
        // 2026-12-28：统一新增出库页需要更多真实仓储；列表页回归只用到前四个依赖
        return new MerchantOutboundController(outboundRepo, transferService,
                new MerchantStoreScope(storeRepo), storeRepo,
                mock(com.lenscabin.common.repository.FactoryWarehouseRepository.class),
                mock(com.lenscabin.common.repository.FactoryRepository.class),
                mock(com.lenscabin.common.repository.MerchantProductRepository.class),
                mock(com.lenscabin.common.repository.StoreFrameInventoryRepository.class),
                new com.fasterxml.jackson.databind.ObjectMapper());
    }

    private static TransferOrder transfer(Long id, String status, String settlement) {
        TransferOrder o = new TransferOrder();
        o.setId(id);
        o.setTransferNo("TR20261227000" + id);
        o.setFromStoreId(1L);
        o.setToStoreId(2L);
        o.setFromStoreName("总仓");
        o.setToStoreName("旗舰店");
        o.setTotalQty(10);
        o.setTotalAmount(new BigDecimal("100.00"));
        o.setStatus(status);
        o.setSettlementStatus(settlement);
        o.setSettledAmount(BigDecimal.ZERO);
        o.setCreatedAt(LocalDateTime.of(2026, 12, 27, 10, 0));
        return o;
    }

    private static OutboundOrder outbound(Long id, String type, String status) {
        OutboundOrder o = new OutboundOrder();
        o.setId(id);
        o.setOrderNo("CK20261227000" + id);
        o.setStoreId(1L);
        o.setOutboundType(type);
        o.setRelatedOrderNo("SO-1");
        o.setTotalQty(4);
        o.setTotalAmount(new BigDecimal("48.00"));
        o.setStatus(status);
        o.setCreatedBy("店员甲");
        o.setCreatedAt(LocalDateTime.of(2026, 12, 27, 11, 0));
        return o;
    }

    @Test
    void sidebar_hasSingleOutboundEntryAndNoDuplicateMenus() throws Exception {
        String layout = readRepo("mod-merchant/src/main/resources/templates/merchant/layout.html");
        // 剔除 Thymeleaf 注释块（注释里会记录旧路由以便溯源），只校验生效的导航 DOM
        layout = layout.replaceAll("(?s)/\\*[-!]?\\s*.*?\\*/", "");
        assertEquals(1, layout.split("/merchant/inventory/outbounds", -1).length - 1,
                "侧栏应只有一个出库管理入口");
        assertFalse(layout.contains(">总仓出库<"), "侧栏仍残留「总仓出库」重复入口");
        assertFalse(layout.contains(">配货出库与结算<"), "侧栏仍残留「配货出库与结算」重复入口");
        assertFalse(layout.contains("/merchant/warehouse/outbound"), "侧栏仍指向旧总仓出库路由");
        assertTrue(layout.contains(">配货对账<"), "门店「配货对账」入口应保留");

        String dash = readRepo("mod-merchant/src/main/resources/templates/merchant/merchant-dashboard.html");
        assertTrue(dash.contains("/merchant/inventory/outbounds(tab='warehouse')"),
                "仪表盘快捷卡仍指向旧总仓出库路由");
        assertFalse(dash.contains("/merchant/warehouse/outbound"), "仪表盘仍含旧路由");
    }

    @Test
    void factoryAdmin_defaultWarehouseTab_aggregatesBothTablesWithChineseLabels() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        OutboundOrderRepository outboundRepo = mock(OutboundOrderRepository.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        TransferService transferService = mock(TransferService.class);
        when(transferService.getAllTransfers()).thenReturn(List.of(
                transfer(1L, "CONFIRMED", "UNSETTLED"),
                transfer(2L, "PENDING", "UNSETTLED")));
        when(outboundRepo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(outbound(8L, "SALE", "APPROVED")));
        when(storeRepo.findById(1L)).thenReturn(java.util.Optional.empty());

        Model model = new ExtendedModelMap();
        String view = controller(outboundRepo, storeRepo, transferService)
                .list(null, null, null, null, null, null, model);

        assertEquals("outbounds", view);
        assertEquals("warehouse", model.getAttribute("activeTab"));
        assertEquals(true, model.getAttribute("factoryAdmin"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> whRows = (List<Map<String, Object>>) model.getAttribute("warehouseRows");
        assertEquals(2, whRows.size(), "总仓出库视图应展示全部 TransferOrder");
        assertEquals("已确认", whRows.get(0).get("statusLabel"));
        assertEquals("待结算", whRows.get(0).get("settlementLabel"));
        assertEquals("¥100.00", whRows.get(0).get("dueText"));
        assertEquals("100.00", whRows.get(0).get("due"));
        assertEquals("待门店确认", whRows.get(1).get("statusLabel"));
        assertEquals("—", whRows.get(1).get("settlementLabel"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> settlement = (List<Map<String, Object>>) model.getAttribute("storeSettlements");
        assertEquals(1, settlement.size(), "结算汇总只统计已确认单据");
        assertEquals("¥100.00", settlement.get(0).get("dueText"));
        assertEquals("¥100.00", model.getAttribute("pendingSettlementTotal"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> storeRows = (List<Map<String, Object>>) model.getAttribute("storeRows");
        assertEquals(1, storeRows.size(), "门店出库单数据应同时聚合供切换视图使用");
        assertEquals("销售出库", storeRows.get(0).get("typeLabel"));
        assertEquals("已出库", storeRows.get(0).get("statusLabel"));
    }

    @Test
    void factoryAdmin_storeTabAndStoreRole_keepScopeBoundary() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        OutboundOrderRepository outboundRepo = mock(OutboundOrderRepository.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        TransferService transferService = mock(TransferService.class);
        when(transferService.getAllTransfers()).thenReturn(List.of(transfer(1L, "CONFIRMED", "SETTLED")));
        when(outboundRepo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(outbound(8L, "PROCESS_USE", "PENDING")));
        when(storeRepo.findById(1L)).thenReturn(java.util.Optional.empty());

        Model model = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService)
                .list("store", null, null, null, null, null, model);
        assertEquals("store", model.getAttribute("activeTab"));
        assertEquals(true, model.getAttribute("viewAllStores"));

        // 门店角色：只能看本店 OutboundOrder，绝不触碰 TransferService
        clearInvocations(transferService);
        bindSession("MANAGER", 2L);
        OutboundOrderRepository storeOutboundRepo = mock(OutboundOrderRepository.class);
        when(storeOutboundRepo.findByStoreIdOrderByCreatedAtDesc(2L))
                .thenReturn(List.of(outbound(9L, "SALE", "PENDING")));
        Model storeModel = new ExtendedModelMap();
        controller(storeOutboundRepo, storeRepo, transferService)
                .list("warehouse", null, null, null, null, null, storeModel);
        assertEquals("store", storeModel.getAttribute("activeTab"), "门店不能切到总仓出库视图");
        assertEquals(false, storeModel.getAttribute("factoryAdmin"));
        assertEquals(0, storeModel.getAttribute("warehouseCount"));
        verifyNoInteractions(transferService);
    }

    @Test
    void legacyRoutes_redirectToMergedPage() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        TransferService transferService = mock(TransferService.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        MerchantWarehouseController legacy = new MerchantWarehouseController(transferService, storeRepo);

        assertEquals("redirect:/merchant/inventory/outbounds?tab=warehouse", legacy.outboundList());
        // 2026-12-28（LC-OUT-CREATE-1228）：旧新建入口直接跳统一新增出库页，不再二次 302
        assertEquals("redirect:/merchant/inventory/outbounds/create?mode=TRANSFER_OUT", legacy.createForm());
        assertEquals("redirect:/merchant/inventory/transfers/7", legacy.detail(7L));
        assertEquals("redirect:/merchant/inventory/outbounds?tab=warehouse",
                legacy.cancel(7L, new RedirectAttributesModelMap()));
        verify(transferService).cancelTransfer(eq(7L), any());

        String wh = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantWarehouseController.java");
        assertTrue(wh.contains("MERGED_LIST"), "旧控制器未指向合并页");
        assertFalse(wh.contains("return \"warehouse-outbound\""), "旧总仓出库列表视图仍可渲染");

        String tr = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantTransferController.java");
        assertFalse(tr.contains("redirect:/merchant/inventory/transfers?direction=outbound"),
                "商家写操作仍二次重定向，会吞掉 flash 成功提示");
    }

    @Test
    void mergedPage_renderWithRealEngine() throws Exception {
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "出库管理");
        vars.put("factoryAdmin", true);
        vars.put("activeTab", "warehouse");
        vars.put("viewAllStores", true);
        vars.put("warehouseCount", 1);
        vars.put("storeCount", 1);
        vars.put("pendingSettlementTotal", "¥100.00");
        vars.put("settledTotal", "¥0.00");
        vars.put("whStatus", "");
        vars.put("whKeyword", "");
        vars.put("outboundType", "");
        vars.put("status", "");
        vars.put("keyword", "");
        vars.put("success", "配货单已取消，库存已回滚，单号: TR202612270001");
        vars.put("warehouseStats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("出库单总数", 1),
                com.lenscabin.common.util.ListStats.stat("待门店确认", 0, "warn"),
                com.lenscabin.common.util.ListStats.stat("已确认出库", 1, "ok"),
                com.lenscabin.common.util.ListStats.stat("已取消", 0),
                com.lenscabin.common.util.ListStats.stat("出库总数量", "10 件", "accent"),
                com.lenscabin.common.util.ListStats.stat("出库总金额", "¥100.00", "accent")));
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("出库单总数", 1)));
        Map<String, Object> settlement = new HashMap<>();
        settlement.put("storeName", "旗舰店");
        settlement.put("orderCount", 1);
        settlement.put("totalText", "¥100.00");
        settlement.put("settledText", "¥0.00");
        settlement.put("dueText", "¥100.00");
        vars.put("storeSettlements", List.of(settlement));
        Map<String, Object> wh = new HashMap<>();
        wh.put("id", 1L);
        wh.put("transferNo", "TR202612270001");
        wh.put("fromStoreName", "总仓");
        wh.put("toStoreName", "旗舰店");
        wh.put("qty", 10);
        wh.put("amount", "¥100.00");
        wh.put("statusLabel", "已确认");
        wh.put("statusTone", "ok");
        wh.put("settlementLabel", "待结算");
        wh.put("due", "100.00");
        wh.put("dueText", "¥100.00");
        wh.put("createdAt", "2026-12-27 10:00");
        vars.put("warehouseRows", List.of(wh));
        Map<String, Object> sr = new HashMap<>();
        sr.put("id", 8L);
        sr.put("orderNo", "CK202612270008");
        sr.put("storeName", "总仓");
        sr.put("typeLabel", "销售出库");
        sr.put("typeTone", "danger");
        sr.put("relatedOrderNo", "SO-1");
        sr.put("qty", 4);
        sr.put("amount", "¥48.00");
        sr.put("statusLabel", "已出库");
        sr.put("statusTone", "ok");
        sr.put("createdBy", "店员甲");
        sr.put("createdAt", "2026-12-27 11:00");
        vars.put("storeRows", List.of(sr));

        String html = render("outbounds", vars);
        assertTrue(html.contains("</html>"), "合并页渲染截断");
        assertTrue(html.contains("总仓出库") && html.contains("门店出库单"), "缺少双视图标签");
        assertTrue(html.contains("role=\"tablist\""), "缺少无障碍标签语义");
        assertTrue(html.contains("TR202612270001") && html.contains("¥100.00"), "未渲染总仓出库行");
        assertFalse(html.contains("CK202612270008"), "总仓视图不应混入门店出库单行");
        assertTrue(html.contains("完成结算"), "缺少结算入口");
        assertTrue(html.contains("库存已回滚"), "缺少操作成功 flash 提示条");
        String tpl = readRepo("mod-merchant/src/main/resources/templates/merchant/outbounds.html");
        assertFalse(tpl.contains("innerHTML"), "结算弹窗禁止 innerHTML");
        assertTrue(tpl.contains("textContent"), "结算弹窗应使用 textContent 安全渲染");
        assertFalse(html.contains(">CONFIRMED<") || html.contains(">APPROVED<"), "模板仍吐英文状态码");

        // 切换到门店出库单视图：渲染 OutboundOrder 行与中文标签
        vars.put("activeTab", "store");
        String storeHtml = render("outbounds", vars);
        assertTrue(storeHtml.contains("</html>"), "门店出库单视图渲染截断");
        assertTrue(storeHtml.contains("CK202612270008") && storeHtml.contains("销售出库"),
                "门店出库单视图未渲染行");
        assertTrue(storeHtml.contains("已出库"), "门店出库单未渲染中文状态");

        // 空态：门店角色单视图完整渲染
        vars.put("factoryAdmin", false);
        vars.put("activeTab", "store");
        vars.put("storeRows", List.of());
        vars.put("warehouseRows", List.of());
        vars.put("storeSettlements", List.of());
        String emptyHtml = render("outbounds", vars);
        assertTrue(emptyHtml.contains("</html>"), "空态页面渲染截断");
        assertTrue(emptyHtml.contains("暂无门店出库单"), "缺少真实空态引导");
        assertFalse(emptyHtml.contains("role=\"tablist\""), "门店不应显示双视图标签");
    }

    private static Path templatesDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c;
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
        r.setPrefix(templatesDir().resolve("merchant").toString() + java.io.File.separator);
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
        return e.process(template, new org.thymeleaf.context.WebContext(
                exchange, java.util.Locale.SIMPLIFIED_CHINESE, vars));
    }
}
