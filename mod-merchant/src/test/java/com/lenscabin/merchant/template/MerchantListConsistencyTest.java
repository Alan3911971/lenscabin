package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 商家后台列表页「视觉一致性」回归测试（2026-12-14）。
 *
 * 背景：诊断发现 .stat-card 在全站 CSS 里【零定义】（5 页 31 处裸 Bootstrap card），
 *      .filter-bar 是老式写法（7 页），与 .pv2-filters 规范并存。
 *      新增 list-consistency.css 对齐层补齐/收敛，本测试锁死三件事：
 *      ① 对齐层存在且含全部规则；
 *      ② layout.html 在【最后】加载它（排在 v2-ops-console.css 之后），带缓存戳；
 *      ③ 用 stat-card/filter-bar 的页面必须走 layout head 片段（否则收不到 CSS），
 *         且大屏页（fs-board）不得被误伤。
 */
class MerchantListConsistencyTest {

    private static final String CSS = "list-consistency.css";
    /** 用到 stat-card / filter-bar 的页面（必须能收到对齐层）。 */
    private static final String[] CONSUMER_PAGES = {
            "monitor.html", "ai/config.html", "ai/launch.html", "ai/monitor.html", "ai/release.html",
            "comments.html", "coupons.html", "fission-members.html", "fission-orders.html",
            "flash-sale-orders.html", "group-buy-orders.html", "store-purchases-new.html",
    };

    private static Path srcDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) return c.resolve("templates").resolve("merchant");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    private static Path staticDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) return c.resolve("static").resolve("merchant");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 静态目录");
    }

    private static String read(Path p) throws Exception {
        assertTrue(Files.exists(p), "文件不存在: " + p);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void alignmentCss_existsWithAllRules() throws Exception {
        String s = read(staticDir().resolve(CSS));
        // stat-card 补齐规则
        for (String need : new String[]{
                ".stat-card", "::before", "border: 1px solid var(--d-line",
                ".stat-card .text-muted.small", "font-size: 11.5px",
                ".stat-card .fs-4", "font-size: 26px"}) {
            assertTrue(s.contains(need), "对齐层缺 stat-card 规则: " + need);
        }
        // filter-bar 对齐规则
        for (String need : new String[]{
                ".filter-bar", "border-radius: var(--r-btn",
                ".filter-bar .form-control", ".filter-bar .form-select",
                "0 0 0 3px var(--d-focus", ".filter-bar label"}) {
            assertTrue(s.contains(need), "对齐层缺 filter-bar 规则: " + need);
        }
        // 明确不碰 badge / kpi-card（只在注释里说明，不得有实际选择器规则）
        assertTrue(!Pattern.compile("(?m)^\\s*\\.merchant-content[^\\n]*\\.badge\\s*\\{").matcher(s).find(),
                "对齐层不应有实际修改 badge 的规则（design-v2-system.css 已统一）");
        assertTrue(!Pattern.compile("(?m)^\\s*\\.merchant-content[^\\n]*\\.kpi-card\\s*\\{").matcher(s).find(),
                "对齐层不应修改 kpi-card（大屏刻意深色卡）");
    }

    @Test
    void layout_loadsAlignmentCssLastWithCacheStamp() throws Exception {
        String s = read(srcDir().resolve("layout.html"));
        int posAlign = s.indexOf(CSS);
        assertTrue(posAlign > 0, "layout.html 未加载 " + CSS);
        assertTrue(s.contains(CSS + "(v='20261214b')"),
                "对齐层必须带缓存戳 v='20261214b'，防止浏览器用旧样式");
        // 必须排在 v2-ops-console.css 之后（最后加载才能覆盖既有样式）
        int posOps = s.indexOf("v2-ops-console.css");
        assertTrue(posOps > 0 && posAlign > posOps,
                "对齐层必须排在 v2-ops-console.css 之后（当前 align=" + posAlign + " ops=" + posOps + "）");
    }

    @Test
    void consumerPages_useLayoutHeadFragment() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String rel : CONSUMER_PAGES) {
            String s = read(srcDir().resolve(rel));
            if (!s.contains("th:replace=\"~{layout :: head")) {
                problems.add(rel + " -> 未使用 layout head 片段，收不到对齐层 CSS");
            }
            // 确认确实含目标类（防止页面改了类后测试空转）
            boolean hasTarget = s.contains("stat-card") || s.contains("filter-bar");
            if (!hasTarget) {
                problems.add(rel + " -> 已不含 stat-card/filter-bar，请更新 CONSUMER_PAGES 清单");
            }
        }
        assertTrue(problems.isEmpty(), "目标页面接入异常:\n" + String.join("\n", problems));
    }

    @Test
    void alignmentRules_scopedToMerchantContent() throws Exception {
        String s = read(staticDir().resolve(CSS));
        // 每条实际规则都应限定在 .merchant-content 作用域，避免命中大屏/独立皮肤页
        Matcher m = Pattern.compile("(?m)^(\\.[^{]+?)\\{").matcher(s);
        List<String> unscoped = new ArrayList<>();
        while (m.find()) {
            String sel = m.group(1).trim();
            if (sel.startsWith("@") || sel.contains("prefers-reduced-motion")) continue;
            if (!sel.contains(".merchant-content") && !sel.startsWith("html[data-theme")) {
                unscoped.add(sel);
            }
        }
        assertTrue(unscoped.isEmpty(),
                "以下规则未限定 .merchant-content 作用域，可能误伤大屏/独立皮肤页:\n"
                        + String.join("\n", unscoped));
    }
}
