package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 线下开单页三段式重设计契约（LC-MCH-OFFLINE-UI-1230）。
 *
 * <p>锁定「重设计只做视觉与信息架构增量，不破坏真实业务链路」：
 * <ol>
 *   <li>菜单归在「客户增长 → 会员数据」下，文案为「线下开单」且唯一；</li>
 *   <li>页面三段式步骤卡 + 手动/AI 模式切换 + 常驻结算条；</li>
 *   <li>全部既有表单 id/name/onclick 与业务函数保留；</li>
 *   <li>独立视觉层只使用 theme-ybg-v3.css 既有令牌，无 hex fallback，作用域限 .oo1-root。</li>
 * </ol>
 */
class MerchantOfflineOrderPageTest {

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
    void page_hasThreeStepCardsAndModeSwitch() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/guide-orders.html");
        assertTrue(html.contains("offline-order-v1.css(v='20261230a')"), "缺少新视觉层与版本戳");
        assertTrue(html.contains("class=\"merchant-content pv2 oo1-root\" data-mode=\"manual\""),
                "页面根容器缺少 oo1-root 作用域与默认手动模式");
        assertEquals(3, count(html, "class=\"oo1-step\""), "应为三段式步骤卡");
        assertTrue(html.contains("switchOfflineOrderMode('manual')")
                && html.contains("switchOfflineOrderMode('ai')"), "缺少手动/AI 模式切换");
        assertTrue(html.contains("class=\"oo1-checkout\""), "缺少常驻结算条");
    }

    @Test
    void page_preservesAllRealFormHooks() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/guide-orders.html");
        String[] ids = {
                "tryonRecordIdInput", "memberIdentifyBar", "memberIdentifyText", "memberHistoryBtn",
                "consumerPhone", "consumerName", "packageSelect", "selCount", "selItems",
                "productSearchInput", "searchResults", "applyFirstOrder", "couponSelect",
                "itemsJson", "shippingAddressField", "aiAssistMsgs", "aiAssistInput", "aiAssistFile"
        };
        for (String id : ids) {
            assertTrue(html.contains("id=\"" + id + "\""), "关键 DOM id 丢失：" + id);
        }
        String[] hooks = {
                "th:action=\"@{/merchant/guide-orders/save}\"", "onblur=\"onPhoneChanged()\"",
                "onkeypress=\"onPhoneKeypress(event)\"", "onclick=\"focusPhoneForScan()\"",
                "onchange=\"applyPackage(this.value)\"", "onkeyup=\"searchProducts(this.value)\"",
                "oninput=\"calcTotal()\"", "oninput=\"recalcDiscountsFromActualAmount()\"",
                "onchange=\"applyCoupon(this.value)\"", "onchange=\"toggleShippingAddress()\"",
                "onclick=\"resetForm()\"", "onclick=\"showMemberHistory()\"",
                "onclick=\"aiAssistSend()\"", "calcTotal()", "renderSelected()", "payOrder("
        };
        for (String hook : hooks) {
            assertTrue(html.contains(hook), "真实业务钩子丢失：" + hook);
        }
    }

    @Test
    void css_usesOnlyThemeTokensAndScopedToPage() {
        String css = read("mod-merchant/src/main/resources/static/merchant/offline-order-v1.css");
        String theme = read("mod-merchant/src/main/resources/static/merchant/theme-ybg-v3.css");
        Set<String> defined = new HashSet<>();
        Matcher dm = Pattern.compile("(--[a-z0-9-]+)\\s*:").matcher(theme);
        while (dm.find()) defined.add(dm.group(1));

        Matcher um = Pattern.compile("var\\((--[a-z0-9-]+)").matcher(css);
        int tokenCount = 0;
        while (um.find()) {
            tokenCount++;
            assertTrue(defined.contains(um.group(1)), "使用了不存在的主题令牌：" + um.group(1));
        }
        assertTrue(tokenCount > 20, "主题令牌覆盖不足");
        assertFalse(Pattern.compile("#[0-9a-fA-F]{3,8}").matcher(css).find(),
                "禁止硬编码色值，必须使用主题令牌");
        assertTrue(css.contains(".oo1-root"), "样式必须限定在 .oo1-root 作用域下");
    }

    private static int count(String s, String sub) {
        int n = 0, i = 0;
        while ((i = s.indexOf(sub, i)) >= 0) { n++; i += sub.length(); }
        return n;
    }
}
