package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.StoreInventoryLog;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreInventoryLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 手动出库单审批契约锁（2027-01-01，LC-MANUAL-OUTBOUND-APPROVAL-0101，规矩 294）。
 *
 * <p>锁住 PENDING→APPROVED 原子闸门、按 itemsJson 扣减门店库存与写 OUTBOUND 流水、
 * 与订单自动出库按关联单号互斥、明细层去重、驳回只改状态不碰库存。</p>
 */
class ManualOutboundApprovalServiceTest {

    private OutboundOrderRepository outboundRepo;
    private StoreFrameInventoryRepository frameInvRepo;
    private StoreInventoryLogRepository invLogRepo;
    private MerchantProductRepository productRepo;
    private JdbcTemplate jdbc;
    private ManualOutboundApprovalService service;

    @BeforeEach
    void setUp() {
        outboundRepo = mock(OutboundOrderRepository.class);
        frameInvRepo = mock(StoreFrameInventoryRepository.class);
        invLogRepo = mock(StoreInventoryLogRepository.class);
        productRepo = mock(MerchantProductRepository.class);
        jdbc = mock(JdbcTemplate.class);
        service = new ManualOutboundApprovalService(outboundRepo, frameInvRepo, invLogRepo,
                productRepo, jdbc, new ObjectMapper());

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(outboundRepo.findByRelatedOrderNo(anyString())).thenReturn(Collections.emptyList());
        when(invLogRepo.findOutboundProductIdsByStoreAndOrderNo(anyLong(), anyString()))
                .thenReturn(Collections.emptyList());
        when(productRepo.findById(anyLong())).thenAnswer(inv -> {
            MerchantProduct p = new MerchantProduct();
            p.setId(inv.getArgument(0));
            p.setName("测试商品" + inv.getArgument(0));
            return Optional.of(p);
        });
    }

    private OutboundOrder pending(String itemsJson, String related) {
        OutboundOrder o = new OutboundOrder();
        o.setId(88L);
        o.setOrderNo("CK202701012300001");
        o.setStoreId(1L);
        o.setStatus("PENDING");
        o.setOutboundType("PROCESS_USE");
        o.setItemsJson(itemsJson);
        o.setRelatedOrderNo(related);
        o.setTotalQty(3);
        o.setTotalAmount(new BigDecimal("30.00"));
        return o;
    }

    private StoreFrameInventory inv(Long storeId, Long frameId, int qty) {
        StoreFrameInventory inv = new StoreFrameInventory();
        inv.setStoreId(storeId);
        inv.setFrameId(frameId);
        inv.setFrameName("测试商品" + frameId);
        inv.setQuantity(qty);
        return inv;
    }

