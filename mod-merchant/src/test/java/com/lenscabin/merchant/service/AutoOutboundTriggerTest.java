package com.lenscabin.merchant.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 自动出库三触发点源码契约锁（2027-01-01，LC-AUTO-OUTBOUND-0101，规矩 293）。
 *
 * <p>锁住「手动开单 / 发货成功 / 提货成功」三处真实调用点，防止后续重构漏挂或重复挂。</p>
 */
class AutoOutboundTriggerTest {

    private String read(String rel) throws Exception {
        Path cur = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve("mod-merchant/src/main/java/com/lenscabin/merchant/" + rel);
            if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            cur = cur.getParent();
        }
        fail("找不到源码文件: " + rel);
        return "";
    }

    @Test
    void appWriteControllerHitsAllThreeTriggers() throws Exception {
        String src = read("controller/MerchantAppWriteController.java");
        assertEquals(3, count(src, "autoOutboundService.outbound(o,"),
                "App 写控制器须在手动开单/发货成功/提货成功三处各挂一次自动出库");
        assertTrue(src.contains("\"手动开单\"") && src.contains("\"发货成功\"")
                && src.contains("\"提货成功\""), "三触发文案须齐备");
    }

    @Test
    void orderServiceHitsManualOrderAndShip() throws Exception {
        String src = read("service/OrderService.java");
        assertEquals(2, count(src, "autoOutboundService.outbound(o,"),
                "后台手动开单与后台发货须各挂一次自动出库");
        assertTrue(src.contains("\"手动开单\"") && src.contains("\"发货成功\""));
    }

    @Test
    void aiConfirmOrderHitsAutoOutbound() throws Exception {
        String src = read("controller/MerchantAppAiController.java");
        assertEquals(1, count(src, "autoOutboundService.outbound(o,"),
                "AI 确认开单须与手动开单同样触发自动出库");
        assertTrue(src.contains("\"AI开单\""), "AI 开单触发动作须如实记账");
        assertTrue(src.contains("private com.lenscabin.merchant.service.AutoOutboundService autoOutboundService"),
                "AI 开单控制器须按既有风格字段注入自动出库服务");
    }

    @Test
    void autoOutboundServiceEnforcesTwoLayerIdempotency() throws Exception {
        String src = read("service/AutoOutboundService.java");
        assertTrue(src.contains("outboundRepo.findByRelatedOrderNo(orderNo)"), "单据层按订单号幂等");
        assertTrue(src.contains("findOutboundProductIdsByStoreAndOrderNo"), "明细层按已扣流水去重");
        assertTrue(src.contains("productRepo.existsById(productId)"), "只扣真实商品 ID，不臆造");
        assertTrue(src.contains("oo.setStatus(\"APPROVED\")"), "自动出库单直接是已出库终态");
    }

    private int count(String hay, String needle) {
        int n = 0, i = 0;
        while ((i = hay.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }
}
