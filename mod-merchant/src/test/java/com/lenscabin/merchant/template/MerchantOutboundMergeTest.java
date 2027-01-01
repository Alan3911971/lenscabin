package com.lenscabin.merchant.template;

import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 出库入口合并回归测试（2026-12-27 LC-OUT-MERGE-1227 / 2026-12-28 LC-OUT-UNIFY-1228）。
 *
 * <p>合并前：侧栏「总仓出库」(/merchant/warehouse/outbound -> TransferOrder)、
 * 「配货出库与结算」(/merchant/inventory/transfers?direction=outbound -> 同一张 TransferOrder)
 * 与「出库管理」(/merchant/inventory/outbounds -> OutboundOrder) 三处入口并存，
 * 菜单重复、两套口径、两套视觉。合并后只保留「出库管理」一个入口。</p>
 *
 * <p>2026-12-28（LC-OUT-UNIFY-1228）：此前列表页仍是「总仓出库 / 门店出库单」两个 tab，
 * 用户仍需切换视图；本轮把两张事实表归一到统一行模型 rows，同一套指标卡、筛选、空态与
 * 操作列，按创建时间倒序。锁死菜单唯一性、单列表聚合、中文标签、角色边界与真实渲染。</p>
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
                new com.fasterxml.jackson.databind.ObjectMapper(),
                mock(com.lenscabin.merchant.service.ManualOutboundApprovalService.class));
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

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Model model) {
        return (List<Map<String, Object>>) model.getAttribute("rows");
    }

    private static Map<String, Object> findRow(List<Map<String, Object>> list, String orderNo) {
        return list.stream().filter(r -> orderNo.equals(r.get("orderNo")))
                .findFirst().orElseThrow(() -> new AssertionError("统一列表缺少单据 " + orderNo));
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
        assertTrue(dash.contains("@{/merchant/inventory/outbounds}"),
                "仪表盘快捷卡应指向统一出库管理列表");
        assertFalse(dash.contains("tab='warehouse'"), "仪表盘仍带旧视图 tab 参数");
        assertFalse(dash.contains("/merchant/warehouse/outbound"), "仪表盘仍含旧路由");
    }

    @Test
    void factoryAdmin_unifiedList_aggregatesBothTablesWithChineseLabels() throws Exception {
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
                .list(null, null, null, null, null, model);

        assertEquals("outbounds", view);
        assertNull(model.getAttribute("activeTab"), "统一列表不应再有视图切换状态");
        assertEquals(true, model.getAttribute("factoryAdmin"));
        assertEquals(3, model.getAttribute("totalOrders"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = rows(model);
        assertEquals(3, list.size(), "统一列表应同时展示两张事实表的单据");
        assertEquals("CK202612270008", list.get(0).get("orderNo"), "应按创建时间倒序");
        for (int i = 1; i < list.size(); i++) {
            assertTrue(((String) list.get(i - 1).get("sortKey"))
                            .compareTo((String) list.get(i).get("sortKey")) >= 0,
                    "统一列表未按创建时间倒序");
        }
        Map<String, Object> store = findRow(list, "CK202612270008");
        assertEquals("门店出库", store.get("sourceLabel"));
        assertEquals("销售出库", store.get("typeLabel"));
        assertEquals("已出库", store.get("statusLabel"));
        assertEquals("DONE", store.get("statusGroup"));
        assertEquals("¥48.00", store.get("amount"));
        Map<String, Object> whConfirmed = findRow(list, "TR202612270001");
        assertEquals("总仓出库", whConfirmed.get("sourceLabel"));
        assertEquals("配货到门店", whConfirmed.get("typeLabel"));
        assertEquals("已确认", whConfirmed.get("statusLabel"));
        assertEquals("待结算", whConfirmed.get("settlementLabel"));
        assertEquals("¥100.00", whConfirmed.get("dueText"));
        assertEquals("100.00", whConfirmed.get("due"));
        assertEquals(true, whConfirmed.get("canSettle"));
        assertEquals("/merchant/inventory/transfers/1", whConfirmed.get("detailUrl"));
        Map<String, Object> whPending = findRow(list, "TR202612270002");
        assertEquals("待门店确认", whPending.get("statusLabel"));
        assertEquals("—", whPending.get("settlementLabel"));
        assertEquals(true, whPending.get("canCancel"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> settlement = (List<Map<String, Object>>) model.getAttribute("storeSettlements");
        assertEquals(1, settlement.size(), "结算汇总只统计已确认单据");
        assertEquals("¥100.00", settlement.get(0).get("dueText"));
        assertEquals("¥100.00", model.getAttribute("pendingSettlementTotal"));
        @SuppressWarnings("unchecked")
        List<Object> stats = (List<Object>) model.getAttribute("stats");
        assertEquals(6, stats.size(), "统一指标卡应为 6 项");
    }

    @Test
    void unifiedList_filtersBySourceTypeStatusAndKeyword() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        OutboundOrderRepository outboundRepo = mock(OutboundOrderRepository.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        TransferService transferService = mock(TransferService.class);
        when(transferService.getAllTransfers()).thenReturn(List.of(transfer(1L, "CONFIRMED", "SETTLED")));
        when(outboundRepo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(outbound(8L, "SALE", "PENDING")));
        when(storeRepo.findById(1L)).thenReturn(java.util.Optional.empty());

        // 出库方式 = 门店出库
        Model m1 = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService).list(null, "STORE", null, null, null, m1);
        assertEquals(1, rows(m1).size());
        assertEquals("CK202612270008", rows(m1).get(0).get("orderNo"));

        // 出库类型 = 销售出库（只对门店出库单生效）
        Model m2 = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService).list(null, null, "SALE", null, null, m2);
        assertEquals(1, rows(m2).size());
        assertEquals("CK202612270008", rows(m2).get(0).get("orderNo"));

        // 归一化状态 = DONE，应命中 CONFIRMED / APPROVED 两种原始码
        Model m3 = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService).list(null, null, null, "DONE", null, m3);
        assertEquals(1, rows(m3).size());
        assertEquals("TR202612270001", rows(m3).get(0).get("orderNo"));

        // 关键词命中门店名
        Model m4 = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService).list(null, null, null, null, "旗舰店", m4);
        assertEquals(1, rows(m4).size());
        assertEquals("TR202612270001", rows(m4).get(0).get("orderNo"));

        // 旧 tab 参数被忽略，仍返回同一列表
        Model m5 = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService).list("warehouse", null, null, null, null, m5);
        assertEquals(2, rows(m5).size());
    }

    @Test
    void storeRole_keepScopeBoundary() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        OutboundOrderRepository outboundRepo = mock(OutboundOrderRepository.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        TransferService transferService = mock(TransferService.class);
        when(transferService.getAllTransfers()).thenReturn(List.of(transfer(1L, "CONFIRMED", "SETTLED")));
        when(outboundRepo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(outbound(8L, "PROCESS_USE", "PENDING")));
        when(storeRepo.findById(1L)).thenReturn(java.util.Optional.empty());

        Model model = new ExtendedModelMap();
        controller(outboundRepo, storeRepo, transferService).list("store", null, null, null, null, model);
        assertEquals(true, model.getAttribute("viewAllStores"));
        assertEquals(2, rows(model).size(), "tab 被忽略后仍展示两类单据");

        // 门店角色：只能看本店 OutboundOrder，绝不触碰 TransferService
        clearInvocations(transferService);
        bindSession("MANAGER", 2L);
        OutboundOrderRepository storeOutboundRepo = mock(OutboundOrderRepository.class);
        when(storeOutboundRepo.findByStoreIdOrderByCreatedAtDesc(2L))
                .thenReturn(List.of(outbound(9L, "SALE", "PENDING")));
        Model storeModel = new ExtendedModelMap();
        controller(storeOutboundRepo, storeRepo, transferService)
                .list("warehouse", null, null, null, null, storeModel);
        assertEquals(false, storeModel.getAttribute("factoryAdmin"));
        assertEquals(1, rows(storeModel).size(), "门店角色只看本店出库单");
        assertEquals("门店出库", rows(storeModel).get(0).get("sourceLabel"));
        assertEquals("¥0.00", storeModel.getAttribute("pendingSettlementTotal"));
        verifyNoInteractions(transferService);
    }

    @Test
    void legacyRoutes_redirectToMergedPage() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        TransferService transferService = mock(TransferService.class);
        StoreRepository storeRepo = mock(StoreRepository.class);
        MerchantWarehouseController legacy = new MerchantWarehouseController(transferService, storeRepo);

        assertEquals("redirect:/merchant/inventory/outbounds", legacy.outboundList());
        // 2026-12-28（LC-OUT-CREATE-1228）：旧新建入口直接跳统一新增出库页，不再二次 302
        assertEquals("redirect:/merchant/inventory/outbounds/create?mode=TRANSFER_OUT", legacy.createForm());
        assertEquals("redirect:/merchant/inventory/transfers/7", legacy.detail(7L));
        assertEquals("redirect:/merchant/inventory/outbounds",
                legacy.cancel(7L, new RedirectAttributesModelMap()));
        verify(transferService).cancelTransfer(eq(7L), any());

        String wh = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantWarehouseController.java");
        assertTrue(wh.contains("MERGED_LIST"), "旧控制器未指向合并页");
        assertFalse(wh.contains("return \"warehouse-outbound\""), "旧总仓出库列表视图仍可渲染");

        String tr = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantTransferController.java");
        assertFalse(tr.contains("redirect:/merchant/inventory/transfers?direction=outbound"),
                "商家写操作仍二次重定向，会吞掉 flash 成功提示");
        assertFalse(tr.contains("?tab="), "旧重定向仍带视图 tab 参数");

        String ctrl = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantOutboundController.java");
        assertFalse(ctrl.contains("?tab="), "新控制器不应再产出 tab 参数");
        assertFalse(ctrl.contains("activeTab"), "新控制器不应再有视图切换状态");
    }

    /** 按钮顺序规范 v1（LC-OUT-BTN-ORDER-1229）：正向主操作 → 中性/查看 → 破坏性 → 只读占位。 */
    @Test
    void buttonGroups_followUnifiedOrderContract() throws Exception {
        String tpl = readRepo("mod-merchant/src/main/resources/templates/merchant/outbounds.html");

        // 顺序由 DOM 固定，不得用 CSS order 翻转（否则视觉次序与 Tab 次序不一致）
        assertFalse(java.util.regex.Pattern.compile("(?m)^\\s*order\\s*:").matcher(tpl).find(),
                "按钮顺序不得靠 CSS order 翻转");
        assertFalse(tpl.contains("row-actions"), "行操作按钮必须并入统一 .om-actions 容器");
        assertTrue(tpl.contains("class=\"om-actions om-actions-end\"")
                        && tpl.contains("class=\"om-actions om-actions-row\""),
                "缺少筛选区 / 行操作列的统一按钮容器");

        // ① 引导卡：主操作「新增出库」在前，次要「新建总仓出库单」在后
        assertTrue(tpl.indexOf("<i class=\"fas fa-plus me-1\"></i>新增出库")
                        < tpl.indexOf("<i class=\"fas fa-warehouse me-1\"></i>新建总仓出库单"),
                "引导卡应主操作优先");

        // ② 筛选区：筛选 → 重置
        int filter = tpl.indexOf("class=\"om-actions om-actions-end\"");
        assertTrue(filter > 0);
        assertTrue(tpl.indexOf("<i class=\"fas fa-filter me-1\"></i>筛选", filter)
                        < tpl.indexOf(">重置</a>", filter),
                "筛选区应「筛选」在前、「重置」收尾");

        // ③ 行操作列：详情 → 完成结算 → 取消 → 只读占位
        int row = tpl.indexOf("class=\"om-actions om-actions-row\"");
        assertTrue(row > 0);
        assertTrue(tpl.indexOf("class=\"row-act is-primary\"", row) < tpl.indexOf("data-settle-btn", row),
                "行操作列应「详情」在「完成结算」之前");
        assertTrue(tpl.indexOf("data-settle-btn", row) < tpl.indexOf("fas fa-times me-1", row),
                "行操作列应正向主操作「完成结算」在破坏性「取消」之前");
        assertTrue(tpl.indexOf("fas fa-times me-1", row) < tpl.indexOf("class=\"row-readonly\"", row),
                "只读占位应排在所有操作按钮之后");

        // ④ 结算弹窗：主操作 → 取消收尾
        assertTrue(tpl.indexOf(">确认完成结算</button>") < tpl.indexOf("id=\"settleCancel\""),
                "结算弹窗应主操作优先、取消收尾");

        // 真实 Thymeleaf 渲染：让详情 / 完成结算 / 取消同时出现，验证条件渲染后顺序仍成立
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "出库管理");
        vars.put("factoryAdmin", true);
        vars.put("viewAllStores", true);
        vars.put("pendingSettlementTotal", "¥0.00");
        vars.put("settledTotal", "¥0.00");
        vars.put("source", "");
        vars.put("outboundType", "");
        vars.put("status", "");
        vars.put("keyword", "");
        vars.put("stats", List.of());
        vars.put("storeSettlements", List.of());
        vars.put("rows", List.of(unifiedRow("TRANSFER", "TR202612270001", "待门店确认", "—", true, true, true)));
        String html = render("outbounds", vars);
        assertTrue(html.contains("</html>"));
        int hr = html.indexOf("class=\"om-actions om-actions-row\"");
        assertTrue(hr > 0, "渲染结果缺少统一行操作容器");
        assertTrue(html.indexOf("class=\"row-act is-primary\"", hr) < html.indexOf("data-settle-btn", hr));
        assertTrue(html.indexOf("data-settle-btn", hr) < html.indexOf("fas fa-times me-1", hr));
        assertTrue(html.indexOf("<i class=\"fas fa-plus me-1\"></i>新增出库")
                        < html.indexOf("<i class=\"fas fa-warehouse me-1\"></i>新建总仓出库单"));
        assertTrue(html.indexOf(">确认完成结算</button>") < html.indexOf("id=\"settleCancel\""));
    }

    @Test
    void unifiedPage_renderWithRealEngine() throws Exception {
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "出库管理");
        vars.put("factoryAdmin", true);
        vars.put("viewAllStores", true);
        vars.put("pendingSettlementTotal", "¥100.00");
        vars.put("settledTotal", "¥0.00");
        vars.put("source", "");
        vars.put("outboundType", "");
        vars.put("status", "");
        vars.put("keyword", "");
        vars.put("success", "配货单已取消，库存已回滚，单号: TR202612270001");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("出库单总数", 2),
                com.lenscabin.common.util.ListStats.stat("待处理", 0, "warn"),
                com.lenscabin.common.util.ListStats.stat("已完成", 2, "ok"),
                com.lenscabin.common.util.ListStats.stat("已取消", 0),
                com.lenscabin.common.util.ListStats.stat("出库总数量", "14 件", "accent"),
                com.lenscabin.common.util.ListStats.stat("出库总金额", "¥148.00", "accent")));
        Map<String, Object> settlement = new HashMap<>();
        settlement.put("storeName", "旗舰店");
        settlement.put("orderCount", 1);
        settlement.put("totalText", "¥100.00");
        settlement.put("settledText", "¥0.00");
        settlement.put("dueText", "¥100.00");
        vars.put("storeSettlements", List.of(settlement));
        vars.put("rows", List.of(unifiedRow("TRANSFER", "TR202612270001", "已确认", "待结算", true, false, true),
                unifiedRow("STORE", "CK202612270008", "已出库", "—", false, false, false)));

        String html = render("outbounds", vars);
        assertTrue(html.contains("</html>"), "统一列表页渲染截断");
        assertFalse(html.contains("role=\"tablist\""), "不应再有双视图标签");
        assertTrue(html.contains("出库单列表"), "缺少统一列表标题");
        // 两类单据必须出现在同一张表里
        assertTrue(html.contains("TR202612270001") && html.contains("CK202612270008"),
                "统一列表未同时渲染总仓出库与门店出库单");
        assertTrue(html.contains("总仓出库") && html.contains("门店出库"), "缺少出库方式标识");
        assertTrue(html.contains("完成结算"), "缺少结算入口");
        assertTrue(html.contains("库存已回滚"), "缺少操作成功 flash 提示条");
        assertFalse(html.contains(">CONFIRMED<") || html.contains(">APPROVED<"), "模板仍吐英文状态码");
        assertTrue(html.contains("出库单号") && html.contains("接收方门店库"), "统一表头缺失");

        String tpl = readRepo("mod-merchant/src/main/resources/templates/merchant/outbounds.html");
        assertFalse(tpl.contains("innerHTML"), "结算弹窗禁止 innerHTML");
        assertTrue(tpl.contains("textContent"), "结算弹窗应使用 textContent 安全渲染");
        assertFalse(tpl.contains("om-tabs") || tpl.contains("activeTab")
                || tpl.contains("warehouseRows") || tpl.contains("storeRows"),
                "模板仍残留双视图结构");
        assertTrue(tpl.contains("th:if=\"${factoryAdmin}\" th:href=\"@{/merchant/inventory/outbounds/create(mode='TRANSFER_OUT')}\""),
                "商家级「新建总仓出库单」入口必须按角色隐藏");

        // 空态：无单据时完整渲染引导
        vars.put("rows", List.of());
        vars.put("storeSettlements", List.of());
        vars.put("factoryAdmin", false);
        String emptyHtml = render("outbounds", vars);
        assertTrue(emptyHtml.contains("</html>"), "空态页面渲染截断");
        assertTrue(emptyHtml.contains("暂无出库单"), "缺少真实空态引导");
        assertFalse(emptyHtml.contains("role=\"tablist\""), "空态不应出现双视图标签");
        assertFalse(emptyHtml.contains("新建总仓出库单"), "门店角色不应看到商家级总仓出库入口");
    }

    private static Map<String, Object> unifiedRow(String source, String orderNo, String statusLabel,
                                                   String settlementLabel, boolean detail, boolean canCancel,
                                                   boolean canSettle) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("source", source);
        r.put("sourceLabel", "TRANSFER".equals(source) ? "总仓出库" : "门店出库");
        r.put("id", 1L);
        r.put("orderNo", orderNo);
        r.put("typeCode", "TRANSFER".equals(source) ? "TRANSFER" : "SALE");
        r.put("typeLabel", "TRANSFER".equals(source) ? "配货到门店" : "销售出库");
        r.put("typeTone", "TRANSFER".equals(source) ? "accent" : "danger");
        r.put("fromStoreName", "总仓");
        r.put("toStoreName", "旗舰店");
        r.put("relatedOrderNo", "SO-1");
        r.put("qty", 10);
        r.put("amount", "¥100.00");
        r.put("statusGroup", "DONE");
        r.put("statusLabel", statusLabel);
        r.put("statusTone", "ok");
        r.put("settlementLabel", settlementLabel);
        r.put("due", "100.00");
        r.put("dueText", "¥100.00");
        r.put("createdBy", "店员甲");
        r.put("createdAt", "2026-12-27 10:00");
        r.put("sortKey", "202612271000000000000001");
        r.put("detailUrl", detail ? "/merchant/inventory/transfers/1" : "");
        r.put("canCancel", canCancel);
        r.put("canSettle", canSettle);
        return r;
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
