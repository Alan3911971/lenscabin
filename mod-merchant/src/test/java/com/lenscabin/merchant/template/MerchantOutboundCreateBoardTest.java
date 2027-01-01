package com.lenscabin.merchant.template;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.FactoryWarehouse;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.FactoryWarehouseRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantStoreScope;
import com.lenscabin.merchant.controller.MerchantOutboundController;
import com.lenscabin.merchant.controller.MerchantTransferController;
import com.lenscabin.merchant.controller.MerchantWarehouseController;
import com.lenscabin.merchant.service.TransferService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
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
 * 统一新增出库页 + 商家总仓 + 出库门店→接收方门店库级联回归（2026-12-28，LC-OUT-CREATE-1228）。
 *
 * 线上实测：lc_outbound_order 0 条、lc_transfer_order 1 条（from=1→to=2）、
 * lc_store_frame_inventory 10 条 / 2 门店、lc_factory_warehouse 1 条（WH-F1）。
 * 旧新增页缺陷：两个创建页并存、商品全靠手打或零售价当成本价、出库门店与目标门店可同选、
 * 无商家总仓、outboundDate 死字段、recipient 写 createdBy、空单可提交、innerHTML 拼服务端文本。
 *
 * 纯静态 + Mockito 真实调用 + 真实 Thymeleaf 渲染：不起 Spring、不连库。
 */
class MerchantOutboundCreateBoardTest {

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

    /** 门店角色会话：LC-OUT-UNIFY-1228 角色边界用，viewAllStores()=false、scopeStoreId()=1。 */
    private void bindStoreSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("merchantRole", "MANAGER");
        session.setAttribute("storeId", 1L);
        session.setAttribute("factoryId", 1L);
        session.setAttribute("merchantUser", "store-user");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static Store store(long id, String name, long factoryId) {
        Store s = new Store();
        s.setId(id);
        s.setFactoryId(factoryId);
        s.setStoreName(name);
        s.setStoreCode("ST" + id);
        s.setStatus("ACTIVE");
        return s;
    }

    private static MerchantProduct product(long id, String name, String cost, String retail) {
        MerchantProduct p = new MerchantProduct();
        p.setId(id);
        p.setName(name);
        p.setProductCode("LC-" + id);
        p.setCostPrice(cost == null ? null : new BigDecimal(cost));
        p.setRetailPrice(new BigDecimal(retail));
        p.setStock(300);
        p.setStatus("ACTIVE");
        p.setGoodsScope("both");
        p.setMainImage("/uploads/p" + id + ".jpg");
        return p;
    }

