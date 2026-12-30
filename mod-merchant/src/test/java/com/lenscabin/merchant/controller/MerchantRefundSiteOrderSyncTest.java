package com.lenscabin.merchant.controller;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 退款完成同步站点单状态契约（LC-MCH-REFUND-SITEORDER-1230）。
 *
 * <p>退款链路此前只改 {@code lc_spectacle_order.status=REFUNDED}，
 * 同一单在站点单 {@code lc_order} 仍停留在 {@code PAID}（退款单 #17/#18/#19 全部如此）。
 * 本测试锁定商家后台和 App 两条退款完成分支都按 orderNo 同步站点单状态。
 *
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantRefundSiteOrderSyncTest {

    private static String read(String rel) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) {
                try {
                    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new RuntimeException("读取失败：" + rel, e);
                }
            }
            cur = cur.getParent();
        }
        throw new RuntimeException("找不到仓库文件：" + rel);
    }

    @Test
    void refundController_syncsSiteOrderInAllCompletedBranches() {
        String src = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantRefundController.java");
        assertTrue(src.contains("private void syncSiteOrderRefunded(String orderNo)"), "缺少站点单同步方法");
        assertTrue(src.contains("orderRepo.findByOrderNo(orderNo)"), "站点单同步未按 orderNo 精确匹配");
        // complete 分支、余额券全额抵扣分支、真实渠道退款成功分支
        assertEquals(4, count(src, "syncSiteOrderRefunded("),
                "退款完成的三条分支加方法定义应共出现 4 次 syncSiteOrderRefunded");
    }

    @Test
    void appWriteController_syncsSiteOrderOnReceive() {
        String src = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppWriteController.java");
        assertTrue(src.contains("siteOrderRepo.findByOrderNo(so.getOrderNo())"),
                "App 确认收货退款未同步站点单状态");
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }
}
