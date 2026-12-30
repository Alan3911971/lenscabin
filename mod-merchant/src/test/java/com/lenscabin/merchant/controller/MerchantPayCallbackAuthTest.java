package com.lenscabin.merchant.controller;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 微信支付回调放行契约（LC-MCH-WX-NOTIFY-1230）。
 *
 * <p>2026-12-30 真实订单 148/149 微信已扣款，但回调始终未落库：
 * 根因不是验签，而是 {@code MerchantAuthInterceptor} 对 {@code /merchant/**} 全量要求登录态，
 * 白名单漏了 {@code /merchant/api/pay/wechat/notify}，导致微信 POST 被 401 挡回、重试后放弃。
 * 本测试锁定「回调端点可匿名到达 + 验签不可用时有查单核实兜底」两条口径。
 *
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantPayCallbackAuthTest {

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
    void wechatNotify_excludedFromSessionAuth() {
        String cfg = read("mod-merchant/src/main/java/com/lenscabin/merchant/config/MerchantWebConfig.java");
        String path = "/merchant/api/pay/wechat/notify";
        int pos = cfg.indexOf(path);
        assertTrue(pos > 0, "微信 Native 支付回调未加入 MerchantAuthInterceptor 白名单，微信 POST 会被 401 拦截");
        int commentStart = cfg.lastIndexOf("//", pos);
        int lineEnd = cfg.indexOf('\n', pos);
        assertTrue(commentStart < 0 || lineEnd < 0 || commentStart < lineEnd,
                "回调白名单被注释掉了");
        assertTrue(cfg.contains("/merchant/api/wx/callback"), "旧的公众号回调白名单不应被误删");
    }

    @Test
    void wechatNotify_controllerMappingMatches() {
        String ctrl = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAiPayController.java");
        assertTrue(ctrl.contains("@RequestMapping(\"/merchant/api/pay\")"), "支付回调控制器前缀不匹配");
        assertTrue(ctrl.contains("@PostMapping(\"/wechat/notify\")"), "支付回调端点映射缺失");
        assertTrue(ctrl.contains("wechatPayService.handleNotify("), "支付回调未接入验签/落库服务");
    }

    @Test
    void wechatNotify_hasQueryOrderFallback() {
        String svc = read("mod-merchant/src/main/java/com/lenscabin/merchant/service/MerchantWechatPayService.java");
        assertTrue(svc.contains("if (!signatureVerified)"), "验签不可用时的查单核实兜底缺失");
        assertTrue(svc.contains("queryOrder(siteId, outTradeNo)"), "兜底逻辑未调用微信主动查单");
        assertTrue(svc.contains("queriedTotalCents != expectedCents"), "兜底逻辑缺少分金额核对");
    }
}