    private static StoreFrameInventory inv(long storeId, long frameId, String name, int qty) {
        StoreFrameInventory i = new StoreFrameInventory();
        i.setStoreId(storeId);
        i.setFrameId(frameId);
        i.setFrameName(name);
        i.setQuantity(qty);
        i.setStatus("ACTIVE");
        return i;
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

    private static class Rig {
        OutboundOrderRepository outbound = mock(OutboundOrderRepository.class);
        TransferService transfers = mock(TransferService.class);
        StoreRepository stores = mock(StoreRepository.class);
        FactoryWarehouseRepository warehouses = mock(FactoryWarehouseRepository.class);
        FactoryRepository factories = mock(FactoryRepository.class);
        MerchantProductRepository products = mock(MerchantProductRepository.class);
        StoreFrameInventoryRepository frameInv = mock(StoreFrameInventoryRepository.class);
        MerchantOutboundController controller;

        Rig() {
            controller = new MerchantOutboundController(outbound, transfers,
                    new MerchantStoreScope(stores), stores, warehouses, factories,
                    products, frameInv, new ObjectMapper(),
                    mock(com.lenscabin.merchant.service.ManualOutboundApprovalService.class));
        }

        void base() {
            List<Store> storeList = List.of(store(1L, "旗舰店", 1L), store(2L, "河西店", 1L),
                    store(3L, "新街口店", 1L));
            when(stores.findByFactoryId(1L)).thenReturn(storeList);
            when(stores.findById(1L)).thenReturn(Optional.of(store(1L, "旗舰店", 1L)));
            when(stores.findById(2L)).thenReturn(Optional.of(store(2L, "河西店", 1L)));
            when(stores.findById(3L)).thenReturn(Optional.of(store(3L, "新街口店", 1L)));
            when(stores.findById(9L)).thenReturn(Optional.of(store(9L, "别家门店", 2L)));
            when(warehouses.findByFactoryId(1L)).thenReturn(Optional.of(warehouse(11L)));
            List<StoreFrameInventory> invs = List.of(
                    inv(1L, 2L, "商务钛金方形眼镜", 86),
                    inv(1L, 6L, "1.74超薄近视镜片", 10),
                    inv(2L, 2L, "商务钛金方形眼镜", 5));
            when(frameInv.findByStoreIdIn(anyList())).thenReturn(invs);
            when(frameInv.findByStoreId(1L)).thenReturn(List.of(invs.get(0), invs.get(1)));
            when(frameInv.findByStoreId(2L)).thenReturn(List.of(invs.get(2)));
            when(products.findByFactoryId(1L)).thenReturn(List.of(
                    product(2L, "商务钛金方形眼镜", "180.00", "458.00"),
                    product(6L, "1.74超薄近视镜片", "120.00", "398.00"),
                    product(9L, "无成本价商品", null, "288.00")));
            when(outbound.findAllByOrderByCreatedAtDesc()).thenReturn(new ArrayList<>());
            when(transfers.getAllTransfers()).thenReturn(new ArrayList<>());
        }
    }

    // ==================== 静态口径 ====================

    @Test
    void controller_hasUnifiedCreateModeAndCascadeGate() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantOutboundController.java");
        assertTrue(src.contains("MODE_TRANSFER = \"TRANSFER_OUT\""), "缺少总仓出库方式");
        assertTrue(src.contains("MODE_STORE = \"STORE_OUT\""), "缺少门店出库方式");
        assertTrue(src.contains("@PostMapping(\"/warehouse/create\")"), "缺少新建总仓库入口");
        assertTrue(src.contains("请先选择出库门店，再选择接收方门店库"), "缺少级联硬闸门");
        assertTrue(src.contains("请先选择接收方门店库"), "缺少接收方必填校验");
        assertTrue(src.contains("接收方门店库不能与出库门店相同"), "缺少同门店排除");
        assertTrue(src.contains("ensureTotalWarehouse()"), "未复用商家级总仓幂等建档");
        assertTrue(src.contains("frameInvRepo.findByStoreId"), "商品池未取门店真实库存");
        assertTrue(src.contains("p.getCostPrice()"), "单价未取成本价");
        // 剥掉 Javadoc / 行注释再判「不得出现」，否则会命中描述旧缺陷的注释造成假阳性
        String code = src.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
        assertFalse(code.contains("search-json"), "仍依赖商品搜索接口的零售价");
        assertFalse(code.contains("outboundDate"), "仍保留死字段出库日期");
    }

    @Test
    void template_hasModeCascadeWarehouseFormAndSafeDom() throws Exception {
        String tpl = readRepo("mod-merchant/src/main/resources/templates/merchant/outbound-create.html");
        assertTrue(tpl.contains("name=\"outboundMode\""), "缺少出库方式");
        assertTrue(tpl.contains("name=\"fromStoreId\""), "缺少出库门店");
        assertTrue(tpl.contains("name=\"toStoreId\""), "缺少接收方门店库");
        assertTrue(tpl.contains("id=\"obToStore\""), "接收方控件缺失");
        assertTrue(tpl.contains("disabled"), "接收方未默认禁用");
        assertTrue(tpl.contains("function syncReceiver()"), "缺少级联函数");
        assertTrue(tpl.contains("opt.disabled = same"), "未排除同门店");
        assertTrue(tpl.contains("form=\"obWarehouseForm\""), "新建总仓库按钮未用 HTML5 form 属性");
        assertTrue(tpl.contains("obWarehouseForm"), "缺少独立总仓表单（避免嵌套 form）");
        assertTrue(tpl.contains("新建总仓库"), "缺少新建总仓库按钮");
        assertTrue(tpl.contains("textContent"), "服务端文本未走安全的 DOM 文本接口");
        // 脚本区注释里写了「禁止 innerHTML」，先剥注释再判，避免断言命中说明文字
        String js = tpl.replaceAll("(?s)<!--.*?-->", "").replaceAll("(?m)//.*$", "");
        assertFalse(js.contains("innerHTML"), "仍在用 innerHTML 拼接内容");
        assertFalse(js.contains("insertAdjacentHTML"), "仍在用 insertAdjacentHTML 拼商品行");
        assertFalse(js.contains("[["), "普通 script 内出现内联表达式标记");
    }

