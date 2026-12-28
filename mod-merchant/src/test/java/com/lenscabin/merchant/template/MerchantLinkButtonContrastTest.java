package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 链接按钮 hover 文字对比度回归（2026-12-28）。
 *
 * 真实缺陷：theme.css 有全局 a{color:var(--text)!important} 与
 * a:hover{color:var(--accent-hi)!important}；青绿 v3 令牌里 --accent-hi 与 --brand-deep
 * 同为 #0A5F54。生产管理「定制眼镜」等用 &lt;a&gt; 做的实心按钮，页内 color:#fff 无
 * !important，被全局规则压过：常态近黑字压深青绿底（3.42:1），hover 时深青绿字压
 * 同色深青绿底（1.00:1，文字完全消失）。
 *
 * 修法：按钮组件用更高特异性 + !important 显式锁定各态文字色，不改全局链接规则
 * （它服务于白底上的普通文本链接）。以下断言同时锁死根因认知与修复后的 AA 对比度。
 * 纯静态 + 数值断言：不起 Spring、不连库。
 */
class MerchantLinkButtonContrastTest {

    private String res(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "资源缺失: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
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

    /** 根因留痕：全局链接 !important 与 v3 同色令牌必须被后来的修复者看见。 */
    @Test
    void globalLinkImportantAndSameColorToken_areTheRootCause() throws Exception {
        String theme = readRepo("mod-merchant/src/main/resources/static/merchant/theme.css");
        assertTrue(theme.contains("a { color: var(--text) !important; }"),
                "theme.css 全局链接 important 规则已变化，需重新评估按钮文字色层叠");
        assertTrue(theme.contains("a:hover { color: var(--accent-hi) !important; }"),
                "theme.css 全局链接 hover important 规则已变化，需重新评估按钮文字色层叠");

        String v3 = readRepo("mod-merchant/src/main/resources/static/merchant/theme-ybg-v3.css");
        assertEquals("#0A5F54", token(v3, "--accent-hi"), "v3 的 --accent-hi 取值已变化");
        assertEquals(token(v3, "--accent-hi"), token(v3, "--brand-deep"),
                "--accent-hi 与 --brand-deep 同色正是 hover 文字消失的根因，令牌变化需复核");
        assertEquals("#FFFFFF", token(v3, "--text-inv"), "白字令牌取值已变化");
    }

    /** 用户实测入口：生产管理「定制眼镜」确实是 a.prod-link-btn，且各态文字色都锁死。 */
    @Test
    void productionCustomButton_locksEveryStateTextColor() throws Exception {
        String tpl = res("templates/merchant/production.html");
        assertTrue(tpl.contains("<a class=\"prod-link-btn\" th:classappend"),
                "定制眼镜按钮不再是 a.prod-link-btn，测试需同步更新");
        assertTrue(tpl.contains("定制眼镜 <span"), "生产管理头部缺少定制眼镜按钮与待处理计数");

        for (String rule : new String[]{
                ".prod-link-btn {", ".prod-link-btn:hover {",
                ".prod-link-btn.is-ghost {", ".prod-link-btn.is-ghost:hover {",
                ".prod-link-btn.is-active {", ".prod-link-btn.is-active:hover {"}) {
            assertTrue(tpl.contains(rule), "缺少规则: " + rule);
        }
        assertTrue(tpl.contains("color: #fff !important"), "主按钮白字未加 !important");
        assertTrue(tpl.contains("color: var(--brand-deep) !important"), "幽灵/激活态文字未加 !important");
        assertTrue(tpl.contains(".prod-link-btn.is-active:hover { background: var(--brand); border-color: var(--brand); color: #fff !important; }"),
                "激活态缺少明确 hover 反馈（此前 hover 无任何变化）");
        assertTrue(tpl.contains("对比度 1.00:1"), "修复注释未记录实测对比度，根因认知会丢失");
    }

    /** 同源 <a> 按钮一并修复，避免只修用户当前指到的那一处。 */
    @Test
    void sameRootCause_isFixedAcrossAllAnchorButtons() throws Exception {
        String[][] cases = {
                {"templates/merchant/erp/work-orders.html", ".wo-link-btn", "!important"},
                {"templates/merchant/erp/kanban.html", ".kb-icon-btn", "!important"},
                {"templates/merchant/platform-shop.html", ".mps-btn.primary", "!important"},
        };
        for (String[] c : cases) {
            String tpl = res(c[0]);
            assertTrue(tpl.contains(c[1]), c[0] + " 缺少按钮类 " + c[1]);
            // 该类所有 color 声明都必须带 !important
            for (String line : tpl.split("\\R")) {
                if (line.trim().startsWith(c[1]) && line.contains("color:")) {
                    assertTrue(line.contains("color: #fff !important")
                                    || line.contains("color:#fff!important")
                                    || line.contains("color: var(--brand-deep) !important")
                                    || line.contains("color: var(--text-2,#475467)"),
                            c[0] + " 存在会被全局 a:hover important 压过的 color 声明: " + line.trim());
                }
            }
        }
        String wo = res("templates/merchant/erp/work-orders.html");
        assertTrue(wo.contains(".wo-link-btn:hover { background: var(--brand-deep); color: #fff !important; }"),
                "工单管理 hover 白字未锁定");
        String kb = res("templates/merchant/erp/kanban.html");
        assertTrue(kb.contains(".kb-icon-btn:hover { background: rgba(255,255,255,.14); color: #fff !important; }"),
                "看板顶栏图标按钮 hover 白字未锁定");
        String mps = readRepo("mod-merchant/src/main/resources/templates/merchant/platform-shop.html");
        assertTrue(mps.contains(".mps-btn.primary:hover{background:var(--accent-hi,#0A5F54);color:#fff!important;"),
                "平台店铺导出按钮 hover 白字未锁定（底与字同为 #0A5F54 会完全隐形）");
    }

    /** 数值验收：修复后所有按钮态均达 WCAG AA（≥4.5:1），并锁住修复前的 1.00:1 反例。 */
    @Test
    void hoverContrast_meetsAA() {
        assertEquals(1.00, contrast("#0A5F54", "#0A5F54"), 0.01,
                "修复前 hover 深底深字基准应被记录");
        assertEquals(3.42, contrast("#0F1728", "#0E7A6B"), 0.02,
                "修复前常态近黑字压品牌底的基准应被记录");

        assertAA("#FFFFFF", "#0E7A6B", "主按钮常态 白字 / --brand");
        assertAA("#FFFFFF", "#0A5F54", "★ 主按钮 hover 白字 / --brand-deep");
        assertAA("#0A5F54", "#E9F5F2", "幽灵与激活态 深青绿字 / --brand-soft");
        assertAA("#FFFFFF", "#0E7A6B", "激活态 hover 白字 / --brand");
        assertAA("#FFFFFF", "#0A5F54", "看板顶栏深色底白字");
    }

    private static void assertAA(String fg, String bg, String label) {
        double c = contrast(fg, bg);
        assertTrue(c >= 4.5, label + " 对比度仅 " + String.format("%.2f", c) + ":1，未达 WCAG AA 4.5:1");
    }

    /** WCAG 2.1 相对亮度与对比度。 */
    private static double contrast(String fg, String bg) {
        double a = luminance(fg), b = luminance(bg);
        double hi = Math.max(a, b), lo = Math.min(a, b);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double luminance(String hex) {
        String h = hex.replace("#", "");
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static String token(String css, String name) {
        for (String line : css.split("\\R")) {
            String t = line.trim();
            if (t.startsWith(name + ":")) {
                String v = t.substring(name.length() + 1).trim();
                int comment = v.indexOf("/*");
                if (comment >= 0) v = v.substring(0, comment).trim();
                return v.replace(";", "").trim().toUpperCase();
            }
        }
        fail("找不到令牌: " + name);
        return "";
    }
}
