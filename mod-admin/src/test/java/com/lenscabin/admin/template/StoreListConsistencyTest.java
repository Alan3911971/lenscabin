package com.lenscabin.admin.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 门店后台列表页「视觉一致性」守卫层回归测试（2026-12-14）。
 *
 * 背景：诊断实测 admin/store 列表页已 100% 统一（badge 全为 badge-tag 307 处、
 *      裸 badge 0 处、KPI 全为 sp-kpi）。故本层不改变现有视觉，只：
 *      ① 兜底未来误用的裸 .badge → badge-tag 胶囊；
 *      ② 锁死 badge-tag 几何，防止被后续层冲淡。
 * 本测试锁死三件事：
 *      ① 守卫层存在且规则齐全（含夜间映射）；
 *      ② layout.html 在最后加载它并带缓存戳；
 *      ③ 全站仍无裸 badge（守卫层是防御，不是依赖——若哪天出现裸 badge，测试提醒去改模板而非靠 CSS 兜）。
 */
class StoreListConsistencyTest {

    private static final String CSS = "list-consistency.css";

    private static Path srcDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) return c.resolve("templates").resolve("admin").resolve("store");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 admin/store 模板目录");
    }

    private static Path layoutPath() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) return c.resolve("templates").resolve("admin").resolve("layout.html");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 admin/layout.html");
    }

    private static Path staticDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) return c.resolve("static").resolve("admin");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 admin 静态目录");
    }

    private static String read(Path p) throws Exception {
        assertTrue(Files.exists(p), "文件不存在: " + p);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void guardCss_existsWithRulesAndDarkMapping() throws Exception {
        String s = read(staticDir().resolve(CSS));
        for (String need : new String[]{
                ".badge:not(.badge-tag)", "border-radius: 6px", "height: 20px",
                ".admin-content .badge-tag",
                "html[data-theme=\"dark\"] .admin-content .badge:not(.badge-tag)"}) {
            assertTrue(s.contains(need), "守卫层缺规则: " + need);
        }
    }

    @Test
    void layout_loadsGuardCssLastWithCacheStamp() throws Exception {
        String s = read(layoutPath());
        int posGuard = s.indexOf(CSS);
        assertTrue(posGuard > 0, "layout.html 未加载 " + CSS);
        assertTrue(s.contains(CSS + "(v='20261214a')"),
                "守卫层必须带缓存戳 v='20261214a'");
        int posOps = s.indexOf("saas-ops-v2.css");
        assertTrue(posOps > 0 && posGuard > posOps,
                "守卫层必须排在 saas-ops-v2.css 之后（当前 guard=" + posGuard + " ops=" + posOps + "）");
    }

    @Test
    void storePages_stillHaveNoBareBadge() throws Exception {
        // 守卫层是防御，不是依赖：若出现裸 badge，应改模板而非靠 CSS 兜。
        List<String> problems = new ArrayList<>();
        int pages = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(srcDir(), "*.html")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (name.contains(".bak")) continue;
                pages++;
                String s = read(p);
                Matcher m = Pattern.compile("class=\"([^\"]+)\"").matcher(s);
                while (m.find()) {
                    for (String tok : m.group(1).split("\\s+")) {
                        if ("badge".equals(tok)) {
                            problems.add(name + " -> 出现裸 badge（应改用 badge-tag，而非靠 CSS 兜底）");
                            break;
                        }
                    }
                }
            }
        }
        assertTrue(pages > 0, "没有扫描到任何门店页");
        assertTrue(problems.isEmpty(), "门店页出现裸 badge:\n" + String.join("\n", problems));
    }
}