    @Test
    void template_mergesStoreFlowAndProtectsButtonsFromClipping() throws Exception {
        String tpl = readRepo("mod-merchant/src/main/resources/templates/merchant/outbound-create.html");
        // 合并组件：两个 select 同属 ob-flow，且按 ① → ② 顺序，接收方默认锁定
        assertTrue(tpl.contains("id=\"obFlow\""), "缺少合并后的出库流向组件");
        assertTrue(tpl.contains("class=\"ob-flow-body\""), "缺少流向链布局");
        assertTrue(tpl.contains("id=\"obFlowStatus\""), "缺少流向状态提示");
        assertTrue(tpl.contains("function syncFlowStatus()"), "缺少流向状态联动");
        assertTrue(tpl.contains("syncFlowStatus();"), "syncReceiver 未联动流向状态");
        int flow = tpl.indexOf("id=\"obFlow\"");
        int flowEnd = tpl.indexOf("<!-- 商家级总仓信息卡", flow);
        assertTrue(flowEnd > flow, "流向组件未闭合在总仓卡之前");
        String flowBlock = tpl.substring(flow, flowEnd);
        assertTrue(flowBlock.contains("name=\"fromStoreId\""), "出库门店未并入流向组件");
        assertTrue(flowBlock.contains("name=\"toStoreId\""), "接收方门店库未并入流向组件");
        assertTrue(flowBlock.indexOf("name=\"fromStoreId\"") < flowBlock.indexOf("name=\"toStoreId\""),
                "流向顺序应为出库门店 → 接收方门店库");
        assertTrue(flowBlock.contains("id=\"obToStep\""), "接收方步骤缺少锁定态容器");
        assertTrue(flowBlock.contains("disabled"), "接收方未默认禁用");
        // 显示不全修复：不再用 col-md-1 密排、动作按钮防挤压、窄屏箭头转向、吸底条直属 form
        assertFalse(tpl.contains("col-md-1"), "仍存在会把只读值截断的 col-md-1");
        assertTrue(tpl.contains("ob-meta-row"), "缺少等宽元数据行");
        assertTrue(tpl.contains("flex: 0 0 auto; white-space: nowrap"), "动作按钮缺少防挤压/防折行保护");
        assertTrue(tpl.contains("min-width: 36px"), "添加按钮触控目标不足");
        assertTrue(tpl.contains("transform: rotate(90deg)"), "窄屏流向箭头未转向");
        assertFalse(tpl.contains("class=\"col-12\""), "吸底条仍被 col-12 包裹，留白规则不生效");
        assertTrue(tpl.contains("吸底操作条必须是 form 直接子元素"), "吸底条层级契约未标注");
        String js = tpl.replaceAll("(?s)<!--.*?-->", "").replaceAll("(?m)//.*$", "");
        assertFalse(js.contains("innerHTML"), "仍在用 innerHTML 拼接内容");
    }

    @Test
    void listPage_andLegacyRoutes_pointToUnifiedCreate() throws Exception {
        String list = readRepo("mod-merchant/src/main/resources/templates/merchant/outbounds.html");
        assertTrue(list.contains("/merchant/inventory/outbounds/create(mode='TRANSFER_OUT')"),
                "总仓出库新增按钮未指向统一新增页");
        assertFalse(list.contains("@{/merchant/inventory/transfers/create}"), "列表仍指向旧创建页");

        String wh = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantWarehouseController.java");
        assertTrue(wh.contains("redirect:/merchant/inventory/outbounds/create?mode=TRANSFER_OUT"),
                "旧总仓出库创建路由未直达统一页");
        String tr = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantTransferController.java");
        assertTrue(tr.contains("redirect:/merchant/inventory/outbounds/create?mode=TRANSFER_OUT"),
                "旧配货创建路由未直达统一页");
        assertFalse(tr.contains("return \"transfer-create\""), "旧创建页仍可渲染");
    }