    @Test
    void approveDeductsStockAndWritesOutboundLogForPcItems() {
        OutboundOrder o = pending("[{\"productId\":55,\"qty\":2,\"name\":\"镜架A\"},"
                + "{\"productId\":56,\"qty\":1,\"name\":\"镜片B\"}]", null);
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(o));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 55L)).thenReturn(Optional.of(inv(1L, 55L, 5)));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 56L)).thenReturn(Optional.of(inv(1L, 56L, 1)));

        ManualOutboundApprovalService.Result r = service.approve(88L, "店员甲");
        assertTrue(r.isOk());
        assertEquals(3, r.getQty());

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("status='APPROVED'"));
        assertTrue(sql.getValue().contains("status='PENDING'"));

        ArgumentCaptor<StoreFrameInventory> invCap = ArgumentCaptor.forClass(StoreFrameInventory.class);
        verify(frameInvRepo, times(2)).save(invCap.capture());
        assertEquals(3, invCap.getAllValues().get(0).getQuantity());
        assertEquals(0, invCap.getAllValues().get(1).getQuantity());

        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo, times(2)).save(logCap.capture());
        assertEquals("OUTBOUND", logCap.getAllValues().get(0).getOperationType());
        assertEquals(-2, logCap.getAllValues().get(0).getQuantity());
        assertEquals(5, logCap.getAllValues().get(0).getBeforeQuantity());
        assertEquals(3, logCap.getAllValues().get(0).getAfterQuantity());
        assertTrue(logCap.getAllValues().get(0).getRemark().contains(o.getOrderNo()));
        assertEquals("店员甲", logCap.getAllValues().get(0).getOperator());
    }

    @Test
    void approveAcceptsAppItemsFormatAndDeductsNegativeWhenStockShort() {
        OutboundOrder o = pending("[{\"id\":55,\"qty\":4}]", null);
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(o));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 55L)).thenReturn(Optional.of(inv(1L, 55L, 1)));

        ManualOutboundApprovalService.Result r = service.approve(88L, "店员乙");
        assertTrue(r.isOk());
        assertEquals(4, r.getQty());

        ArgumentCaptor<StoreFrameInventory> invCap = ArgumentCaptor.forClass(StoreFrameInventory.class);
        verify(frameInvRepo).save(invCap.capture());
        assertEquals(-3, invCap.getValue().getQuantity());
        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals(-3, logCap.getValue().getAfterQuantity());
    }

    @Test
    void approveRejectsWhenRelatedOrderAlreadyHasAutoOutbound() {
        OutboundOrder o = pending("[{\"productId\":55,\"qty\":1}]", "GO202701012153215139");
        OutboundOrder auto = new OutboundOrder();
        auto.setId(4L);
        auto.setOrderNo("CK202701012153210388");
        auto.setStatus("APPROVED");
        auto.setRelatedOrderNo("GO202701012153215139");
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(o));
        when(outboundRepo.findByRelatedOrderNo("GO202701012153215139")).thenReturn(List.of(auto));

        ManualOutboundApprovalService.Result r = service.approve(88L, "店员甲");
        assertFalse(r.isOk());
        assertTrue(r.getMessage().contains("请勿重复审核出库"));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(frameInvRepo, never()).save(any());
        verify(invLogRepo, never()).save(any());
    }

    @Test
    void approveSkipsAlreadyOutboundProductIdsByDetailIdempotency() {
        OutboundOrder o = pending("[{\"productId\":55,\"qty\":1},{\"productId\":56,\"qty\":2}]",
                "WO2027010123001");
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(o));
        when(invLogRepo.findOutboundProductIdsByStoreAndOrderNo(1L, "WO2027010123001"))
                .thenReturn(List.of(55L));
        when(frameInvRepo.findByStoreIdAndFrameId(1L, 56L)).thenReturn(Optional.of(inv(1L, 56L, 4)));

        ManualOutboundApprovalService.Result r = service.approve(88L, "店员甲");
        assertTrue(r.isOk());
        assertEquals(2, r.getQty());
        verify(frameInvRepo, never()).findByStoreIdAndFrameId(1L, 55L);
        ArgumentCaptor<StoreInventoryLog> logCap = ArgumentCaptor.forClass(StoreInventoryLog.class);
        verify(invLogRepo).save(logCap.capture());
        assertEquals(56L, logCap.getValue().getFrameId());
        assertTrue(logCap.getValue().getRemark().contains("WO2027010123001"));
    }

    @Test
    void approveRejectsNonPendingOrZeroRowAtomicUpdate() {
        OutboundOrder done = pending("[]", null);
        done.setStatus("APPROVED");
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(done));
        assertFalse(service.approve(88L, "店员甲").isOk());
        verify(jdbc, never()).update(anyString(), any(Object[].class));

        OutboundOrder o = pending("[{\"productId\":55,\"qty\":1}]", null);
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(o));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        assertFalse(service.approve(88L, "店员甲").isOk());
        verify(frameInvRepo, never()).save(any());
        verify(invLogRepo, never()).save(any());
    }

    @Test
    void rejectOnlyChangesStatusWithoutTouchingStock() {
        OutboundOrder o = pending("[{\"productId\":55,\"qty\":1}]", null);
        when(outboundRepo.findById(88L)).thenReturn(Optional.of(o));

        ManualOutboundApprovalService.Result r = service.reject(88L, "店员甲");
        assertTrue(r.isOk());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("status='REJECTED'"));
        verify(frameInvRepo, never()).save(any());
        verify(invLogRepo, never()).save(any());
    }
}
