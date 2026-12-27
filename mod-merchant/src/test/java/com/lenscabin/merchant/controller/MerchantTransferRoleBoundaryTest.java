package com.lenscabin.merchant.controller;

import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.service.TransferService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 配货出库与结算（商家后台）/ 配货对账（门店后台）角色边界回归锁（2026-12-26）。
 *
 * <p>业务口径：商家后台负责配货出库、取消配货单与线下收款后完成结算；
 * 门店后台只能对本店配货单做对账，并在待确认收货时确认入库（自动入库）。
 * 门店不得新建/取消配货出库单，也不得完成结算；商家不得代门店确认收货。</p>
 *
 * <p>纯 Mockito 单测，不起 Spring 上下文、不连库。</p>
 */
class MerchantTransferRoleBoundaryTest {

    private TransferService transferService;
    private StoreRepository storeRepo;
    private MerchantTransferController controller;

    @BeforeEach
    void setUp() {
        transferService = mock(TransferService.class);
        storeRepo = mock(StoreRepository.class);
        controller = new MerchantTransferController(transferService, storeRepo);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void bindSession(String role, Long storeId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("merchantRole", role);
        session.setAttribute("storeId", storeId);
        session.setAttribute("merchantUser", role == null ? "admin" : "store-user");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    void storeRole_createSaveCancelSettle_areAllBlocked() throws Exception {
        bindSession("MANAGER", 2L);
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();

        assertEquals("redirect:/merchant/inventory/transfers?direction=inbound",
                controller.create(new ExtendedModelMap(), ra));
        assertEquals("redirect:/merchant/inventory/transfers?direction=inbound",
                controller.save(2L, 3L, "[]", "", ra));
        assertEquals("redirect:/merchant/inventory/transfers?direction=inbound",
                controller.cancel(1L, ra));
        assertEquals("redirect:/merchant/inventory/transfers?direction=inbound",
                controller.settle(1L, "100.00", "现金", "", ra));

        assertTrue(String.valueOf(ra.getFlashAttributes().get("error")).contains("商家后台"),
                "拒绝提示应说明写操作归商家后台");
        verifyNoInteractions(transferService);
        verifyNoInteractions(storeRepo);
    }

    @Test
    void storeRole_listIsReconciliationOnly() throws Exception {
        bindSession("MANAGER", 2L);
        when(transferService.getInboundTransfers(2L)).thenReturn(List.of());
        when(transferService.getPendingInbound(2L)).thenReturn(List.of());

        Model model = new ExtendedModelMap();
        String view = controller.list(null, "inbound", model);

        assertEquals("transfers", view);
        assertEquals("配货对账", model.getAttribute("pageTitle"));
        assertEquals(false, model.getAttribute("factoryAdmin"));
        assertNotNull(model.getAttribute("myReconciliation"), "门店应有本店对账汇总");
        verify(transferService, never()).getOutboundTransfers(anyLong());
        verify(transferService, never()).getAllTransfers();

        // 门店手改 direction=outbound 也不得跳到商家配货出库页
        assertEquals("redirect:/merchant/inventory/transfers?direction=inbound",
                controller.list(null, "outbound", new ExtendedModelMap()));
    }

    @Test
    void factoryAdmin_listAndConfirmBoundary() throws Exception {
        bindSession("FACTORY_ADMIN", 1L);
        when(transferService.getAllTransfers()).thenReturn(List.of());

        // 2026-12-27（LC-OUT-MERGE-1227）：商家配货出库视图已并入「出库管理」，旧路由一律 302
        assertEquals("redirect:/merchant/inventory/outbounds?tab=warehouse",
                controller.list(null, "outbound", new ExtendedModelMap()));
        assertEquals("redirect:/merchant/inventory/outbounds?tab=warehouse&whStatus=PENDING",
                controller.list("PENDING", "outbound", new ExtendedModelMap()));
        assertEquals("redirect:/merchant/inventory/outbounds?tab=warehouse",
                controller.list(null, "inbound", new ExtendedModelMap()));

        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        assertEquals("redirect:/merchant/inventory/outbounds?tab=warehouse",
                controller.confirm(1L, ra));
        assertTrue(String.valueOf(ra.getFlashAttributes().get("error")).contains("门店后台"));
        verify(transferService, never()).confirmTransfer(anyLong(), any());
    }

    @Test
    void storeRole_confirmInboundStillAllowed() throws Exception {
        bindSession("MANAGER", 2L);
        RedirectAttributesModelMap ra = new RedirectAttributesModelMap();
        when(transferService.confirmTransfer(eq(9L), any()))
                .thenReturn(new com.lenscabin.common.entity.TransferOrder());
        assertEquals("redirect:/merchant/inventory/transfers?direction=inbound",
                controller.confirm(9L, ra));
        verify(transferService).confirmTransfer(eq(9L), any());
    }
}