    @Test
    void layout_keepsSingleOutboundEntry() throws Exception {
        String layout = readRepo("mod-merchant/src/main/resources/templates/merchant/layout.html");
        layout = layout.replaceAll("(?s)/\\*[-!]?\\s*.*?\\*/", "");
        assertEquals(1, layout.split("/merchant/inventory/outbounds", -1).length - 1,
                "侧栏出现重复出库入口");
        assertFalse(layout.contains(">总仓出库<"), "侧栏仍残留旧入口");
    }

    // ==================== create() 服务端聚合 ====================

    @Test
    @SuppressWarnings("unchecked")
    void create_aggregatesRealStoresPoolTotalAndRecent() {
        bindSession();
        Rig r = new Rig(); r.base();
        Model m = new ExtendedModelMap();
        assertEquals("outbound-create", r.controller.create(null, m));

        List<Map<String, Object>> storeOpts = (List<Map<String, Object>>) m.asMap().get("obStores");
        assertEquals(3, storeOpts.size(), "应只列本商家 3 家 ACTIVE 门店");
        List<Map<String, Object>> pool = (List<Map<String, Object>>) m.asMap().get("obPool");
        assertEquals(3, pool.size(), "商品池应来自 3 条真实门店库存记录");
        boolean hasCostText = false, hasRetailText = false;
        for (Map<String, Object> p : pool) {
            if ("¥180.00".equals(p.get("costText"))) hasCostText = true;
            if ("¥458.00".equals(p.get("retailText"))) hasRetailText = true;
            assertEquals(Boolean.FALSE, p.get("costMissing"), "成本价不应缺失");
        }
        assertTrue(hasCostText, "未用 costPrice 作为出库单价");
        assertTrue(hasRetailText, "零售价应只作参考展示");
        Map<String, Object> total = (Map<String, Object>) m.asMap().get("obTotal");
        assertEquals(Boolean.TRUE, total.get("exists"));
        assertEquals("Demo眼镜工厂总仓", total.get("name"));
        assertEquals("WH-F1", total.get("code"));
        assertEquals("STORE_OUT", m.asMap().get("obMode"));

        Model m2 = new ExtendedModelMap();
        r.controller.create("TRANSFER_OUT", m2);
        assertEquals("TRANSFER_OUT", m2.asMap().get("obMode"), "总仓出库直达未预选方式");
        verify(r.warehouses, never()).save(any());   // 已存在总仓，不重复建档
    }

    @Test
    void createWarehouse_isIdempotent() {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        assertEquals("redirect:/merchant/inventory/outbounds/create", r.controller.createWarehouse(ra));
        verify(r.warehouses, never()).save(any());
        assertTrue(String.valueOf(ra.getFlashAttributes().get("success")).contains("已存在"));
    }

    // ==================== save() 级联与写路径 ====================

    private static String err(RedirectAttributesModelMap ra) {
        return String.valueOf(ra.getFlashAttributes().get("error"));
    }

