package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 商家后台侧栏「分组色相」回归测试（2026-12-14）。
 *
 * 背景：商家后台折叠组此前无任何色彩标识。改造为 data-group(mch-*) +
 *      sidebar-v2-hue.css 色相层后，本测试锁死：
 *      ① 每个组都有 data-group，且 CSS 里有对应色相定义（2026-12-26 新增第 11 组 mch-inv 进销存）；
 *      ② 新 CSS 已被 layout 加载（漏加载 = 改了没生效）；
 *      ③ 商家后台是「昼/夜统一浅色」设计，故色相层不应有夜间分支。
 *
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantSidebarHueTest {

    private static final String CP_LAYOUT = "templates/merchant/layout.html";
    private static final String CP_CSS = "static/merchant/sidebar-v2-hue.css";

    /** 注意：部分组的 data-group 前面还有 th:if，属性顺序不固定，故只要求 data-group 紧跟 class 之后任意位置。 */
    private static final Pattern GROUP = Pattern.compile(
            "<div class=\"menu-group\"[^>]*data-group=\"(mch-[a-z]+)\"");

    /** 从 classpath 读模板/CSS：不依赖 surefire 的工作目录。 */
    private static String read(String resource) throws Exception {
        java.net.URL u = MerchantSidebarHueTest.class.getClassLoader().getResource(resource);
        assertNotNull(u, "classpath 里找不到 " + resource);
        try (java.io.InputStream in = u.openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void merchantGroups_haveDataGroup() throws Exception {
        String layout = read(CP_LAYOUT);
        Matcher m = GROUP.matcher(layout);
        List<String> groups = new ArrayList<>();
        while (m.find()) {
            groups.add(m.group(1));
        }
        assertEquals(11, groups.size(), "商家分组数应为 11（含新增的进销存 mch-inv），实际 " + groups.size() + ": " + groups);
        assertEquals(groups.size(), new HashSet<>(groups).size(), "data-group 有重复: " + groups);
    }

    @Test
    void hueCss_isLoadedByLayout() throws Exception {
        String layout = read(CP_LAYOUT);
        assertTrue(layout.contains("sidebar-v2-hue.css"),
                "layout.html 未加载 sidebar-v2-hue.css —— 改了配色也不会生效");
        // 必须排在 sidebar-v2-fix.css 之后（要覆盖既有配色）
        assertTrue(layout.indexOf("sidebar-v2-hue.css") > layout.indexOf("sidebar-v2-fix.css"),
                "sidebar-v2-hue.css 必须排在 sidebar-v2-fix.css 之后");
    }

    @Test
    void everyMerchantGroup_hasHueDefinition() throws Exception {
        String layout = read(CP_LAYOUT);
        String css = read(CP_CSS);
        Matcher m = GROUP.matcher(layout);
        while (m.find()) {
            String g = m.group(1);
            int n = count(css, "menu-group[data-group=\"" + g + "\"]");
            assertTrue(n >= 1, "组 " + g + " 在 sidebar-v2-hue.css 里没有色相定义");
        }
    }

    @Test
    void hueCss_hasNoNightVariant() throws Exception {
        // 商家后台是「昼/夜统一浅色」设计（theme-ybg-v3.css 把 :root 与
        // html[data-theme="dark"] 指向同一套令牌，侧栏恒为白底），
        // 所以色相层不应出现夜间选择器，否则是加了永不生效的死规则。
        String css = read(CP_CSS);
        String body = css.replaceAll("(?s)/\\*.*?\\*/", "");  // 去注释
        assertFalse(body.contains("data-theme=\"dark\""),
                "商家后台是昼/夜统一浅色，色相层不应含夜间选择器");
    }

    /**
     * 2026-12-26 角色边界回归 + 2026-12-27 出库入口合并（LC-OUT-MERGE-1227）：
     * 原「总仓出库」「配货出库与结算」均已并入唯一的「出库管理」；门店后台只保留
     * 「配货对账」做本店对账与确认收货，不得出现商家配货出库入口。
     */
    @Test
    void transferMenu_isRoleScoped() throws Exception {
        String layout = read(CP_LAYOUT);
        String reconcile = null, outbound = null;
        for (String line : layout.split("\\R")) {
            if (line.contains("nav-link") && line.contains("配货对账")) reconcile = line;
            if (line.contains("nav-link") && line.contains("出库管理")) outbound = line;
        }
        assertNotNull(reconcile, "侧栏缺少门店的配货对账入口");
        assertNotNull(outbound, "侧栏缺少唯一的出库管理入口");
        assertTrue(reconcile.contains("session.merchantRole != 'FACTORY_ADMIN'"),
                "配货对账是门店只读视角，必须对商家管理员隐藏");
        assertTrue(outbound.contains("/merchant/inventory/outbounds"),
                "出库管理必须指向合并后的统一入口");
        assertFalse(layout.contains(">配货出库与结算<"), "商家配货出库已并入出库管理，侧栏不得重复");
        assertFalse(layout.contains(">总仓出库<"), "总仓出库已并入出库管理，侧栏不得重复");
        assertFalse(layout.contains(">待确认入库<"),
                "门店侧栏不应再出现「待确认入库」独立入口，统一为「配货对账」");
    }

    @Test
    void merchantTransferFilter_hasNoInboundDirection() throws Exception {
        String tpl = read("templates/merchant/transfers.html");
        assertFalse(tpl.contains("value=\"inbound\""),
                "商家后台方向筛选不应提供「待确认入库」选项（要看未确认单据用状态筛选）");
    }

    /** 门店后台只读对账：不得出现完成结算与取消配货出库按钮。 */
    @Test
    void storeTransferPage_isReconciliationOnly() throws Exception {
        String tpl = read("templates/merchant/transfers.html");
        assertTrue(tpl.contains("本店配货对账"), "门店对账汇总卡缺失");
        assertTrue(tpl.contains("th:if=\"${factoryAdmin and o.status == 'PENDING'}\""),
                "取消配货出库单必须限定商家后台");
        assertTrue(tpl.contains("th:if=\"${factoryAdmin and o.status == 'CONFIRMED' and o.settlementStatus != 'SETTLED'}\""),
                "完成结算按钮必须限定商家后台");
        assertFalse(tpl.contains("!factoryAdmin and o.fromStoreId == currentStoreId"),
                "门店后台不应出现取消调拨/出库操作");
        String detail = read("templates/merchant/transfer-detail.html");
        assertFalse(detail.contains("factoryAdmin or order.fromStoreId == currentStoreId"),
                "详情页取消按钮不应放行门店");
    }

    @Test
    void merchantMenuItems_notLost() throws Exception {
        String layout = read(CP_LAYOUT);
        int links = count(layout, "class=\"nav-link");
        assertTrue(links >= 60, "商家菜单项不应少于 60 个，实际 " + links);
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    /**
     * 2026-12-14 回归：所有「用了共享侧栏」的页面都必须能取到色相 CSS。
     * 事故背景：merchant 的 161 个手写 head 页面全都漏了新加的 sidebar-v2-hue.css，
     * 于是「运营大屏」侧栏有色相，而点进 AI 工作台又变回黑白 —— 同一后台两套观感。
     * 本断言把「漏引用」变成可被门禁拦下的失败。
     */
    @Test
    void everySidebarPage_canGetHueCss() throws Exception {
        String layout = read(CP_LAYOUT);
        // layout 的 head fragment 自身必须加载色相 CSS
        assertTrue(layout.contains("sidebar-v2-hue.css"),
                "layout.html 的 head fragment 未加载 sidebar-v2-hue.css");

        // 扫**源码目录**而不是 classpath：target/classes 里可能残留已删除页面的旧副本。
        java.nio.file.Path dir = moduleSrcDir("merchant");

        List<String> missing = new ArrayList<>();
        int checked = 0;
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(dir)) {
            for (java.nio.file.Path p : s.filter(x -> x.toString().endsWith(".html")).toList()) {
                if (p.getFileName().toString().equals("layout.html")) {
                    continue;
                }
                String content = new String(java.nio.file.Files.readAllBytes(p), StandardCharsets.UTF_8);
                if (!content.contains("layout :: sidebar")) {
                    continue;
                }
                checked++;
                java.util.regex.Matcher hm = java.util.regex.Pattern
                        .compile("(?s)<head[^>]*>(.*?)</head>").matcher(content);
                if (!hm.find()) {
                    missing.add(dir.relativize(p).toString() + " -> 没有 head 块");
                    continue;
                }
                // 注意：`layout :: head(...)` 写在 <head> 的 **属性** 里（th:replace），
                // 不在 head 的内容里 —— 必须检查整个 head 块，不能只看 group(1)。
                String headBlock = hm.group(0);
                // 用 layout head fragment 的自带全链；手写 head 必须自己引
                boolean usesFragment = headBlock.contains("layout :: head(") || headBlock.contains("layout :: styledHead(");
                if (usesFragment) {
                    continue;   // fragment 里已加载色相 CSS（上面已断言）
                }
                if (!headBlock.contains("sidebar-v2-hue.css")) {
                    missing.add(dir.relativize(p).toString() + " -> 手写 head 未引用 sidebar-v2-hue.css");
                }
            }
        }
        assertTrue(checked > 100, "校验页面数异常: " + checked);
        assertTrue(missing.isEmpty(),
                "以下页面取不到侧栏色相 CSS（侧栏会退回黑白观感）:\n" + String.join("\n", missing));
    }

    /** 定位模块源码目录：从 user.dir 向上找到含 src/main/resources 的模块根。
     *  surefire 的工作目录不固定（可能在项目根，也可能在模块目录），故不能写死相对路径。 */
    private static java.nio.file.Path moduleSrcDir(String moduleName) {
        java.nio.file.Path cur = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            java.nio.file.Path candidate = cur.resolve("src/main/resources/templates");
            if (java.nio.file.Files.isDirectory(candidate)) {
                return candidate.resolve(moduleName);
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到模块源码目录: " + moduleName
                + "（user.dir=" + System.getProperty("user.dir") + "）");
    }
}
