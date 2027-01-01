package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.StoreInventoryLog;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreInventoryLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 订单自动出库契约锁（2027-01-01，LC-AUTO-OUTBOUND-0101，规矩 293）。
 *
 * <p>锁三触发口径的幂等性与明细边界：手动开单/发货成功/提货成功都走同一个服务，
 * 按订单号幂等只出一次；只扣订单明细里真实关联的商品 ID；纯文字单不臆造商品；
 * AI 自定义商品已先扣过的明细不重复扣；库存不足照扣为负并如实写流水。</p>
 */
class AutoOutboundServiceTest {

    private OrderItemRepository itemRepo;
    private OrderRepository siteOrderRepo;
    private OutboundOrderRepository outboundRepo;
    private StoreFrameInventoryRepository frameInvRepo;
    private StoreInventoryLogRepository invLogRepo;
    private MerchantProductRepository productRepo;
    private AutoOutboundService service;

    @BeforeEach
    void setUp() {
        itemRepo = mock(OrderItemRepository.class);
        siteOrderRepo = mock(OrderRepository.class);
        outboundRepo = mock(OutboundOrderRepository.class);
        frameInvRepo = mock(StoreFrameInventoryRepository.class);
        invLogRepo = mock(StoreInventoryLogRepository.class);
        productRepo = mock(MerchantProductRepository.class);
        service = new AutoOutboundService(itemRepo, siteOrderRepo, outboundRepo,
                frameInvRepo, invLogRepo, productRepo, new ObjectMapper());

        when(outboundRepo.findByRelatedOrderNo(anyString())).thenReturn(Collections.emptyList());
        when(invLogRepo.findOutboundProductIdsByStoreAndOrderNo(anyLong(), anyString()))
                .thenReturn(Collections.emptyList());
        when(productRepo.existsById(anyLong())).thenReturn(true);
        when(productRepo.findById(anyLong())).thenAnswer(inv -> {
            MerchantProduct p = new MerchantProduct();
            p.setId(inv.getArgument(0));
            p.setName("测试镜架" + inv.getArgument(0));
            p.setCostPrice(new BigDecimal("10.00"));
            return Optional.of(p);
        });
    }

    private SpectacleOrder order() {
        SpectacleOrder o = new SpectacleOrder();
        o.setId(9001L);
        o.setOrderNo("GO2027010120510001");
        o.setStoreId(1L);
        return o;
    }

    private OrderItem item(Long frameId, Long lensId, int qty) {
        OrderItem it = new OrderItem();
        it.setOrderId(9001L);
        it.setItemType(frameId != null ? "FRAME" : "LENS");
        it.setFrameId(frameId);
        it.setLensId(lensId);
        it.setQuantity(qty);
        return it;
    }