    @Test
    void save_rejectsWhenFromStoreMissing() throws Exception {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        String view = r.controller.save("TRANSFER_OUT", null, 2L, null,
                "[{\"productId\":2,\"qty\":1}]", "", ra);
        assertTrue(view.contains("/outbounds/create"), "应回到统一新增页");
        assertTrue(err(ra).contains("请先选择出库门店"), "缺少出库门店闸门");
        verify(r.outbound, never()).save(any());
        verify(r.transfers, never()).createTransfer(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void save_rejectsTransferWithoutReceiver() {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        r.controller.save("TRANSFER_OUT", 1L, null, null, "[{\"productId\":2,\"qty\":1}]", "", ra);
        assertTrue(err(ra).contains("请先选择接收方门店库"));
    }

    @Test
    void save_rejectsSameReceiver() {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        r.controller.save("TRANSFER_OUT", 1L, 1L, null, "[{\"productId\":2,\"qty\":1}]", "", ra);
        assertTrue(err(ra).contains("接收方门店库不能与出库门店相同"));
    }

    @Test
    void save_rejectsCrossFactoryReceiver() {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        r.controller.save("TRANSFER_OUT", 1L, 9L, null, "[{\"productId\":2,\"qty\":1}]", "", ra);
        assertTrue(err(ra).contains("接收方门店库无效"));
    }

    @Test
    void save_rejectsEmptyItemsAndOverStock() {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        r.controller.save("STORE_OUT", 1L, null, "SALE", "[]", "", ra);
        assertTrue(err(ra).contains("请先选择至少一个出库商品"));

        RedirectAttributesModelMap ra2 = new RedirectAttributesModelMap();
        r.controller.save("STORE_OUT", 1L, null, "SALE",
                "[{\"productId\":2,\"qty\":999}]", "", ra2);
        assertTrue(err(ra2).contains("库存不足"), "服务端未校验门店可出库库存");
    }

    @Test
    void save_storeOut_writesRealTotalsUsingCostPriceNotRetail() throws Exception {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        String view = r.controller.save("STORE_OUT", 1L, null, "SALE",
                "[{\"productId\":2,\"qty\":2},{\"productId\":6,\"unitPrice\":120.00,\"qty\":3}]", "备注", ra);
        assertEquals("redirect:/merchant/inventory/outbounds", view);

        ArgumentCaptor<OutboundOrder> cap = ArgumentCaptor.forClass(OutboundOrder.class);
        verify(r.outbound).save(cap.capture());
        OutboundOrder o = cap.getValue();
        assertEquals(1L, o.getStoreId());
        assertNull(o.getToStoreId(), "非调拨类不应写接收方");
        assertEquals("SALE", o.getOutboundType());
        assertEquals("PENDING", o.getStatus());
        assertEquals("admin", o.getCreatedBy());
        assertEquals(5, o.getTotalQty());
        // 180*2 + 120*3 = 720；若误用零售价会得到 458*2 + 398*3 = 2110
        assertEquals(0, new BigDecimal("720.00").compareTo(o.getTotalAmount()),
                "出库成本未按 costPrice 重算，仍可能用零售价");
        assertNotNull(o.getItemsJson());
        assertTrue(o.getItemsJson().contains("costPrice"), "明细未落成本价");
        assertTrue(String.valueOf(ra.getFlashAttributes().get("success")).contains("¥720.00"));
        verify(r.transfers, never()).createTransfer(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void save_storeTransfer_writesToStoreId() {
        bindSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        r.controller.save("STORE_OUT", 1L, 2L, "TRANSFER",
                "[{\"productId\":2,\"qty\":2}]", "", ra);
        ArgumentCaptor<OutboundOrder> cap = ArgumentCaptor.forClass(OutboundOrder.class);
        verify(r.outbound).save(cap.capture());
        assertEquals(2L, cap.getValue().getToStoreId(), "调拨出库未写接收方门店库");
        assertEquals("TRANSFER", cap.getValue().getOutboundType());
    }

    @Test
    void save_transferOut_rejectsStoreRoleEvenWhenBypassingPage() throws Exception {
        // 统一列表把「新建总仓出库单」入口暴露到了唯一页，服务端必须独立拦截，不能只靠隐藏按钮
        bindStoreSession();
        Rig r = new Rig(); r.base();
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        String view = r.controller.save("TRANSFER_OUT", 1L, 2L, null,
                "[{\"productId\":2,\"qty\":1}]", "", ra);
        assertEquals("redirect:/merchant/inventory/outbounds/create", view);
        assertTrue(String.valueOf(ra.getFlashAttributes().get("error")).contains("商家后台"),
                "门店角色伪造 TRANSFER_OUT 应给出角色错误提示");
        verify(r.transfers, never()).createTransfer(anyLong(), anyLong(), anyString(), anyString(), anyString());
        verify(r.outbound, never()).save(any());
    }

    @Test
    void save_transferOut_callsTransferServiceAndRedirectsToWarehouseTab() throws Exception {
        bindSession();
        Rig r = new Rig(); r.base();
        TransferOrder fake = new TransferOrder();
        fake.setTransferNo("DB202612280001");
        when(r.transfers.createTransfer(eq(1L), eq(2L), anyString(), eq(""), eq("admin")))
                .thenReturn(fake);
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        String view = r.controller.save("TRANSFER_OUT", 1L, 2L, null,
                "[{\"productId\":2,\"qty\":2}]", "", ra);
        assertEquals("redirect:/merchant/inventory/outbounds", view);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(r.transfers).createTransfer(eq(1L), eq(2L), json.capture(), eq(""), eq("admin"));
        assertTrue(json.getValue().contains("\"quantity\":2"), "明细未按 TransferService 口径输出 quantity");
        assertTrue(json.getValue().contains("\"costPrice\":180.00"), "明细未按成本价输出 costPrice");
        verify(r.outbound, never()).save(any());
    }

    @Test
    void save_isIdempotentWithinTenSeconds() {
        bindSession();
        Rig r = new Rig(); r.base();
        String payload = "[{\"productId\":2,\"qty\":2}]";
        RedirectAttributesModelMap ra1 = new RedirectAttributesModelMap();
        r.controller.save("STORE_OUT", 1L, null, "SALE", payload, "", ra1);
        ArgumentCaptor<OutboundOrder> cap = ArgumentCaptor.forClass(OutboundOrder.class);
        verify(r.outbound).save(cap.capture());
        OutboundOrder first = cap.getValue();
        first.setCreatedAt(LocalDateTime.now());
        when(r.outbound.findAllByOrderByCreatedAtDesc()).thenReturn(new ArrayList<>(List.of(first)));

        RedirectAttributesModelMap ra2 = new RedirectAttributesModelMap();
        String view = r.controller.save("STORE_OUT", 1L, null, "SALE", payload, "", ra2);
        assertEquals("redirect:/merchant/inventory/outbounds", view);
        assertTrue(String.valueOf(ra2.getFlashAttributes().get("success")).contains("未重复创建"));
        verify(r.outbound, times(1)).save(any());   // 10 秒窗口内只有第一次真正建单
    }

    // ==================== 真实 Thymeleaf 渲染 ====================

    @Test
    void createPage_rendersFullyWithRealData() {
        bindSession();
        Rig r = new Rig(); r.base();
        Model m = new ExtendedModelMap();
        r.controller.create("TRANSFER_OUT", m);
        String html = render("outbound-create", m.asMap());
        assertTrue(html.contains("</html>"), "统一新增出库页渲染截断");
        assertTrue(html.contains("Demo眼镜工厂总仓") && html.contains("WH-F1"), "未渲染商家总仓卡");
        assertTrue(html.contains("总仓出库（配货到门店）"), "未渲染出库方式");
        assertTrue(html.contains("请先选择出库门店"), "接收方未默认提示先选出库门店");
        assertTrue(html.contains("商务钛金方形眼镜") && html.contains("¥180.00"), "未渲染真实门店库存池");
        assertTrue(html.contains("出库口径说明"), "缺少口径说明");
        assertTrue(html.contains("出库流向") && html.contains("① 请先选择出库门店"), "未渲染合并后的出库流向组件");
        assertTrue(html.contains("id=\"obToStore\"") && html.contains("disabled"), "接收方门店库未默认锁定");
        assertFalse(html.contains("col-md-1"), "仍存在会截断只读值的窄栅格");
        assertFalse(html.contains(">PENDING<") || html.contains(">STORE_OUT<"), "模板仍吐英文状态码");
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
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setContextPath("");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        org.thymeleaf.web.IWebExchange exchange = org.thymeleaf.web.servlet.JakartaServletWebApplication
                .buildApplication(new org.springframework.mock.web.MockServletContext()).buildExchange(req, resp);
        Map<String, Object> all = new HashMap<>(vars);
        return e.process(template, new org.thymeleaf.context.WebContext(
                exchange, java.util.Locale.SIMPLIFIED_CHINESE, all));
    }
}
