package com.lenscabin.admin.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 门店后台侧栏「分组色相 + 可折叠结构」回归测试（2026-12-14）。
 *
 * 背景：门店角色分支（GUIDE/STORE_STAFF/MANAGER…）此前是 12 个扁平分区标题，
 *      无折叠、无色相。改造为 menu-group + data-group(store-*) 后，
 *      本测试锁死两件事，防止以后回退：
 *      ① 8 个组都有 data-group，且都在 CSS 里有对应色相定义；
 *      ② 菜单项数量与折叠容器结构不丢。
 *
 * 纯静态断言：不起 Spring、不连库，几百毫秒跑完。
 */
class StoreSidebarHueTest {

    private static final String CP_LAYOUT = "templates/admin/layout.html";
    private static final String CP_CSS = "static/admin/saas-menu-v2.css";

    private static final Pattern GROUP = Pattern.compile(
            "<div class=\"menu-group\" data-group=\"(store-[a-z]+)\">");

    /** 从 classpath 读模板/CSS：不依赖 surefire 的工作目录。 */
    private static String read(String resource) throws Exception {
        java.net.URL u = StoreSidebarHueTest.class.getClassLoader().getResource(resource);
        assertNotNull(u, "classpath 里找不到 " + resource);
        try (java.io.InputStream in = u.openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 抽门店角色分支（从「门店后台菜单」到「查看前台」之前）。 */
    private static String storeBranch(String layout) {
        int a = layout.indexOf("<!-- ===== 门店后台菜单");
        int b = layout.indexOf("<a class=\"nav-link\" th:href=\"@{/}\" target=\"_blank\">", a);
        assertTrue(a > 0 && b > a, "找不到门店角色分支");
        return layout.substring(a, b);
    }

    @Test
    void storeGroups_haveDataGroupAndToggleAndBody() throws Exception {
        String branch = storeBranch(read(CP_LAYOUT));
        Matcher m = GROUP.matcher(branch);
        List<String> groups = new ArrayList<>();
        while (m.find()) {
            groups.add(m.group(1));
        }
        assertEquals(8, groups.size(), "门店分组数应为 8，实际 " + groups.size() + ": " + groups);
        assertEquals(groups.size(), new HashSet<>(groups).size(), "data-group 有重复: " + groups);

        // 每个组都要有 menu-toggle（可折叠）与 menu-body（内容容器）
        int toggles = count(branch, "class=\"menu-toggle\"");
        int bodies = count(branch, "class=\"menu-body\"");
        assertEquals(8, toggles, "menu-toggle 数应为 8，实际 " + toggles);
        assertEquals(8, bodies, "menu-body 数应为 8，实际 " + bodies);
    }

    @Test
    void everyStoreGroup_hasHueDefinitionInCss() throws Exception {
        String branch = storeBranch(read(CP_LAYOUT));
        String css = read(CP_CSS);

        Set<String> groups = new HashSet<>();
        Matcher m = GROUP.matcher(branch);
        while (m.find()) {
            groups.add(m.group(1));
        }

        for (String g : groups) {
            // 浅色 + 夜间各一套色相定义
            int light = count(css, "menu-group[data-group=\"" + g + "\"]");
            assertTrue(light >= 2,
                    "组 " + g + " 在 saas-menu-v2.css 里应有浅色+夜间两套定义，实际 " + light);
        }
    }

    @Test
    void storeGroups_haveMenuItems() throws Exception {
        String branch = storeBranch(read(CP_LAYOUT));
        int links = count(branch, "class=\"nav-link");
        assertTrue(links >= 45, "门店菜单项不应少于 45 个，实际 " + links);
        // 控制数据大屏保持独立可点（不套折叠组）
        assertTrue(branch.contains("/admin/store/report/dashboard"), "控制数据大屏入口丢了");
    }

    @Test
    void platformGroups_notBrokenByStoreRefactor() throws Exception {
        String layout = read(CP_LAYOUT);
        // 平台 6 组仍在
        for (String g : new String[]{"overview", "merchants", "quota", "site", "model", "system"}) {
            assertTrue(layout.contains("data-group=\"" + g + "\""), "平台组丢了: " + g);
        }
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
     * 2026-12-14 回归：所有「用了共享侧栏」的页面都必须能取到 saas-menu-v2.css。
     * 事故背景：admin 的 122 个手写 head 页面漏引 saas-menu-v2.css，
     * 于是侧栏退回浏览器默认样式（分组标题变成白底方块），而部分页面正常 —— 同一后台两套观感。
     */
    @Test
    void everySidebarPage_canGetMenuV2Css() throws Exception {
        String layout = read(CP_LAYOUT);
        assertTrue(layout.contains("saas-menu-v2.css"), "layout.html 未加载 saas-menu-v2.css");

        // 扫**源码目录**而不是 classpath：target/classes 里可能残留已删除页面的旧副本，
        // 扫它们会误报（源码里已经没有这些页面了，jar 也不会打进去）。
        java.nio.file.Path dir = moduleSrcDir("admin");

        List<String> missing = new ArrayList<>();
        int checked = 0;
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(dir)) {
            for (java.nio.file.Path p : s.filter(x -> x.toString().endsWith(".html")).toList()) {
                if (p.getFileName().toString().equals("layout.html")) {
                    continue;
                }
                String content = new String(java.nio.file.Files.readAllBytes(p), StandardCharsets.UTF_8);
                if (!content.contains("layout :: sidebar") && !content.contains("layout :: header")) {
                    continue;
                }
                checked++;
                java.util.regex.Matcher hm = java.util.regex.Pattern
                        .compile("(?s)<head[^>]*>(.*?)</head>").matcher(content);
                if (!hm.find()) {
                    missing.add(dir.relativize(p).toString() + " -> 没有 head 块");
                    continue;
                }
                String head = hm.group(1);
                if (head.contains("layout :: head(")) {
                    continue;   // fragment 自带全链
                }
                if (!head.contains("saas-menu-v2.css")) {
                    missing.add(dir.relativize(p).toString() + " -> 手写 head 未引用 saas-menu-v2.css");
                }
            }
        }
        assertTrue(checked > 100, "校验页面数异常: " + checked);
        assertTrue(missing.isEmpty(),
                "以下页面取不到 saas-menu-v2.css（侧栏会退回旧样式）:\n" + String.join("\n", missing));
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