    @Test
    void manualOrderDeductsRealProductAndWritesApprovedOutbound() {
        SpectacleOrder o = order();
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(55L, null, 1), item(null, 56L, 2)));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 55L))
                .thenReturn(Optional.of(inv(1L, 55L, 5)));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 56L))
                .thenReturn(Optional.of(inv(1L, 56L, 3)));

        assertTrue(service.outbound(o, "手动开单", "店员甲"));

        ArgumentCaptor<StoreFrameInventory> invCap = ArgumentCaptor.forClass(StoreFrameInventory.class);
        verify(frameInvRepo, times(2)).save(invCap.capture());
        assertEquals(4, invCap.getAllValues().get(0).getQuantity());
        assertEquals(1, invCap.getAllValues().get(1).getQuantity());

        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo, times(2)).save(logCap.capture());
        assertEquals("OUTBOUND", logCap.getAllValues().get(0).getOperationType());
        assertEquals(-1, logCap.getAllValues().get(0).getQuantity());
        assertEquals(-2, logCap.getAllValues().get(1).getQuantity());
        assertTrue(logCap.getAllValues().get(0).getRemark().contains(o.getOrderNo()));
        assertTrue(logCap.getAllValues().get(0).getRemark().contains("手动开单"));

        ArgumentCaptor<OutboundOrder> ooCap = ArgumentCaptor.forClass(OutboundOrder.class);
        verify(outboundRepo).save(ooCap.capture());
        OutboundOrder oo = ooCap.getValue();
        assertEquals("APPROVED", oo.getStatus());
        assertEquals("SALE", oo.getOutboundType());
        assertEquals(o.getOrderNo(), oo.getRelatedOrderNo());
        assertEquals(o.getId(), oo.getOrderId());
        assertEquals(3, oo.getTotalQty());
        assertEquals(new BigDecimal("30.00"), oo.getTotalAmount());
        assertTrue(oo.getRemark().contains("手动开单"));
    }

    @Test
    void shipAndPickupAreIdempotentByOrderNo() {
        SpectacleOrder o = order();
        OutboundOrder existing = new OutboundOrder();
        existing.setStatus("APPROVED");
        existing.setRelatedOrderNo(o.getOrderNo());
        when(outboundRepo.findByRelatedOrderNo(o.getOrderNo())).thenReturn(List.of(existing));

        assertFalse(service.outbound(o, "发货成功", "店员乙"));
        assertFalse(service.outbound(o, "提货成功", "店员乙"));
        verify(outboundRepo, never()).save(any());
        verify(frameInvRepo, never()).save(any());
        verify(invLogRepo, never()).save(any());
    }

    @Test
    void textOnlyOrderWithoutRealProductIdDoesNotTouchStock() {
        SpectacleOrder o = order();
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(null, null, 1)));
        when(productRepo.existsById(anyLong())).thenReturn(false);

        assertFalse(service.outbound(o, "提货成功", "店员乙"));
        verify(outboundRepo, never()).save(any());
        verify(frameInvRepo, never()).save(any());
        verify(invLogRepo, never()).save(any());
    }

    @Test
    void alreadyOutboundCustomItemsAreExcludedByDetailIdempotency() {
        SpectacleOrder o = order();
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(55L, null, 1), item(null, 56L, 1)));
        when(invLogRepo.findOutboundProductIdsByStoreAndOrderNo(1L, o.getOrderNo()))
                .thenReturn(List.of(55L));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 56L))
                .thenReturn(Optional.of(inv(1L, 56L, 2)));

        assertTrue(service.outbound(o, "发货成功", "店员乙"));

        verify(frameInvRepo, never()).findByStoreIdAndFrameId(1L, 55L);
        ArgumentCaptor<OutboundOrder> ooCap = ArgumentCaptor.forClass(OutboundOrder.class);
        verify(outboundRepo).save(ooCap.capture());
        assertEquals(1, ooCap.getValue().getTotalQty());
        assertTrue(ooCap.getValue().getRemark().contains("发货成功"));
    }

    @Test
    void aiConfirmTriggerDeductsRegularGoodsAndSkipsAlreadyOutboundCustomGoods() {
        SpectacleOrder o = order();
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(55L, null, 1), item(null, 56L, 1)));
        // AI 开单 archived 自定义商品已先扣过 55，明细层去重须排除它
        when(invLogRepo.findOutboundProductIdsByStoreAndOrderNo(1L, o.getOrderNo()))
                .thenReturn(List.of(55L));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 56L))
                .thenReturn(Optional.of(inv(1L, 56L, 2)));

        assertTrue(service.outbound(o, "AI开单", "店员丙"));

        verify(frameInvRepo, never()).findByStoreIdAndFrameId(1L, 55L);
        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals(56L, logCap.getValue().getFrameId());
        assertTrue(logCap.getValue().getRemark().contains("AI开单"));
        ArgumentCaptor<OutboundOrder> ooCap = ArgumentCaptor.forClass(OutboundOrder.class);
        verify(outboundRepo).save(ooCap.capture());
        assertEquals(1, ooCap.getValue().getTotalQty());
        assertTrue(ooCap.getValue().getRemark().contains("AI开单"));
    }

    @Test
    void insufficientStockStillDeductsToNegativeAndLogsTruthfully() {
        SpectacleOrder o = order();
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(55L, null, 3)));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 55L))
                .thenReturn(Optional.of(inv(1L, 55L, 1)));

        assertTrue(service.outbound(o, "提货成功", "店员乙"));

        ArgumentCaptor<StoreFrameInventory> invCap = ArgumentCaptor.forClass(StoreFrameInventory.class);
        verify(frameInvRepo).save(invCap.capture());
        assertEquals(-2, invCap.getValue().getQuantity());

        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals(1, logCap.getValue().getBeforeQuantity());
        assertEquals(-2, logCap.getValue().getAfterQuantity());
        assertTrue(logCap.getValue().getRemark().contains("提货成功"));
    }

    @Test
    void fallsBackToSameNumberSiteOrderItems() {
        SpectacleOrder o = order();
        Order site = new Order();
        site.setId(7001L);
        site.setOrderNo(o.getOrderNo());
        when(siteOrderRepo.findByOrderNo(o.getOrderNo())).thenReturn(Optional.of(site));
        OrderItem it = item(55L, null, 1);
        it.setOrderId(7001L);
        when(itemRepo.findByOrderId(9001L)).thenReturn(Collections.emptyList());
        when(itemRepo.findByOrderId(7001L)).thenReturn(List.of(it));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 55L))
                .thenReturn(Optional.of(inv(1L, 55L, 4)));

        assertTrue(service.outbound(o, "发货成功", "店员乙"));
        verify(frameInvRepo).save(any());
        verify(outboundRepo).save(any());
    }

    @Test
    void sameNumericIdOccupiedByDifferentSiteOrderDoesNotDeductOtherOrderItems() {
        SpectacleOrder o = order(); // id=9001, orderNo=GO...0001
        Order occupied = new Order();
        occupied.setId(9001L);
        occupied.setOrderNo("GO2027010120519999"); // 同数字ID、不同单号
        when(siteOrderRepo.findById(9001L)).thenReturn(Optional.of(occupied));
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(55L, null, 1)));

        assertFalse(service.outbound(o, "发货成功", "店员乙"));
        verify(frameInvRepo, never()).save(any());
        verify(invLogRepo, never()).save(any());
        verify(outboundRepo, never()).save(any());
    }

    @Test
    void sameNumberSiteOrderItemsWinOverCollidingSpectacleId() {
        SpectacleOrder o = order(); // id=9001, orderNo=GO...0001
        Order site = new Order();
        site.setId(7001L);
        site.setOrderNo(o.getOrderNo());
        when(siteOrderRepo.findByOrderNo(o.getOrderNo())).thenReturn(Optional.of(site));
        OrderItem real = item(56L, null, 1);
        real.setOrderId(7001L);
        when(itemRepo.findByOrderId(7001L)).thenReturn(List.of(real));
        when(itemRepo.findByOrderId(9001L)).thenReturn(List.of(item(55L, null, 1)));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 56L))
                .thenReturn(Optional.of(inv(1L, 56L, 4)));

        assertTrue(service.outbound(o, "发货成功", "店员乙"));
        verify(frameInvRepo, never()).findByStoreIdAndFrameId(1L, 55L);
        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals(56L, logCap.getValue().getFrameId());
    }

    private StoreFrameInventory inv(Long storeId, Long frameId, int qty) {
        StoreFrameInventory inv = new StoreFrameInventory();
        inv.setStoreId(storeId);
        inv.setFrameId(frameId);
        inv.setFrameName("测试镜架" + frameId);
        inv.setQuantity(qty);
        return inv;
    }
}
